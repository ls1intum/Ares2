package de.tum.cit.ase.ares.api.architecture.java.archunit;

//<editor-fold desc="Imports">
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import javax.annotation.Nonnull;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.Source;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.ClassReader;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.ClassVisitor;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Handle;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Label;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.MethodVisitor;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Opcodes;

import de.tum.cit.ase.ares.api.localization.Messages;
//</editor-fold>

/**
 * Recognises {@code Thread.currentThread().interrupt()}, the usual way to keep
 * an interruption in a catch block. ArchUnit reports only that
 * {@code interrupt()} is called, not on which thread. This class reads the
 * class file, where the two calls of the idiom follow each other directly, so
 * no other thread can be the one interrupted.
 */
public final class CurrentThreadInterrupt {

	// <editor-fold desc="Attributes">
	/** The call this class looks at, as ArchUnit names it. */
	@Nonnull
	private static final String INTERRUPT_CALL = "java.lang.Thread.interrupt()";

	/** The scheme of the addresses the classes of the JDK are loaded from. */
	@Nonnull
	private static final String JDK_SCHEME = "jrt";

	/** The class both calls of the idiom belong to, as class files name it. */
	@Nonnull
	private static final String THREAD_OWNER = "java/lang/Thread";

	/** The ASM API level, the newest one the ASM inside ArchUnit offers. */
	private static final int ASM_API = Opcodes.ASM9;
	// </editor-fold>

	// <editor-fold desc="Constructor">
	/**
	 * Prevents instantiation, since this class only offers static helpers.
	 */
	private CurrentThreadInterrupt() {
		throw new SecurityException(Messages.localized("security.general.utility.initialization",
				CurrentThreadInterrupt.class.getSimpleName()));
	}
	// </editor-fold>

	// <editor-fold desc="Recognition">
	/**
	 * Tells whether an access is the idiom. A method reference never is, since
	 * another thread may run it. A class that also interrupts a thread it got in
	 * any other way, or whose class file cannot be read, gets no exception. Calls
	 * inside the JDK are judged as before.
	 *
	 * @param access the access to judge
	 * @return whether it can only interrupt the thread that runs it
	 */
	public static boolean isMadeBy(@Nonnull JavaAccess<?> access) {
		if (!(access instanceof JavaMethodCall) || !INTERRUPT_CALL.equals(access.getTarget().getFullName())) {
			return false;
		}
		JavaClass caller = access.getOriginOwner();
		Optional<URI> classFile = caller.getSource().map(Source::getUri);
		if (classFile.isEmpty() || JDK_SCHEME.equals(classFile.get().getScheme())) {
			return false;
		}
		try (InputStream input = classFile.get().toURL().openStream()) {
			return interruptsOnlyTheCurrentThread(input.readAllBytes());
		} catch (IOException | RuntimeException unreadable) {
			return false;
		}
	}

	/**
	 * Tells whether each call of {@code Thread.interrupt()} in a class file
	 * directly follows a call of {@code Thread.currentThread()}, and no call of
	 * another class can be reported as made by this one.
	 *
	 * @param classFile the bytes of a class file
	 * @return whether no call can interrupt another thread
	 */
	static boolean interruptsOnlyTheCurrentThread(@Nonnull byte[] classFile) {
		InterruptVisitor visitor = new InterruptVisitor();
		new ClassReader(classFile).accept(visitor, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
		return !visitor.interruptsAnotherThread && visitor.declaredMethods.containsAll(visitor.compilerNamedCalls);
	}
	// </editor-fold>

	// <editor-fold desc="Visitors">
	/**
	 * Looks through every method of a class.
	 */
	private static final class InterruptVisitor extends ClassVisitor {

		/** Whether some call may interrupt a thread other than the current one. */
		private boolean interruptsAnotherThread;

		/** The name of the class, as class files write it. */
		private String className;

		/** The methods the class declares, each as owner, name and descriptor. */
		@Nonnull
		private final Set<String> declaredMethods = new HashSet<>();

		/**
		 * The called methods named like the ones a compiler generates. ArchUnit reports
		 * what such a method does as done by its caller, even from another class.
		 */
		@Nonnull
		private final Set<String> compilerNamedCalls = new HashSet<>();

		/**
		 * Creates the visitor.
		 */
		private InterruptVisitor() {
			super(ASM_API);
		}

		/**
		 * Notes the name of the class.
		 */
		@Override
		public void visit(int version, int access, String name, String signature, String superName,
				String[] interfaces) {
			className = name;
		}

		/**
		 * Notes a called method if its name looks generated.
		 *
		 * @param owner      the class named in the call
		 * @param name       the name of the method
		 * @param descriptor its descriptor
		 */
		private void noteCall(@Nonnull String owner, @Nonnull String name, @Nonnull String descriptor) {
			if (name.startsWith("access$") || name.startsWith("lambda$")) { //$NON-NLS-1$ //$NON-NLS-2$
				compilerNamedCalls.add(owner + '.' + name + descriptor);
			}
		}

		/**
		 * Starts one method.
		 *
		 * @return the visitor for its instructions
		 */
		@Override
		public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
				String[] exceptions) {
			declaredMethods.add(className + '.' + name + descriptor);
			return new InstructionVisitor(this);
		}
	}

	/**
	 * Remembers whether the instruction before was {@code Thread.currentThread()}.
	 * Every other instruction ends that, and so does a label: without debug
	 * information it marks a place other code may jump to with another thread.
	 */
	private static final class InstructionVisitor extends MethodVisitor {

		/** The visitor of the class, which keeps the result. */
		@Nonnull
		private final InterruptVisitor result;

		/** Whether the instruction before returned the current thread. */
		private boolean currentThreadIsNext;

		/**
		 * Creates the visitor.
		 *
		 * @param result the visitor of the class
		 */
		private InstructionVisitor(@Nonnull InterruptVisitor result) {
			super(ASM_API);
			this.result = result;
		}

		/** Judges a call of {@code interrupt()} and notes the current thread. */
		@Override
		public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
			result.noteCall(owner, name, descriptor);
			boolean ofThread = THREAD_OWNER.equals(owner);
			if (ofThread && "interrupt".equals(name) && !currentThreadIsNext) { //$NON-NLS-1$
				result.interruptsAnotherThread = true;
			}
			currentThreadIsNext = ofThread && "currentThread".equals(name); //$NON-NLS-1$
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitLabel(Label label) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitInsn(int opcode) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitIntInsn(int opcode, int operand) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitVarInsn(int opcode, int varIndex) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitTypeInsn(int opcode, String type) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
			currentThreadIsNext = false;
		}

		/** Notes referenced methods and ends the memory of the current thread. */
		@Override
		public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrapMethodHandle,
				Object... bootstrapMethodArguments) {
			for (Object argument : bootstrapMethodArguments) {
				if (argument instanceof Handle method) {
					result.noteCall(method.getOwner(), method.getName(), method.getDesc());
				}
			}
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitJumpInsn(int opcode, Label label) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitLdcInsn(Object value) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitIincInsn(int varIndex, int increment) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
			currentThreadIsNext = false;
		}

		/** Ends the memory of the current thread. */
		@Override
		public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
			currentThreadIsNext = false;
		}
	}
	// </editor-fold>
}

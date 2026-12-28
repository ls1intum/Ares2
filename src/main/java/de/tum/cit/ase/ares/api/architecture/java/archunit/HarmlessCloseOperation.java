package de.tum.cit.ase.ares.api.architecture.java.archunit;

//<editor-fold desc="Imports">
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Optional;

import javax.annotation.Nonnull;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.Source;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.ClassReader;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Handle;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Label;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.MethodVisitor;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Opcodes;

import de.tum.cit.ase.ares.api.localization.Messages;
//</editor-fold>

/**
 * Recognises a window that is told to do nothing, to hide or to close itself
 * when the user closes it. Only {@code EXIT_ON_CLOSE} ends the program, but
 * ArchUnit reports only that {@code setDefaultCloseOperation} is called, not
 * with which value. This class reads the class file, where a constant value
 * stands directly before the call.
 */
public final class HarmlessCloseOperation {

	// <editor-fold desc="Attributes">
	/** The method this class looks at. */
	@Nonnull
	private static final String METHOD_NAME = "setDefaultCloseOperation";

	/** The parameter list of the method, as class files write it. */
	@Nonnull
	private static final String METHOD_DESCRIPTOR = "(I)V";

	/** The end of the method's full name, as ArchUnit writes it. */
	@Nonnull
	private static final String CALL_SUFFIX = "." + METHOD_NAME + "(int)";
	// </editor-fold>

	// <editor-fold desc="Constructor">
	/**
	 * Prevents instantiation, since this class only offers static helpers.
	 */
	private HarmlessCloseOperation() {
		throw new SecurityException(Messages.localized("security.general.utility.initialization",
				HarmlessCloseOperation.class.getSimpleName()));
	}
	// </editor-fold>

	// <editor-fold desc="Recognition">
	/**
	 * Tells whether an access sets a close operation that cannot end the program. A
	 * method reference never does, since its value is not known. A class that also
	 * passes any other value, or whose class file cannot be read, gets no
	 * exception.
	 *
	 * @param access the access to judge
	 * @return whether the window can at most close itself
	 */
	public static boolean isSetBy(@Nonnull JavaAccess<?> access) {
		if (!(access instanceof JavaMethodCall) || !access.getTarget().getFullName().endsWith(CALL_SUFFIX)) {
			return false;
		}
		Optional<URI> classFile = access.getOriginOwner().getSource().map(Source::getUri);
		if (classFile.isEmpty()) {
			return false;
		}
		try (InputStream input = classFile.get().toURL().openStream()) {
			return setsOnlyHarmlessOperations(input.readAllBytes());
		} catch (IOException | RuntimeException unreadable) {
			return false;
		}
	}

	/**
	 * Tells whether each call of the method in a class file directly follows one of
	 * the three harmless constants, whatever class it is made on, and no call of
	 * another class can be reported as made by this one.
	 *
	 * @param classFile the bytes of a class file
	 * @return whether no call can pass another value
	 */
	private static boolean setsOnlyHarmlessOperations(@Nonnull byte[] classFile) {
		CloseOperationVisitor visitor = new CloseOperationVisitor();
		new ClassReader(classFile).accept(visitor, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
		return !visitor.setsAnotherOperation && visitor.holdsEveryReportedCall();
	}
	// </editor-fold>

	// <editor-fold desc="Visitors">
	/**
	 * Looks through every method of a class.
	 */
	private static final class CloseOperationVisitor extends CompilerNamedCallVisitor {

		/** Whether some call may pass a value other than a harmless constant. */
		private boolean setsAnotherOperation;

		/** Starts the instructions of one method. */
		@Override
		MethodVisitor instructionVisitor() {
			return new ConstantVisitor(this);
		}
	}

	/**
	 * Remembers whether the instruction before put a harmless constant on the
	 * stack. Every other instruction ends that, and so does a label: without debug
	 * information it marks a place other code may jump to with another value.
	 */
	private static final class ConstantVisitor extends MethodVisitor {

		/** The visitor of the class, which keeps the result. */
		@Nonnull
		private final CloseOperationVisitor result;

		/** Whether the instruction before was a harmless constant. */
		private boolean harmlessConstantIsNext;

		/**
		 * Creates the visitor.
		 *
		 * @param result the visitor of the class
		 */
		private ConstantVisitor(@Nonnull CloseOperationVisitor result) {
			super(CompilerNamedCallVisitor.ASM_API);
			this.result = result;
		}

		/**
		 * Notes the constants of doing nothing, hiding and disposing: 0, 1 and 2.
		 */
		@Override
		public void visitInsn(int opcode) {
			harmlessConstantIsNext = opcode == Opcodes.ICONST_0 || opcode == Opcodes.ICONST_1
					|| opcode == Opcodes.ICONST_2;
		}

		/** Judges a call of the method and ends the memory of the constant. */
		@Override
		public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
			result.noteCall(owner, name, descriptor);
			if (METHOD_NAME.equals(name) && METHOD_DESCRIPTOR.equals(descriptor) && !harmlessConstantIsNext) {
				result.setsAnotherOperation = true;
			}
			harmlessConstantIsNext = false;
		}

		/** Notes referenced methods and ends the memory of the constant. */
		@Override
		public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrapMethodHandle,
				Object... bootstrapMethodArguments) {
			result.noteReferences(bootstrapMethodArguments);
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitLabel(Label label) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitIntInsn(int opcode, int operand) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitVarInsn(int opcode, int varIndex) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitTypeInsn(int opcode, String type) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitJumpInsn(int opcode, Label label) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitLdcInsn(Object value) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitIincInsn(int varIndex, int increment) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
			harmlessConstantIsNext = false;
		}

		/** Ends the memory of the constant. */
		@Override
		public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
			harmlessConstantIsNext = false;
		}
	}
	// </editor-fold>
}

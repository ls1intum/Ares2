package de.tum.cit.ase.ares.api.architecture.java.archunit;

import java.util.HashSet;
import java.util.Set;

import javax.annotation.Nonnull;

import com.tngtech.archunit.thirdparty.org.objectweb.asm.ClassVisitor;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Handle;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.MethodVisitor;
import com.tngtech.archunit.thirdparty.org.objectweb.asm.Opcodes;

/**
 * Reads a class file and notes calls of methods named like the ones a compiler
 * generates. ArchUnit reports what such a method does as done by its caller,
 * even from another class. Reading the caller's class file alone then proves
 * nothing about a reported call.
 */
abstract class CompilerNamedCallVisitor extends ClassVisitor {

	/** The ASM API level, the newest one the ASM inside ArchUnit offers. */
	static final int ASM_API = Opcodes.ASM9;

	/** The name of the class, as class files write it. */
	private String className;

	/** The methods the class declares, each as owner, name and descriptor. */
	@Nonnull
	private final Set<String> declaredMethods = new HashSet<>();

	/** The called methods whose names look generated, written the same way. */
	@Nonnull
	private final Set<String> compilerNamedCalls = new HashSet<>();

	/** Creates the visitor. */
	CompilerNamedCallVisitor() {
		super(ASM_API);
	}

	/**
	 * Creates the visitor for the instructions of one method. It has to pass every
	 * called method to {@link #noteCall} and every value a dynamic call is set up
	 * with to {@link #noteReferences}.
	 *
	 * @return the visitor
	 */
	@Nonnull
	abstract MethodVisitor instructionVisitor();

	/** Notes the name of the class. */
	@Override
	public final void visit(int version, int access, String name, String signature, String superName,
			String[] interfaces) {
		className = name;
	}

	/**
	 * Notes and starts one method.
	 *
	 * @return the visitor for its instructions
	 */
	@Override
	public final MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
			String[] exceptions) {
		declaredMethods.add(className + '.' + name + descriptor);
		return instructionVisitor();
	}

	/**
	 * Notes a called method if its name looks generated.
	 *
	 * @param owner      the class named in the call
	 * @param name       the name of the method
	 * @param descriptor its descriptor
	 */
	final void noteCall(@Nonnull String owner, @Nonnull String name, @Nonnull String descriptor) {
		if (name.startsWith("access$") || name.startsWith("lambda$")) { //$NON-NLS-1$ //$NON-NLS-2$
			compilerNamedCalls.add(owner + '.' + name + descriptor);
		}
	}

	/**
	 * Notes the methods a lambda or a method reference names.
	 *
	 * @param bootstrapMethodArguments the values the dynamic call is set up with
	 */
	final void noteReferences(@Nonnull Object... bootstrapMethodArguments) {
		for (Object argument : bootstrapMethodArguments) {
			if (argument instanceof Handle method) {
				noteCall(method.getOwner(), method.getName(), method.getDesc());
			}
		}
	}

	/**
	 * Tells whether every call reported for the class stands in its class file.
	 *
	 * @return whether it declares each method it calls whose name looks generated
	 */
	final boolean holdsEveryReportedCall() {
		return declaredMethods.containsAll(compilerNamedCalls);
	}
}

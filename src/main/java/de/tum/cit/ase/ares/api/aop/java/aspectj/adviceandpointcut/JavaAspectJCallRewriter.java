package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.Label;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJCheckedCalls;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJUnfinishedObjects;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJUnobservableAccessCheck;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJWeavingCheck;

/**
 * Lets the Ares aspects check the calls AspectJ cannot weave. While a woven
 * class loads, the agent uses this class to put a check before each checked
 * call through {@code super} and each {@code super(...)}, and to lead each
 * checked method or constructor reference through a hidden method that asks
 * first. An override that only hands on gets no check, since whoever calls it
 * is checked. Every original instruction stays.
 */
public final class JavaAspectJCallRewriter implements ClassFileTransformer {

	/**
	 * How the name of a hidden method starts. The name of the method holding the
	 * reference and a number follow, so a refusal can name the student's method.
	 */
	static final String HIDDEN_METHOD_PREFIX = "lambda$ares$";

	/** The marker of a woven class, as its class file names it. */
	@Nonnull
	private static final String MARKER = "L" + JavaAspectJWeavingCheck.MARKER.replace('.', '/') + ";";

	/**
	 * The internal name of the class holding the checks the rewritten code calls.
	 */
	@Nonnull
	private static final String CHECK = JavaAspectJCallRewriter.class.getPackageName().replace('.', '/')
			+ "/JavaAspectJCallCheck";

	/** The method that links a check into the rewritten code. */
	@Nonnull
	private static final Handle LINK = new Handle(Opcodes.H_INVOKESTATIC, CHECK, "link",
			"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/Class;"
					+ "Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;)Ljava/lang/invoke/CallSite;",
			false);

	/**
	 * The method that links the return to the original names when deserialising.
	 */
	@Nonnull
	private static final Handle LINK_RESTORE = new Handle(Opcodes.H_INVOKESTATIC, CHECK, "linkRestore",
			"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;)"
					+ "Ljava/lang/invoke/CallSite;",
			false);

	/** The descriptor of the source an XML parser reads. */
	@Nonnull
	private static final String XML_SOURCE = "Lorg/xml/sax/InputSource;";

	/**
	 * The methods that return the reader, parser or resolver inside another one, or
	 * the proxy selector of an HTTP client.
	 */
	@Nonnull
	private static final Set<String> READER_GETTERS = Set.of("getXMLReader()Lorg/xml/sax/XMLReader;",
			"getParent()Lorg/xml/sax/XMLReader;", "getParser()Lorg/xml/sax/Parser;",
			"getEntityResolver()Lorg/xml/sax/EntityResolver;", "proxy()Ljava/util/Optional;",
			"getThreadFactory()Ljava/util/concurrent/ThreadFactory;",
			"getFactory()Ljava/util/concurrent/ForkJoinPool$ForkJoinWorkerThreadFactory;");

	/** The descriptor of what chooses the proxies of an HTTP client. */
	@Nonnull
	private static final String PROXY_SELECTOR = "Ljava/net/ProxySelector;";

	/** The descriptors of the factories a pool makes its threads with. */
	@Nonnull
	private static final Set<String> THREAD_FACTORIES = Set.of("Ljava/util/concurrent/ThreadFactory;",
			"Ljava/util/concurrent/ForkJoinPool$ForkJoinWorkerThreadFactory;");

	/** The descriptors of the handlers a {@code SAXParser} is given. */
	@Nonnull
	private static final Set<String> XML_HANDLERS = Set.of("Lorg/xml/sax/helpers/DefaultHandler;",
			"Lorg/xml/sax/HandlerBase;");

	/** The descriptor of an array of options for opening a file. */
	@Nonnull
	private static final String OPTION_ARRAY = "[Ljava/nio/file/OpenOption;";

	/** The descriptor of a set, which holds such options in other methods. */
	@Nonnull
	private static final String OPTION_SET = "Ljava/util/Set;";

	/** The descriptors of a collection and an array holding a batch of tasks. */
	@Nonnull
	private static final Set<String> BATCHES = Set.of("Ljava/util/Collection;", "[Ljava/util/concurrent/ForkJoinTask;");

	/** Creates the transformer. */
	JavaAspectJCallRewriter() {
	}

	/**
	 * Prepares every woven class loaded from now on. The checked calls are read
	 * first: the JVM offers a class that loads during a transformation to no
	 * transformer, so preparing a class must load none itself. If they cannot be
	 * read, no class can be prepared.
	 *
	 * @param instrumentation the agent's handle to the JVM
	 */
	public static void install(@Nonnull Instrumentation instrumentation) {
		try {
			mayBeChecked("java/io/FileReader", "<init>", "(Ljava/lang/String;)V");
		} catch (SecurityException | LinkageError unreadable) {
			return;
		}
		instrumentation.addTransformer(new JavaAspectJCallRewriter());
	}

	/**
	 * Whether the agent prepared a class. The class is loaded now, before any
	 * student code runs, but not initialised. Without the agent, for a class loaded
	 * before it or for one it could not change, the answer is no.
	 *
	 * @param className the binary name
	 * @return {@code true} if its calls are checked while it runs
	 */
	public static boolean covers(@Nonnull String className) {
		try {
			return JavaAspectJRewrittenClasses
					.contains(Class.forName(className, false, JavaAspectJCallRewriter.class.getClassLoader()));
		} catch (ClassNotFoundException | LinkageError notLoaded) {
			return false;
		}
	}

	/**
	 * Prepares a woven class. On any failure the class stays as it is and is not
	 * remembered, so an AspectJ policy refuses its unwoven calls.
	 */
	@Override
	@Nullable
	public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain domain,
			byte[] classFile) {
		if (loader == null || className == null || !holdsMarker(classFile)) {
			return null;
		}
		try {
			Set<String> checkedOverrides = new HashSet<>();
			byte[] rewritten = rewrite(classFile, checkedOverrides);
			JavaAspectJRewrittenClasses.add(loader, className.replace('/', '.'), checkedOverrides,
					JavaAspectJUnobservableAccessCheck.bridgesOf(classFile));
			return rewritten;
		} catch (RuntimeException | Error unchanged) {
			return null;
		}
	}

	/**
	 * Whether a class file names the marker.
	 *
	 * @param classFile the class file
	 * @return {@code true} if it does
	 */
	private static boolean holdsMarker(@Nonnull byte[] classFile) {
		return new String(classFile, StandardCharsets.ISO_8859_1).contains(MARKER);
	}

	/**
	 * Rewrites one class file. A first pass finds what the second needs to know in
	 * advance: the free local variables and the serialisable references.
	 *
	 * @param classFile        the class file
	 * @param checkedOverrides takes the names and parameter types of the overrides
	 *                         whose call of the overridden method gets a check
	 * @return the new class file, or {@code null} if nothing had to change
	 */
	@Nullable
	static byte[] rewrite(@Nonnull byte[] classFile, @Nonnull Set<String> checkedOverrides) {
		ClassReader reader = new ClassReader(classFile);
		Set<String> handOns = JavaAspectJUnobservableAccessCheck.overridesHandingOn(classFile);
		Rewriting survey = new Rewriting(new ClassWriter(0), new Rewriting(null, null, handOns, checkedOverrides),
				handOns, checkedOverrides);
		reader.accept(survey, ClassReader.EXPAND_FRAMES);
		if (!survey.changed) {
			return null;
		}
		ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
		reader.accept(new Rewriting(writer, survey, handOns, checkedOverrides), ClassReader.EXPAND_FRAMES);
		return writer.toByteArray();
	}

	/**
	 * Whether the aspects may check a call, by its name alone. The class it names
	 * must not be loaded here, so the check decides about it when it is linked.
	 *
	 * @param owner      the internal name of the class the call names
	 * @param name       the method name
	 * @param descriptor the method descriptor
	 * @return {@code false} if they never do
	 */
	private static boolean mayBeChecked(@Nonnull String owner, @Nonnull String name, @Nonnull String descriptor) {
		return !owner.startsWith("[") && Checked.CALLS.hasName(owner.replace('/', '.'), name)
				&& !("<init>".equals(name) && ("java/lang/Object".equals(owner)
						|| JavaAspectJUnobservableAccessCheck.opensNothing(owner.replace('/', '.'),
								JavaAspectJUnobservableAccessCheck.parameterTypesOf(descriptor))));
	}

	/**
	 * Whether a call may hand tasks to a pool, by its name alone.
	 *
	 * @param owner      the internal name of the class the call names
	 * @param name       the method name
	 * @param descriptor the method descriptor
	 * @return {@code false} if it never does
	 */
	private static boolean mayHandOver(@Nonnull String owner, @Nonnull String name, @Nonnull String descriptor) {
		return Checked.HAND_OVERS.hasName(owner.replace('/', '.'), name)
				&& (!descriptor.startsWith("()") || Checked.WORKER_STARTS.hasName(owner.replace('/', '.'), name));
	}

	/** Holds the checked calls, read when the agent starts. */
	private static final class Checked {

		/** The calls the aspects check in any area. */
		@Nonnull
		private static final JavaAspectJCheckedCalls CALLS = JavaAspectJCheckedCalls
				.of(EnumSet.allOf(JavaAOPTestCaseSupported.class));

		/** The calls that hand tasks to a pool. */
		@Nonnull
		private static final JavaAspectJCheckedCalls HAND_OVERS = JavaAspectJCheckedCalls.ofPointcuts(
				JavaAOPTestCaseSupported.THREAD_CREATION,
				Set.of("taskBatchCalls", "taskHandingCalls", "forkingBatchCalls", "workerStartingCalls"));

		/** The pool calls that can start threads without a task. */
		@Nonnull
		private static final JavaAspectJCheckedCalls WORKER_STARTS = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.THREAD_CREATION, Set.of("workerStartingCalls"));
	}

	/** Rewrites one class while ASM reads it. */
	private static final class Rewriting extends ClassVisitor {

		/** What the first pass found. */
		@Nullable
		private final Rewriting survey;

		/** The overrides of the class that only hand on. */
		@Nonnull
		private final Set<String> handOns;

		/** Takes the overrides whose call of the overridden method gets a check. */
		@Nonnull
		private final Set<String> checkedOverrides;

		/** The number of local variables of each method, by name and descriptor. */
		@Nonnull
		private final Map<String, Integer> localVariables = new HashMap<>();

		/**
		 * The hidden methods of serialisable references, each with the kind, class,
		 * name and descriptor of the method it stands for, on lines of their own.
		 */
		@Nonnull
		private final StringJoiner serialisable = new StringJoiner("\n");

		/** Writes the hidden methods once the class's own members are written. */
		@Nonnull
		private final List<Runnable> hiddenMethods = new ArrayList<>();

		/** The internal name of the class. */
		@Nullable
		private String self;

		/** The internal name of its superclass. */
		@Nullable
		private String superName;

		/** Whether the class is an interface. */
		private boolean isInterface;

		/** Whether anything had to change. */
		private boolean changed;

		/**
		 * Creates one pass.
		 *
		 * @param next             writes the class
		 * @param survey           what the first pass found, empty during that pass
		 * @param handOns          the overrides of the class that only hand on
		 * @param checkedOverrides takes the overrides whose call of the overridden
		 *                         method gets a check
		 */
		Rewriting(@Nullable ClassVisitor next, @Nullable Rewriting survey, @Nonnull Set<String> handOns,
				@Nonnull Set<String> checkedOverrides) {
			super(Opcodes.ASM9, next);
			this.survey = survey;
			this.handOns = handOns;
			this.checkedOverrides = checkedOverrides;
		}

		@Override
		public void visit(int version, int access, String name, String signature, String superName,
				String[] interfaces) {
			this.self = name;
			this.superName = superName;
			this.isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
			super.visit(version, access, name, signature, superName, interfaces);
		}

		@Override
		public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
				String[] exceptions) {
			boolean handsOn = (access & Opcodes.ACC_BRIDGE) != 0 || handOns.contains(JavaAspectJUnobservableAccessCheck
					.methodKey(name, JavaAspectJUnobservableAccessCheck.parameterTypesOf(descriptor)));
			return new MethodRewriting(super.visitMethod(access, name, descriptor, signature, exceptions), name,
					descriptor, handsOn);
		}

		@Override
		public void visitEnd() {
			hiddenMethods.forEach(Runnable::run);
			super.visitEnd();
		}

		/**
		 * Writes one step of the check.
		 *
		 * @param method the method to write to
		 * @param step   what the step does, see the class holding the checks
		 * @param type   the descriptor of the step
		 * @param target the checked method
		 */
		private static void visitStep(@Nonnull MethodVisitor method, @Nonnull String step, @Nonnull String type,
				@Nonnull Target target) {
			method.visitInvokeDynamicInsn(step, type, LINK, Type.getObjectType(target.owner()), target.name(),
					Type.getMethodType(target.descriptor()), target.form());
		}

		/**
		 * Whether a call may return the guard Ares put before an XML reader, parser,
		 * resolver or proxy selector.
		 *
		 * @param name       the method name
		 * @param descriptor the method descriptor
		 * @return {@code false} if it never does
		 */
		private static boolean mayReturnGuard(@Nonnull String name, @Nonnull String descriptor) {
			return READER_GETTERS.contains(name + descriptor);
		}

		/**
		 * Replaces a guard the call returned by the reader, parser, resolver or proxy
		 * selector of the code.
		 *
		 * @param method the method to write to
		 * @param target the called method
		 */
		private static void visitOwnReader(@Nonnull MethodVisitor method, @Nonnull Target target) {
			String type = Type.getReturnType(target.descriptor()).getDescriptor();
			visitStep(method, "ownReader", "(" + type + ")" + type, target);
		}

		/**
		 * Adds the hidden method a reference is led through.
		 *
		 * @param reference     the reference
		 * @param captured      the types of the values it holds already
		 * @param enclosingName the name of the method holding the reference
		 * @return the reference to the hidden method
		 */
		@Nonnull
		private Handle leadThroughHiddenMethod(@Nonnull Handle reference, @Nonnull Type[] captured,
				@Nonnull String enclosingName) {
			boolean onObject = reference.getTag() == Opcodes.H_INVOKEVIRTUAL
					|| reference.getTag() == Opcodes.H_INVOKEINTERFACE;
			boolean creates = reference.getTag() == Opcodes.H_NEWINVOKESPECIAL;
			if (!onObject && !creates && reference.getTag() != Opcodes.H_INVOKESTATIC) {
				throw new IllegalArgumentException(reference.toString());
			}
			List<Type> parameters = new ArrayList<>();
			if (onObject) {
				parameters.add(Type.getObjectType(reference.getOwner()));
			}
			parameters.addAll(Arrays.asList(Type.getArgumentTypes(reference.getDesc())));
			for (int i = 0; i < captured.length; i++) {
				parameters.set(i, captured[i]);
			}
			return addHiddenMethod(reference, new Target(reference.getOwner(), reference.getName(), reference.getDesc(),
					onObject ? Target.ON_OBJECT : Target.WITHOUT_OBJECT), parameters, enclosingName);
		}

		/**
		 * Adds a hidden method that makes a checked call.
		 *
		 * @param reference     what it calls
		 * @param target        the checked method
		 * @param parameters    its parameter types, the receiver first
		 * @param enclosingName the name of the method it is for
		 * @return the reference to the hidden method
		 */
		@Nonnull
		private Handle addHiddenMethod(@Nonnull Handle reference, @Nonnull Target target,
				@Nonnull List<Type> parameters, @Nonnull String enclosingName) {
			Type result = reference.getTag() == Opcodes.H_NEWINVOKESPECIAL ? Type.getObjectType(reference.getOwner())
					: Type.getReturnType(reference.getDesc());
			String descriptor = Type.getMethodDescriptor(result, parameters.toArray(new Type[0]));
			String name = HIDDEN_METHOD_PREFIX + enclosingName.replace("<init>", "new").replace("<clinit>", "static")
					+ "$" + hiddenMethods.size();
			hiddenMethods.add(() -> writeHiddenMethod(name, descriptor, reference, target, parameters, result));
			return new Handle(Opcodes.H_INVOKESTATIC, self, name, descriptor, isInterface);
		}

		/**
		 * Writes a hidden method: it copies the options of an opening, asks the
		 * aspects, makes the original call and reports what that opened.
		 *
		 * @param name       its name
		 * @param descriptor its descriptor
		 * @param reference  what it calls
		 * @param target     the checked method
		 * @param parameters its parameter types, the receiver first
		 * @param result     its return type
		 */
		private void writeHiddenMethod(@Nonnull String name, @Nonnull String descriptor, @Nonnull Handle reference,
				@Nonnull Target target, @Nonnull List<Type> parameters, @Nonnull Type result) {
			boolean creates = reference.getTag() == Opcodes.H_NEWINVOKESPECIAL;
			MethodVisitor method = super.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
					name, descriptor, null, null);
			method.visitCode();
			int options = optionsAmong(parameters);
			if (options >= 0) {
				String type = parameters.get(options).getDescriptor();
				method.visitVarInsn(Opcodes.ALOAD, slotOf(parameters, options));
				visitStep(method, "copyOptions", "(" + type + ")" + type, target);
				method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, options));
			}
			if (reference.getTag() != Opcodes.H_INVOKESTATIC
					&& JavaAspectJUnobservableAccessCheck.readsXmlSource(reference.getName(), reference.getDesc())) {
				String type = parameters.get(1).getDescriptor();
				method.visitVarInsn(Opcodes.ALOAD, 0);
				method.visitVarInsn(Opcodes.ALOAD, slotOf(parameters, 1));
				visitStep(method, "copySource", "(" + parameters.get(0).getDescriptor() + type + ")" + type, target);
				method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, 1));
			}
			if (reference.getTag() != Opcodes.H_INVOKESTATIC && "parse".equals(reference.getName())
					&& parameters.size() > 2 && XML_HANDLERS.contains(parameters.get(2).getDescriptor())) {
				String type = parameters.get(2).getDescriptor();
				method.visitVarInsn(Opcodes.ALOAD, 0);
				method.visitVarInsn(Opcodes.ALOAD, slotOf(parameters, 2));
				visitStep(method, "handHandler", "(" + parameters.get(0).getDescriptor() + type + ")" + type, target);
				method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, 2));
			}
			int selector = reference.getTag() == Opcodes.H_INVOKESTATIC ? 0 : 1;
			if ((selector == 0 ? "setDefault" : "proxy").equals(reference.getName())
					&& reference.getDesc().startsWith("(" + PROXY_SELECTOR + ")")) {
				String type = parameters.get(selector).getDescriptor();
				method.visitVarInsn(Opcodes.ALOAD, slotOf(parameters, selector));
				visitStep(method, "watchSelector", "(" + type + ")" + PROXY_SELECTOR, target);
				method.visitTypeInsn(Opcodes.CHECKCAST, parameters.get(selector).getInternalName());
				method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, selector));
			}
			boolean called = !creates && reference.getTag() != Opcodes.H_INVOKESTATIC;
			for (int i = called ? 1 : 0; i < parameters.size(); i++) {
				String type = parameters.get(i).getDescriptor();
				if (THREAD_FACTORIES.contains(type)) {
					if (called) {
						method.visitVarInsn(Opcodes.ALOAD, 0);
					}
					method.visitVarInsn(Opcodes.ALOAD, slotOf(parameters, i));
					visitStep(method, "handFactory",
							"(" + (called ? parameters.get(0).getDescriptor() : "") + type + ")" + type, target);
					method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, i));
				}
			}
			String arguments = descriptor.substring(0, descriptor.indexOf(')') + 1);
			load(method, parameters);
			visitStep(method, "check", arguments + "V", target);
			boolean handsOver = !creates && mayHandOver(reference.getOwner(), reference.getName(), reference.getDesc());
			int first = reference.getTag() == Opcodes.H_INVOKESTATIC ? 0 : 1;
			boolean batch = handsOver && parameters.size() > first
					&& BATCHES.contains(parameters.get(first).getDescriptor());
			boolean returnsBatch = batch && first == 0 && result.equals(parameters.get(0));
			int given = slotOf(parameters, parameters.size());
			if (returnsBatch) {
				method.visitVarInsn(Opcodes.ALOAD, 0);
				method.visitVarInsn(Opcodes.ASTORE, given);
			}
			if (handsOver) {
				load(method, parameters);
				visitStep(method, "handOver", arguments + (batch ? parameters.get(first).getDescriptor() : "V"),
						target);
				if (batch) {
					method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, first));
				}
			}
			Label start = new Label();
			Label end = new Label();
			Label failed = new Label();
			method.visitTryCatchBlock(start, end, failed, null);
			method.visitLabel(start);
			if (options >= 0) {
				load(method, parameters);
				visitStep(method, "openOptions", arguments + parameters.get(options).getDescriptor(), target);
				method.visitVarInsn(Opcodes.ASTORE, slotOf(parameters, options));
			}
			if (creates) {
				method.visitTypeInsn(Opcodes.NEW, reference.getOwner());
				method.visitInsn(Opcodes.DUP);
			}
			load(method, parameters);
			method.visitMethodInsn(opcodeOf(reference), reference.getOwner(), reference.getName(), reference.getDesc(),
					reference.isInterface());
			method.visitLabel(end);
			visitStep(method, "release", "()V", target);
			if (handsOver) {
				visitStep(method, "finished", "()V", target);
			}
			if (mayReturnGuard(reference.getName(), reference.getDesc())) {
				visitOwnReader(method, target);
			}
			if (returnsBatch) {
				String type = result.getDescriptor();
				method.visitVarInsn(Opcodes.ALOAD, 0);
				method.visitVarInsn(Opcodes.ALOAD, given);
				visitStep(method, "givenBatch", "(" + type + type + type + ")" + type, target);
			}
			if (result.getSort() == Type.OBJECT) {
				boolean onObject = !creates && reference.getTag() != Opcodes.H_INVOKESTATIC;
				method.visitInsn(Opcodes.DUP);
				if (onObject) {
					method.visitVarInsn(Opcodes.ALOAD, 0);
				}
				visitStep(method, "opened",
						onObject ? "(Ljava/lang/Object;Ljava/lang/Object;)V" : "(Ljava/lang/Object;)V", target);
			}
			method.visitInsn(result.getOpcode(Opcodes.IRETURN));
			method.visitLabel(failed);
			method.visitFrame(Opcodes.F_SAME1, 0, null, 1, new Object[] { "java/lang/Throwable" });
			visitStep(method, "release", "()V", target);
			if (handsOver) {
				visitStep(method, "finished", "()V", target);
			}
			method.visitInsn(Opcodes.DUP);
			visitStep(method, "failed", "(Ljava/lang/Throwable;)V", target);
			method.visitInsn(Opcodes.ATHROW);
			method.visitMaxs(0, 0);
			method.visitEnd();
		}

		/**
		 * Returns the instruction that calls what a reference names.
		 *
		 * @param reference the reference
		 * @return the instruction
		 */
		private static int opcodeOf(@Nonnull Handle reference) {
			return switch (reference.getTag()) {
			case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC;
			case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
			case Opcodes.H_INVOKEVIRTUAL -> Opcodes.INVOKEVIRTUAL;
			default -> Opcodes.INVOKESPECIAL;
			};
		}

		/**
		 * Finds the parameter holding the options a file is opened with, the last one
		 * that is an array or a set of them after the file.
		 *
		 * @param parameters the parameter types
		 * @return its position, or -1
		 */
		private static int optionsAmong(@Nonnull List<Type> parameters) {
			int options = -1;
			for (int i = 1; i < parameters.size(); i++) {
				String type = parameters.get(i).getDescriptor();
				if (type.equals(OPTION_ARRAY) || type.equals(OPTION_SET)) {
					options = i;
				}
			}
			return options;
		}

		/**
		 * Returns the local variable a parameter starts at.
		 *
		 * @param parameters the parameter types
		 * @param position   the position of the parameter
		 * @return the variable
		 */
		private static int slotOf(@Nonnull List<Type> parameters, int position) {
			return parameters.subList(0, position).stream().mapToInt(Type::getSize).sum();
		}

		/**
		 * Loads all parameters of a static method.
		 *
		 * @param method     the method to write to
		 * @param parameters the parameter types
		 */
		private static void load(@Nonnull MethodVisitor method, @Nonnull List<Type> parameters) {
			for (int i = 0; i < parameters.size(); i++) {
				method.visitVarInsn(parameters.get(i).getOpcode(Opcodes.ILOAD), slotOf(parameters, i));
			}
		}

		/** Rewrites the calls of one method. */
		private final class MethodRewriting extends MethodVisitor {

			/** The name of the method. */
			@Nonnull
			private final String methodName;

			/** The name and descriptor of the method. */
			@Nonnull
			private final String methodKey;

			/** Whether the method only hands on to the one it overrides. */
			private final boolean handsOn;

			/** The objects the method created with new and has not finished yet. */
			@Nonnull
			private final JavaAspectJUnfinishedObjects unfinishedObjects = new JavaAspectJUnfinishedObjects();

			/**
			 * Creates the visitor for one method.
			 *
			 * @param next       writes the method
			 * @param name       the name of the method
			 * @param descriptor the descriptor of the method
			 * @param handsOn    whether the method only hands on to the one it overrides
			 */
			MethodRewriting(@Nullable MethodVisitor next, @Nonnull String name, @Nonnull String descriptor,
					boolean handsOn) {
				super(Opcodes.ASM9, next);
				this.methodName = name;
				this.methodKey = name + descriptor;
				this.handsOn = handsOn;
			}

			@Override
			public void visitCode() {
				super.visitCode();
				if ("$deserializeLambda$(Ljava/lang/invoke/SerializedLambda;)Ljava/lang/Object;".equals(methodKey)
						&& survey.serialisable.length() > 0) {
					super.visitVarInsn(Opcodes.ALOAD, 0);
					super.visitInvokeDynamicInsn("restore",
							"(Ljava/lang/invoke/SerializedLambda;)Ljava/lang/invoke/SerializedLambda;", LINK_RESTORE,
							survey.serialisable.toString());
					super.visitVarInsn(Opcodes.ASTORE, 0);
				}
			}

			@Override
			public void visitLabel(Label label) {
				unfinishedObjects.noteLabel(label);
				super.visitLabel(label);
			}

			@Override
			public void visitFrame(int type, int numLocal, Object[] local, int numStack, Object[] stack) {
				unfinishedObjects.noteFrame(Arrays.copyOf(local, numLocal), Arrays.copyOf(stack, numStack));
				super.visitFrame(type, numLocal, local, numStack, stack);
			}

			@Override
			public void visitTypeInsn(int opcode, String type) {
				if (opcode == Opcodes.NEW) {
					unfinishedObjects.noteNew(type);
				}
				super.visitTypeInsn(opcode, type);
			}

			@Override
			public void visitMaxs(int maxStack, int maxLocals) {
				localVariables.put(methodKey, maxLocals);
				super.visitMaxs(maxStack, maxLocals);
			}

			@Override
			public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean ofInterface) {
				boolean ofSameName = !"<init>".equals(name) && methodName.equals(name);
				boolean throughSuper = opcode == Opcodes.INVOKESPECIAL && isThroughSuper(owner, name);
				if (throughSuper && !((name + descriptor).equals(methodKey) && handsOn)
						&& mayBeChecked(owner, name, descriptor)) {
					changed = true;
					String enclosing = methodName + JavaAspectJUnobservableAccessCheck
							.parameterTypesOf(methodKey.substring(methodName.length()));
					if (ofSameName) {
						checkedOverrides.add(enclosing);
					}
					Target target = new Target(owner, name, descriptor,
							ofSameName ? Target.OVERRIDDEN + enclosing : Target.THROUGH_SUPER);
					if (mayHandOver(owner, name, descriptor)) {
						List<Type> parameters = new ArrayList<>(List.of(Type.getObjectType(self)));
						parameters.addAll(Arrays.asList(Type.getArgumentTypes(descriptor)));
						Handle hidden = addHiddenMethod(
								new Handle(Opcodes.H_INVOKESPECIAL, owner, name, descriptor, ofInterface), target,
								parameters, methodName);
						super.visitMethodInsn(Opcodes.INVOKESTATIC, self, hidden.getName(), hidden.getDesc(),
								isInterface);
						return;
					}
					visitCheckBefore(target);
				}
				super.visitMethodInsn(opcode, owner, name, descriptor, ofInterface);
				if (throughSuper && mayReturnGuard(name, descriptor)) {
					changed = true;
					visitOwnReader(mv, new Target(owner, name, descriptor, Target.THROUGH_SUPER));
				}
			}

			/**
			 * Whether an invokespecial is a call through {@code super}, or a
			 * {@code super(...)} on the object being built.
			 *
			 * @param owner the internal name of the class it names
			 * @param name  the method name
			 * @return {@code true} if it is
			 */
			private boolean isThroughSuper(@Nonnull String owner, @Nonnull String name) {
				if (!"<init>".equals(name)) {
					return !owner.equals(self);
				}
				return !unfinishedObjects.finish(owner) && "<init>".equals(methodName) && owner.equals(superName);
			}

			/**
			 * Writes the check before a call whose arguments lie ready. They are kept in
			 * free local variables meanwhile, so each is evaluated once.
			 *
			 * @param target the called method
			 */
			private void visitCheckBefore(@Nonnull Target target) {
				String descriptor = target.descriptor();
				Type[] arguments = Type.getArgumentTypes(descriptor);
				int[] slots = new int[arguments.length];
				int free = survey.localVariables.getOrDefault(methodKey, 0);
				for (int i = arguments.length - 1; i >= 0; i--) {
					slots[i] = free;
					free += arguments[i].getSize();
					super.visitVarInsn(arguments[i].getOpcode(Opcodes.ISTORE), slots[i]);
				}
				if (JavaAspectJUnobservableAccessCheck.readsXmlSource(target.name(), descriptor)) {
					super.visitVarInsn(Opcodes.ALOAD, 0);
					super.visitVarInsn(Opcodes.ALOAD, slots[0]);
					visitStep(mv, "copySource", "(L" + self + ";" + XML_SOURCE + ")" + XML_SOURCE, target);
					super.visitVarInsn(Opcodes.ASTORE, slots[0]);
				}
				boolean called = !"<init>".equals(target.name());
				for (int i = 0; i < arguments.length; i++) {
					String type = arguments[i].getDescriptor();
					if (THREAD_FACTORIES.contains(type)) {
						if (called) {
							super.visitVarInsn(Opcodes.ALOAD, 0);
						}
						super.visitVarInsn(Opcodes.ALOAD, slots[i]);
						visitStep(mv, "handFactory", "(" + (called ? "L" + self + ";" : "") + type + ")" + type,
								target);
						super.visitVarInsn(Opcodes.ASTORE, slots[i]);
					}
				}
				String checked = descriptor.substring(0, descriptor.indexOf(')') + 1) + "V";
				if (!"<init>".equals(target.name())) {
					super.visitVarInsn(Opcodes.ALOAD, 0);
					checked = "(L" + self + ";" + checked.substring(1);
				}
				loadFrom(arguments, slots);
				visitStep(mv, "check", checked, target);
				loadFrom(arguments, slots);
			}

			/**
			 * Loads arguments from local variables.
			 *
			 * @param arguments their types
			 * @param slots     their variables
			 */
			private void loadFrom(@Nonnull Type[] arguments, @Nonnull int[] slots) {
				for (int i = 0; i < arguments.length; i++) {
					super.visitVarInsn(arguments[i].getOpcode(Opcodes.ILOAD), slots[i]);
				}
			}

			/**
			 * Whether a reference is to a private method of the class itself, as the
			 * AspectJ compiler writes it. That method is woven, so it needs no check.
			 *
			 * @param reference the reference
			 * @return {@code true} if it is
			 */
			private boolean isOwnPrivateMethod(@Nonnull Handle reference) {
				return reference.getTag() == Opcodes.H_INVOKESPECIAL && reference.getOwner().equals(self);
			}

			@Override
			public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... arguments) {
				if (!bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory")
						|| !(arguments[1] instanceof Handle reference) || isOwnPrivateMethod(reference)
						|| !mayBeChecked(reference.getOwner(), reference.getName(), reference.getDesc())
								&& !mayReturnGuard(reference.getName(), reference.getDesc())) {
					super.visitInvokeDynamicInsn(name, descriptor, bootstrap, arguments);
					return;
				}
				changed = true;
				Object[] led = arguments.clone();
				Handle hidden = leadThroughHiddenMethod(reference, Type.getArgumentTypes(descriptor), methodName);
				led[1] = hidden;
				if ("altMetafactory".equals(bootstrap.getName())) {
					serialisable.add(String.join(" ", hidden.getName(), String.valueOf(reference.getTag()),
							reference.getOwner(), reference.getName(), reference.getDesc()));
				}
				super.visitInvokeDynamicInsn(name, descriptor, bootstrap, led);
			}
		}
	}

	/**
	 * The method a check is for.
	 *
	 * @param owner      the internal name of the class the call names
	 * @param name       the method name, {@code <init>} for a constructor
	 * @param descriptor the method descriptor
	 * @param form       how it is reached, starting with one of the constants
	 */
	private record Target(@Nonnull String owner, @Nonnull String name, @Nonnull String descriptor,
			@Nonnull String form) {

		/** Called on an object, which is the first argument of the check. */
		static final String ON_OBJECT = "object";

		/** A static method or a constructor. */
		static final String WITHOUT_OBJECT = "static";

		/** Called through {@code super}, or a {@code super(...)}. */
		static final String THROUGH_SUPER = "super";

		/**
		 * Called through {@code super} in an override or another method of its name,
		 * whose name and parameter types follow.
		 */
		static final String OVERRIDDEN = "overridden ";
	}
}

package de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.AsmVisitorWrapper;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.implementation.Implementation;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;
import net.bytebuddy.pool.TypePool;
import net.bytebuddy.utility.JavaModule;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAcceptNetworkMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationChooseProxyMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationConnectNetworkConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationConnectNetworkMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationCreatePathConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationCreatePathMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationCreateThreadConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationCreateThreadMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationDeletePathConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationDeletePathMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationExecuteCommandConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationExecuteCommandMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationExecutePathConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationExecutePathMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationFinishWorkerMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationInspectPathMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationLibraryLoadWeaveRecord;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationLoadImageMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationLoadLibraryMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationOpenWithOptionSetMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationOverwritePathConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationOverwritePathMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationReadPathConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationReadPathMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationReceiveNetworkConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationReceiveNetworkMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationSendNetworkConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationSendNetworkMethodAdvice;

/**
 * This class provides the definitions for the bindings of the Java
 * instrumentation. It is responsible for creating the bindings for different
 * pointcuts, which represent file system operations such as reading,
 * overwriting, executing, or deleting files. These bindings enable
 * security-related advice to be applied to monitor and control file operations
 * at runtime. The advice ensures that file system interactions adhere to the
 * established security policies, preventing unauthorised or malicious file
 * operations.
 */
public final class JavaInstrumentationBindingDefinitions {

	/**
	 * Each advice class resolved once, with the settings Byte Buddy's
	 * {@code AgentBuilder.Transformer.ForAdvice} uses, instead of re-reading and
	 * re-parsing the advice class file for every transformed class.
	 */
	private static final Map<Class<?>, Advice> RESOLVED_ADVICE = new ConcurrentHashMap<>();

	// <editor-fold desc="Constructor">
	/**
	 * This class is a utility class and should not be instantiated.
	 */
	private JavaInstrumentationBindingDefinitions() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
				.localize("security.general.utility.initialization", "JavaInstrumentationBindingDefinitions"));
	}
	// </editor-fold>

	// <editor-fold desc="Create Path">
	/**
	 * Creates method bindings for pointcuts that can create files or directories.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  description of the type being transformed
	 * @param classLoader      loader that defined the type
	 * @param javaModule       originating module (ignored)
	 * @param protectionDomain originating protection domain (ignored)
	 * @return builder enriched with the binding
	 */
	public static DynamicType.Builder<?> createCreatePathMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_FILES,
					JavaInstrumentationCreatePathMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.create.method.binding.error"), e);
		}
	}

	/**
	 * Creates constructor bindings for pointcuts that can create files or
	 * directories.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  description of the type being transformed
	 * @param classLoader      loader that defined the type
	 * @param javaModule       originating module (ignored)
	 * @param protectionDomain originating protection domain (ignored)
	 * @return builder enriched with the binding
	 */
	public static DynamicType.Builder<?> createCreatePathConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_FILES,
					JavaInstrumentationCreatePathConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.create.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Tools">
	/**
	 * This method creates a binding for the given type description, pointcuts, and
	 * advice. The binding connects the bytecode modification process to the
	 * specific methods defined by the pointcuts and applies the provided advice.
	 * This ensures that security policies are enforced on methods interacting with
	 * the file system, preventing unauthorised actions such as file manipulation or
	 * access.
	 *
	 * @param builder         The builder used to create the binding.
	 * @param typeDescription The description of the class whose methods are being
	 *                        instrumented.
	 * @param pointcuts       The pointcuts that specify which methods should be
	 *                        instrumented.
	 * @param advice          The advice to be applied to the methods matched by the
	 *                        pointcuts.
	 * @return The builder with the binding applied.
	 * @throws SecurityException If the binding could not be created, preventing the
	 *                           enforcement of security policies.
	 */
	private static DynamicType.Builder<?> createMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, Map<String, List<String>> pointcuts, Class<?> advice) {
		try {
			ElementMatcher<? super MethodDescription> matcher = JavaInstrumentationPointcutDefinitions
					.getMethodsMatcher(typeDescription, pointcuts);
			return builder.visit(resolvedAdvice(advice).on(matcher));
		} catch (Exception e) {
			throw new SecurityException(
					JavaInstrumentationAdviceAbstractToolbox.localize("security.instrumentation.binding.error"), e);
		}
	}

	/**
	 * Creates a binding that applies the given advice to the constructors of the
	 * type that the pointcuts name.
	 *
	 * @param builder         The builder used to create the binding.
	 * @param typeDescription The description of the class whose constructors are
	 *                        being instrumented.
	 * @param pointcuts       The pointcuts that specify which constructors should
	 *                        be instrumented.
	 * @param advice          The advice to be applied to the matched constructors.
	 * @return The builder with the binding applied.
	 * @throws SecurityException If the binding could not be created.
	 */
	private static DynamicType.Builder<?> createConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, Map<String, List<String>> pointcuts, Class<?> advice) {
		try {
			ElementMatcher<? super MethodDescription> matcher = JavaInstrumentationPointcutDefinitions
					.getConstructorsMatcher(typeDescription, pointcuts);
			return builder.visit(resolvedAdvice(advice).on(matcher));
		} catch (Exception e) {
			throw new SecurityException(
					JavaInstrumentationAdviceAbstractToolbox.localize("security.instrumentation.binding.error"), e);
		}
	}

	/**
	 * Returns the advice for the given advice class, resolving it on first use from
	 * the advice's own class loader with Byte Buddy's default advice settings.
	 *
	 * @param advice The advice class.
	 * @return The resolved advice, shared by all transformed classes.
	 */
	private static Advice resolvedAdvice(Class<?> advice) {
		return RESOLVED_ADVICE.computeIfAbsent(advice, adviceClass -> {
			ClassFileLocator classFileLocator = ClassFileLocator.ForClassLoader.of(adviceClass.getClassLoader());
			return Advice.withCustomMapping()
					.to(AgentBuilder.PoolStrategy.Default.FAST.typePool(classFileLocator, adviceClass.getClassLoader())
							.describe(adviceClass.getName()).resolve(), classFileLocator)
					.withAssigner(Assigner.DEFAULT).withExceptionHandler(Advice.ExceptionHandler.Default.SUPPRESSING);
		});
	}

	// </editor-fold>

	// <editor-fold desc="Read Path">
	/**
	 * This method creates a binding for the read path pointcut. It applies the
	 * instrumentation advice for file read operations defined in the corresponding
	 * pointcuts, ensuring that security-related advice is applied when methods that
	 * read files are invoked. This helps to enforce security policies related to
	 * file read operations, preventing unauthorised access to files.
	 *
	 * @param builder          The builder used to create the binding.
	 * @param typeDescription  The description of the class whose methods are being
	 *                         instrumented.
	 * @param classLoader      The class loader responsible for loading the class.
	 * @param javaModule       The Java module being ignored (for compatibility
	 *                         reasons).
	 * @param protectionDomain The protection domain being ignored (for
	 *                         compatibility reasons).
	 * @return The builder with the binding applied for file read operations.
	 * @throws SecurityException If the binding could not be created for the read
	 *                           path, preventing the security advice from being
	 *                           applied.
	 */
	public static DynamicType.Builder<?> createReadPathMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			ElementMatcher<? super MethodDescription> matcher = ElementMatchers
					.not(JavaInstrumentationPointcutDefinitions.getOpenWithOptionSetMatcher())
					.and(JavaInstrumentationPointcutDefinitions.getMethodsMatcher(typeDescription,
							JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_READ_FILES));
			return builder.visit(resolvedAdvice(JavaInstrumentationReadPathMethodAdvice.class).on(matcher));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.read.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createReadPathConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_READ_FILES,
					JavaInstrumentationReadPathConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.read.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Inspect Path">
	/**
	 * Creates the binding that checks the methods asking about a file without
	 * opening it, such as whether it exists.
	 *
	 * @param builder          the builder the binding is added to
	 * @param typeDescription  the class whose methods are rewritten
	 * @param classLoader      its class loader
	 * @param javaModule       its module, unused
	 * @param protectionDomain its protection domain, unused
	 * @return the builder with the binding
	 */
	public static DynamicType.Builder<?> createInspectPathMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_INSPECT_FILES,
					JavaInstrumentationInspectPathMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.inspect.method.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Overwrite Path">
	/**
	 * This method creates a binding for the overwrite path pointcut. It applies the
	 * instrumentation advice for file overwrite operations defined in the
	 * corresponding pointcuts, ensuring that security-related advice is applied
	 * when methods that overwrite files are invoked. This ensures that unauthorised
	 * or potentially harmful file overwriting actions are detected and prevented.
	 *
	 * @param builder          The builder used to create the binding.
	 * @param typeDescription  The description of the class whose methods are being
	 *                         instrumented.
	 * @param classLoader      The class loader responsible for loading the class.
	 * @param javaModule       The Java module being ignored (for compatibility
	 *                         reasons).
	 * @param protectionDomain The protection domain being ignored (for
	 *                         compatibility reasons).
	 * @return The builder with the binding applied for file overwrite operations.
	 * @throws SecurityException If the binding could not be created for the
	 *                           overwrite path, preventing the application of
	 *                           security advice for file overwriting operations.
	 */
	public static DynamicType.Builder<?> createOverwritePathMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_OVERWRITE_FILES,
					JavaInstrumentationOverwritePathMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.overwrite.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createOverwritePathConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_OVERWRITE_FILES,
					JavaInstrumentationOverwritePathConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.overwrite.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Execute Path">
	/**
	 * This method creates a binding for the execute path pointcut. It applies the
	 * instrumentation advice for file execution operations defined in the
	 * corresponding pointcuts, ensuring that security-related advice is applied
	 * when methods that execute files are invoked. This helps to prevent
	 * unauthorised file executions that could compromise the system's integrity.
	 *
	 * @param builder          The builder used to create the binding.
	 * @param typeDescription  The description of the class whose methods are being
	 *                         instrumented.
	 * @param classLoader      The class loader responsible for loading the class.
	 * @param javaModule       The Java module being ignored (for compatibility
	 *                         reasons).
	 * @param protectionDomain The protection domain being ignored (for
	 *                         compatibility reasons).
	 * @return The builder with the binding applied for file execution operations.
	 * @throws SecurityException If the binding could not be created for the execute
	 *                           path, preventing the enforcement of security
	 *                           policies for file execution.
	 */
	public static DynamicType.Builder<?> createExecutePathMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_FILES,
					JavaInstrumentationExecutePathMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.execute.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createExecutePathConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_FILES,
					JavaInstrumentationExecutePathConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.execute.constructor.binding.error"), e);
		}
	}

	/**
	 * Puts the library-load check into {@code Runtime.loadLibrary0(Class, String)}
	 * alone and marks the weave record as it does.
	 *
	 * @param builder          the type builder
	 * @param typeDescription  the type being transformed
	 * @param classLoader      its loader, {@code null} for the JVM's own
	 * @param javaModule       ignored
	 * @param protectionDomain ignored
	 * @return the builder with the binding
	 */
	public static DynamicType.Builder<?> createLoadLibrary0MethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return builder.visit(new AsmVisitorWrapper.ForDeclaredMethods().invokable(
					JavaInstrumentationPointcutDefinitions.getLoadLibrary0Matcher(), new LoadLibrary0WeaveMarker(
							resolvedAdvice(JavaInstrumentationLoadLibraryMethodAdvice.class), classLoader == null)));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.execute.method.binding.error"), e);
		}
	}

	/**
	 * Marks the weave record held by the JVM's own loader. The agent and this class
	 * see a second copy of the record class under the application loader, so the
	 * JVM's copy is reached by reflection. A failure leaves the record unmarked, so
	 * the public checks keep checking.
	 *
	 * @param declaringType the class the check is woven into
	 * @param methodName    the method the check is woven into
	 * @param descriptor    the JVM descriptor of that method
	 * @param loaderIsBoot  whether the JVM's own loader defined that class
	 */
	private static void markBootWeaveRecord(String declaringType, String methodName, String descriptor,
			boolean loaderIsBoot) {
		try {
			Class<?> recordClass = Class.forName(JavaInstrumentationLibraryLoadWeaveRecord.class.getName(), true, null);
			Field installation = recordClass.getDeclaredField("INSTALLATION");
			installation.setAccessible(true);
			Method mark = recordClass.getDeclaredMethod("mark", String.class, String.class, String.class,
					boolean.class);
			mark.setAccessible(true);
			mark.invoke(installation.get(null), declaringType, methodName, descriptor, loaderIsBoot);
		} catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
			return;
		}
	}

	/**
	 * Applies the library-load check to a method and, just before, marks the weave
	 * record with that method's class, name and JVM descriptor.
	 */
	private static final class LoadLibrary0WeaveMarker
			implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {

		/** The resolved library-load check. */
		private final Advice advice;

		/** Whether the JVM's own loader defined the class being rewritten. */
		private final boolean loaderIsBoot;

		/**
		 * Creates the marker.
		 *
		 * @param advice       the resolved library-load check
		 * @param loaderIsBoot whether the JVM's own loader defined the class
		 */
		private LoadLibrary0WeaveMarker(Advice advice, boolean loaderIsBoot) {
			this.advice = advice;
			this.loaderIsBoot = loaderIsBoot;
		}

		/**
		 * Marks the record, then lets the check rewrite the method.
		 *
		 * @param instrumentedType      the class being rewritten
		 * @param instrumentedMethod    the method being rewritten
		 * @param methodVisitor         the visitor that writes the method
		 * @param implementationContext the context of the rewrite
		 * @param typePool              the types the check resolves against
		 * @param writerFlags           the class writer's flags
		 * @param readerFlags           the class reader's flags
		 * @return the visitor the method's instructions are sent to
		 */
		@Override
		public MethodVisitor wrap(TypeDescription instrumentedType, MethodDescription instrumentedMethod,
				MethodVisitor methodVisitor, Implementation.Context implementationContext, TypePool typePool,
				int writerFlags, int readerFlags) {
			markBootWeaveRecord(instrumentedType.getName(), instrumentedMethod.getInternalName(),
					instrumentedMethod.getDescriptor(), loaderIsBoot);
			return advice.wrap(instrumentedType, instrumentedMethod, methodVisitor, implementationContext, typePool,
					writerFlags, readerFlags);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Open with an option set">
	/**
	 * Puts the option-set check into the JDK methods that open a file with their
	 * options as a set. These methods take it in place of the read check.
	 *
	 * @param builder          the type builder
	 * @param typeDescription  the type being transformed
	 * @param classLoader      ignored
	 * @param javaModule       ignored
	 * @param protectionDomain ignored
	 * @return the builder with the binding
	 */
	public static DynamicType.Builder<?> createOpenWithOptionSetMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return builder.visit(resolvedAdvice(JavaInstrumentationOpenWithOptionSetMethodAdvice.class)
					.on(JavaInstrumentationPointcutDefinitions.getOpenWithOptionSetMatcher()));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.read.method.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Delete Path">
	/**
	 * This method creates a binding for the delete path pointcut. It applies the
	 * instrumentation advice for file deletion operations defined in the
	 * corresponding pointcuts, ensuring that security-related advice is applied
	 * when methods that delete files are invoked. This safeguards against
	 * unauthorised or harmful file deletion operations.
	 *
	 * @param builder          The builder used to create the binding.
	 * @param typeDescription  The description of the class whose methods are being
	 *                         instrumented.
	 * @param classLoader      The class loader responsible for loading the class.
	 * @param javaModule       The Java module being ignored (for compatibility
	 *                         reasons).
	 * @param protectionDomain The protection domain being ignored (for
	 *                         compatibility reasons).
	 * @return The builder with the binding applied for file deletion operations.
	 * @throws SecurityException If the binding could not be created for the delete
	 *                           path, preventing the enforcement of security
	 *                           policies for file deletion operations.
	 */
	public static DynamicType.Builder<?> createDeletePathMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_DELETE_FILES,
					JavaInstrumentationDeletePathMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.delete.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createDeletePathConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_DELETE_FILES,
					JavaInstrumentationDeletePathConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.delete.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Create Thread">
	/**
	 * This method creates a binding for the create thread pointcut. It applies the
	 * instrumentation advice for thread creation operations defined in the
	 * corresponding pointcuts, ensuring that security-related advice is applied
	 * when methods that create threads are invoked. This safeguards against
	 * unauthorised or harmful thread creation operations.
	 *
	 * @param builder          The builder used to create the binding.
	 * @param typeDescription  The description of the class whose methods are being
	 *                         instrumented.
	 * @param classLoader      The class loader responsible for loading the class.
	 * @param javaModule       The Java module being ignored (for compatibility
	 *                         reasons).
	 * @param protectionDomain The protection domain being ignored (for
	 *                         compatibility reasons).
	 * @return The builder with the binding applied for thread creation operations.
	 * @throws SecurityException If the binding could not be created for the create
	 *                           thread, preventing the enforcement of security
	 *                           policies for thread creation operations.
	 */
	public static DynamicType.Builder<?> createCreateThreadMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_THREADS,
					JavaInstrumentationCreateThreadMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.create.thread.method.binding.error"), e);
		}
	}

	/**
	 * Lets a fork-join pool go on without a worker that Ares withheld.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  the type being transformed (not used)
	 * @param classLoader      the loader that defined the type (not used)
	 * @param javaModule       the module of the type (not used)
	 * @param protectionDomain the protection domain of the type (not used)
	 * @return the builder with the binding
	 * @throws SecurityException if the binding cannot be created
	 */
	public static DynamicType.Builder<?> createStartWorkerMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return builder.visit(resolvedAdvice(JavaInstrumentationFinishWorkerMethodAdvice.class)
					.on(JavaInstrumentationPointcutDefinitions.getStartWorkerMatcher()));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.create.thread.method.binding.error"), e);
		}
	}

	/**
	 * Lets Ares load the JDK's own icons without a thread.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  the type being transformed (not used)
	 * @param classLoader      the loader that defined the type (not used)
	 * @param javaModule       the module of the type (not used)
	 * @param protectionDomain the protection domain of the type (not used)
	 * @return the builder with the binding
	 * @throws SecurityException if the binding cannot be created
	 */
	public static DynamicType.Builder<?> createLoadImageMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return builder.visit(resolvedAdvice(JavaInstrumentationLoadImageMethodAdvice.class)
					.on(JavaInstrumentationPointcutDefinitions.getLoadImageMatcher()));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.create.thread.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createCreateThreadConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_THREADS,
					JavaInstrumentationCreateThreadConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.create.thread.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Execute Command">
	/**
	 * This method creates a binding for the execute command pointcut. It applies
	 * the instrumentation advice for command execution operations defined in the
	 * corresponding pointcuts, ensuring that security-related advice is applied
	 * when methods that execute commands are invoked. This safeguards against
	 * unauthorised or harmful command execution operations.
	 *
	 * @param builder          The builder used to create the binding.
	 * @param typeDescription  The description of the class whose methods are being
	 *                         instrumented.
	 * @param classLoader      The class loader responsible for loading the class.
	 * @param javaModule       The Java module being ignored (for compatibility
	 *                         reasons).
	 * @param protectionDomain The protection domain being ignored (for
	 *                         compatibility reasons).
	 * @return The builder with the binding applied for command execution
	 *         operations.
	 * @throws SecurityException If the binding could not be created for the execute
	 *                           command, preventing the enforcement of security
	 *                           policies for command execution operations.
	 */
	public static DynamicType.Builder<?> createExecuteCommandMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_COMMANDS,
					JavaInstrumentationExecuteCommandMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.execute.command.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createExecuteCommandConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_COMMANDS,
					JavaInstrumentationExecuteCommandConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.execute.command.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Network accept">
	/**
	 * Lets Ares remember the connections the JDK's methods accept.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  the type being transformed
	 * @param classLoader      the loader that defined the type
	 * @param javaModule       the module of the type (not used)
	 * @param protectionDomain the protection domain of the type (not used)
	 * @return the builder with the binding
	 * @throws SecurityException if the binding cannot be created
	 */
	public static DynamicType.Builder<?> createAcceptNetworkMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_ACCEPT_CONNECTIONS,
					JavaInstrumentationAcceptNetworkMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.accept.network.binding.error"), e);
		}
	}

	/**
	 * Lets Ares remember the connections the JDK's constructors accept.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  the type being transformed
	 * @param classLoader      the loader that defined the type
	 * @param javaModule       the module of the type (not used)
	 * @param protectionDomain the protection domain of the type (not used)
	 * @return the builder with the binding
	 * @throws SecurityException if the binding cannot be created
	 */
	public static DynamicType.Builder<?> createAcceptNetworkConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_ACCEPT_CONNECTIONS,
					JavaInstrumentationAcceptNetworkMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.accept.network.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Network proxies">
	/**
	 * Lets Ares check the proxies a selector names.
	 *
	 * @param builder          the current dynamic type builder
	 * @param typeDescription  the type being transformed
	 * @param classLoader      the loader that defined the type
	 * @param javaModule       the module of the type (not used)
	 * @param protectionDomain the protection domain of the type (not used)
	 * @return the builder with the binding
	 * @throws SecurityException if the binding cannot be created
	 */
	public static DynamicType.Builder<?> createChooseProxyMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return builder.visit(resolvedAdvice(JavaInstrumentationChooseProxyMethodAdvice.class)
					.on(JavaInstrumentationPointcutDefinitions.getChooseProxyMatcher()));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.choose.proxy.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Network connect">
	public static DynamicType.Builder<?> createConnectNetworkMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CONNECT_TO_NETWORK,
					JavaInstrumentationConnectNetworkMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.connect.network.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createConnectNetworkConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CONNECT_TO_NETWORK,
					JavaInstrumentationConnectNetworkConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.connect.network.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Network send">
	public static DynamicType.Builder<?> createSendNetworkMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_SEND_TO_NETWORK,
					JavaInstrumentationSendNetworkMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.send.network.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createSendNetworkConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_SEND_TO_NETWORK,
					JavaInstrumentationSendNetworkConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.send.network.constructor.binding.error"), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Network receive">
	public static DynamicType.Builder<?> createReceiveNetworkMethodBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createMethodBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_RECEIVE_FROM_NETWORK,
					JavaInstrumentationReceiveNetworkMethodAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.receive.network.method.binding.error"), e);
		}
	}

	public static DynamicType.Builder<?> createReceiveNetworkConstructorBinding(DynamicType.Builder<?> builder,
			TypeDescription typeDescription, ClassLoader classLoader, JavaModule javaModule,
			ProtectionDomain protectionDomain) {
		try {
			return createConstructorBinding(builder, typeDescription,
					JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_RECEIVE_FROM_NETWORK,
					JavaInstrumentationReceiveNetworkConstructorAdvice.class);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.receive.network.constructor.binding.error"), e);
		}
	}
	// </editor-fold>
}

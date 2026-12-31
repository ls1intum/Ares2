package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ThreadFactory;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Before;
import org.aspectj.runtime.reflect.Factory;
import org.xml.sax.EntityResolver;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJCheckedCalls;

/**
 * Asks the Ares aspects about a call AspectJ could not weave, with the values
 * the called method is about to get. {@link JavaAspectJCallRewriter} links these
 * steps into the student's class. The class stands in an .aj file because it
 * calls the aspects, which only the AspectJ compiler can read.
 */
public final class JavaAspectJCallCheck {

	/** The name of a pointcut in the text of an advice. */
	@Nonnull
	private static final Pattern POINTCUT_NAME = Pattern.compile("(\\w+)\\(\\)");

	/** The number in the name of the method holding an advice, its source order. */
	@Nonnull
	private static final Pattern ADVICE_NUMBER = Pattern.compile("\\$(\\d+)\\$[0-9a-f]+$");

	/** The opening this thread runs with an added {@code CREATE_NEW}. */
	@Nonnull
	private static final ThreadLocal<JoinPoint> CREATING = new ThreadLocal<>();

	/** Whether each running hand-over of this thread opened a scope, newest first. */
	@Nonnull
	private static final ThreadLocal<Deque<Boolean>> HAND_OVERS = ThreadLocal.withInitial(ArrayDeque::new);

	/** What each running opening of this thread holds in place, newest first. */
	@Nonnull
	private static final ThreadLocal<Deque<Object[]>> HELD = ThreadLocal.withInitial(ArrayDeque::new);

	/** Stands for an opening that holds nothing. */
	@Nonnull
	private static final Object[] NOTHING_HELD = {};

	/** The running calls after which an XML parser gets its checking resolver back. */
	@Nonnull
	private static final ThreadLocal<Deque<JoinPoint>> CHANGES = ThreadLocal.withInitial(ArrayDeque::new);

	/** The class the call names. */
	@Nonnull
	private final Class<?> owner;

	/** The name of the called method, {@code <init>} for a constructor. */
	@Nonnull
	private final String member;

	/** The types of the called method. */
	@Nonnull
	private final MethodType descriptor;

	/** Whether the first value is the object the method is called on. */
	private final boolean onObject;

	/** Whether the call goes through {@code super}. */
	private final boolean throughSuper;

	/** Whether the call hands a pool a batch of tasks. */
	private final boolean handsOverBatch;

	/** Whether the call hands a batch of tasks to a pool it does not name. */
	private final boolean forksBatch;

	/** Whether the call can make a pool start threads without a task. */
	private final boolean startsWorkers;

	/** Whether the call hands a pool one task. */
	private final boolean handsOverTask;

	/**
	 * Whether the JDK may run code of the caller before it opens the file, and the
	 * call goes through a reference.
	 */
	private final boolean mayRunOtherCode;

	/**
	 * Whether the call goes through a reference and may take the checking resolver
	 * away from an XML parser.
	 */
	private final boolean changesXmlParser;

	/**
	 * Whether the call may replace the proxy selector with which Ares watches
	 * proxies, or concerns the one of a new HTTP client.
	 */
	private final boolean changesProxies;

	/** The advice that may apply. */
	@Nonnull
	private final List<Advice> advice;

	/** The description of the call for the aspects. */
	@Nonnull
	private final JoinPoint.StaticPart call;

	/**
	 * One advice of an Ares aspect that runs before a call.
	 *
	 * @param area        the area its aspect protects
	 * @param aspectClass the class of the aspect
	 * @param method      the method holding it
	 * @param calls       the calls it applies to
	 */
	private record Advice(@Nonnull JavaAOPTestCaseSupported area, @Nonnull Class<?> aspectClass, @Nonnull Method method,
			@Nonnull JavaAspectJCheckedCalls calls) {
	}

	/** Holds every advice, read when the first check is linked. */
	private static final class AllAdvice {

		/** Every advice, by area and in source order. */
		@Nonnull
		private static final List<Advice> LIST = Arrays.stream(JavaAOPTestCaseSupported.values())
				.flatMap(area -> adviceOf(area).stream()).toList();

		/** The pool calls that hand over a batch of tasks. */
		@Nonnull
		private static final JavaAspectJCheckedCalls BATCHES = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.THREAD_CREATION, Set.of("taskBatchCalls"));

		/** The calls that hand over a batch without naming the pool. */
		@Nonnull
		private static final JavaAspectJCheckedCalls FORKED_BATCHES = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.THREAD_CREATION, Set.of("forkingBatchCalls"));

		/** The pool calls that can start threads without a task. */
		@Nonnull
		private static final JavaAspectJCheckedCalls WORKER_STARTS = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.THREAD_CREATION, Set.of("workerStartingCalls"));

		/** The calls that give the JDK a thread factory. */
		@Nonnull
		private static final JavaAspectJCheckedCalls FACTORIES = JavaAspectJCheckedCalls.ofPointcuts(
				JavaAOPTestCaseSupported.THREAD_CREATION,
				Set.of("firstValueIsFactory", "secondValueIsFactory", "sixthValueIsFactory", "factoryChanges"));

		/** The pool calls that hand over one task. */
		@Nonnull
		private static final JavaAspectJCheckedCalls SINGLE_TASKS = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.THREAD_CREATION, Set.of("taskHandingCalls"));

		/** The openings during which the JDK may run code of the caller. */
		@Nonnull
		private static final JavaAspectJCheckedCalls HOLDING = JavaAspectJCheckedCalls.ofPointcuts(
				JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION, Set.of("openingsThatMayRunOtherCode"));

		/** The calls that may take the checking resolver away from an XML parser. */
		@Nonnull
		private static final JavaAspectJCheckedCalls XML_CHANGES = JavaAspectJCheckedCalls.ofPointcuts(
				JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION,
				Set.of("xmlResolverChoices", "xmlReaderChoices", "xmlParserSettings", "xmlParserResets"));

		/** The calls that choose the proxies for later connections. */
		@Nonnull
		private static final JavaAspectJCheckedCalls PROXY_CHOICES = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.NETWORK_CONNECTION, Set.of("networkProxyChoices"));
	}

	/**
	 * Creates the check of one call.
	 *
	 * @param caller     the class making the call
	 * @param owner      the class the call names
	 * @param member     the name of the called method
	 * @param descriptor the types of the called method
	 * @param form       how it is reached
	 * @param advice     the advice that may apply
	 */
	private JavaAspectJCallCheck(@Nonnull Class<?> caller, @Nonnull Class<?> owner,
			@Nonnull String member, @Nonnull MethodType descriptor, @Nonnull String form, @Nonnull List<Advice> advice) {
		this.owner = owner;
		this.member = member;
		this.descriptor = descriptor;
		boolean overridden = form.startsWith("overridden ");
		this.throughSuper = "super".equals(form) || overridden;
		boolean constructor = "<init>".equals(member);
		this.onObject = "object".equals(form) || throughSuper && !constructor;
		this.advice = advice;
		List<String> parameters = Arrays.stream(descriptor.parameterArray()).map(Class::getName).toList();
		this.handsOverBatch = onObject && !parameters.isEmpty()
				&& AllAdvice.BATCHES.matches(owner, member, parameters, receiver -> true);
		this.forksBatch = !onObject && AllAdvice.FORKED_BATCHES.matches(owner, member, parameters, receiver -> true);
		this.startsWorkers = onObject && AllAdvice.WORKER_STARTS.matches(owner, member, parameters, receiver -> true);
		this.handsOverTask = onObject && !parameters.isEmpty()
				&& AllAdvice.SINGLE_TASKS.matches(owner, member, parameters, receiver -> true);
		this.mayRunOtherCode = !throughSuper && AllAdvice.HOLDING.matches(owner, member, parameters, receiver -> true);
		this.changesXmlParser = !throughSuper
				&& AllAdvice.XML_CHANGES.matches(owner, member, parameters, receiver -> true);
		this.changesProxies = AllAdvice.PROXY_CHOICES.matches(owner, member, parameters, receiver -> true);
		Factory factory = new Factory(caller.getSimpleName() + ".java", caller);
		String[] names = new String[descriptor.parameterCount()];
		Arrays.fill(names, "");
		int modifiers = Modifier.PUBLIC | (constructor || onObject ? 0 : Modifier.STATIC);
		this.call = factory.makeSJP(
				overridden
						? JavaAspectJRewrittenClasses.OVERRIDDEN_CALL + form.substring("overridden ".length())
						: throughSuper ? JavaAspectJRewrittenClasses.SUPER_CALL
						: constructor ? JoinPoint.CONSTRUCTOR_CALL : JoinPoint.METHOD_CALL,
				constructor
						? factory.makeConstructorSig(modifiers, owner, descriptor.parameterArray(), names, new Class<?>[0])
						: factory.makeMethodSig(modifiers, member, owner, descriptor.parameterArray(), names,
								new Class<?>[0], descriptor.returnType()),
				0);
	}

	/**
	 * Links one step into a prepared class. A step is a method of this class, such
	 * as {@link #check}, that runs before or after a call.
	 *
	 * @param caller     the calling class
	 * @param step       the step
	 * @param type       its types
	 * @param owner      the class the call names
	 * @param member     the called method
	 * @param descriptor its types
	 * @param form       how it is reached
	 * @return the linked step
	 * @throws ReflectiveOperationException never
	 */
	@Nonnull
	public static CallSite link(@Nonnull MethodHandles.Lookup caller, @Nonnull String step, @Nonnull MethodType type,
			@Nonnull Class<?> owner, @Nonnull String member, @Nonnull MethodType descriptor, @Nonnull String form)
			throws ReflectiveOperationException {
		if ("ownReader".equals(step)) {
			if (type.returnType() == ThreadFactory.class
					|| type.returnType() == ForkJoinPool.ForkJoinWorkerThreadFactory.class) {
				return new ConstantCallSite(MethodHandles.lookup()
						.findStatic(JavaAspectJThreadSystemAdviceDefinitions.class, "chosenFactory",
								MethodType.methodType(Object.class, Object.class))
						.asType(type));
			}
			boolean ofClient = type.returnType() == Optional.class;
			return new ConstantCallSite(MethodHandles.lookup().findStatic(
					ofClient ? JavaAspectJNetworkSystemAdviceDefinitions.class : JavaAspectJFileSystemAdviceDefinitions.class,
					ofClient ? "withoutAres" : type.returnType() == EntityResolver.class ? "chosenResolver" : "usedObject",
					MethodType.methodType(Object.class, Object.class)).asType(type));
		}
		List<String> parameters = Arrays.stream(descriptor.parameterArray()).map(Class::getName).toList();
		boolean forksBatch = AllAdvice.FORKED_BATCHES.matches(owner, member, parameters, receiver -> true);
		List<Advice> advice = "<init>".equals(member) && JavaAspectJRewrittenClasses.checksItsConstruction(owner) ? List.of()
				: AllAdvice.LIST.stream()
						.filter(candidate -> candidate.calls().matches(owner, member, parameters, receiver -> true))
						.toList();
		boolean givesFactory = "handFactory".equals(step)
				&& AllAdvice.FACTORIES.matches(owner, member, parameters, receiver -> true)
				&& !("<init>".equals(member) && owner.getClassLoader() != null);
		if (advice.isEmpty() && !forksBatch && !givesFactory
				&& !AllAdvice.WORKER_STARTS.matches(owner, member, parameters, receiver -> true)) {
			return new ConstantCallSite(type.returnType() == void.class ? MethodHandles.empty(type)
					: unchanged(step, type, form));
		}
		JavaAspectJCallCheck check = new JavaAspectJCallCheck(caller.lookupClass(), owner, member, descriptor, form,
				advice);
		MethodHandle handle = MethodHandles.lookup()
				.findVirtual(JavaAspectJCallCheck.class, step,
						MethodType.methodType(
								step.endsWith("Options") || step.endsWith("Factory") || "handOver".equals(step) || "copySource".equals(step)
										|| "handHandler".equals(step) || "givenBatch".equals(step)
										|| "watchSelector".equals(step)
										? Object.class : void.class,
								Object[].class))
				.bindTo(check);
		return new ConstantCallSite(handle.asCollector(Object[].class, type.parameterCount()).asType(type));
	}

	/**
	 * Returns the step that leaves the options or tasks as they are. The options are
	 * the last value of their type, the tasks the first one after the object, if
	 * there is one, and what a call returned is the first value.
	 *
	 * @param step the step
	 * @param type the types of the step
	 * @param form how the called method is reached
	 * @return the step
	 */
	@Nonnull
	private static MethodHandle unchanged(@Nonnull String step, @Nonnull MethodType type, @Nonnull String form) {
		int position = switch (step) {
		case "handOver" -> "static".equals(form) ? 0 : 1;
		case "givenBatch" -> 0;
		default -> type.parameterList().lastIndexOf(type.returnType());
		};
		return MethodHandles.permuteArguments(MethodHandles.identity(type.returnType()), type, position);
	}

	/**
	 * Links the step that gives a serialised reference its original names back.
	 *
	 * @param caller  the class holding the references
	 * @param step    the step
	 * @param type    the types of the step
	 * @param entries the hidden methods and what each stands for
	 * @return the linked step
	 * @throws ReflectiveOperationException never, the step is a method of this class
	 */
	@Nonnull
	public static CallSite linkRestore(@Nonnull MethodHandles.Lookup caller, @Nonnull String step,
			@Nonnull MethodType type, @Nonnull String entries) throws ReflectiveOperationException {
		MethodHandle handle = MethodHandles.lookup().findStatic(JavaAspectJCallCheck.class, step, MethodType
				.methodType(SerializedLambda.class, Class.class, String.class, SerializedLambda.class));
		return new ConstantCallSite(MethodHandles.insertArguments(handle, 0, caller.lookupClass(), entries));
	}

	/**
	 * Gives a serialised reference to a hidden method the names of the method the
	 * student wrote, which the code of the compiler looks for.
	 *
	 * @param holder     the class holding the reference
	 * @param entries    the hidden methods and what each stands for
	 * @param serialised the serialised reference
	 * @return the reference with its original names
	 */
	@Nonnull
	private static SerializedLambda restore(@Nonnull Class<?> holder, @Nonnull String entries,
			@Nonnull SerializedLambda serialised) {
		for (String entry : entries.split("\n")) {
			String[] parts = entry.split(" ");
			if (parts[0].equals(serialised.getImplMethodName())) {
				Object[] captured = new Object[serialised.getCapturedArgCount()];
				Arrays.setAll(captured, serialised::getCapturedArg);
				return new SerializedLambda(holder, serialised.getFunctionalInterfaceClass(),
						serialised.getFunctionalInterfaceMethodName(),
						serialised.getFunctionalInterfaceMethodSignature(), Integer.parseInt(parts[1]), parts[2],
						parts[3], parts[4], serialised.getInstantiatedMethodType(), captured);
			}
		}
		return serialised;
	}

	/**
	 * Reads the advice of one area from its aspect. The AspectJ compiler keeps the
	 * pointcuts of each advice in an annotation.
	 *
	 * @param area the area
	 * @return its advice in source order
	 */
	@Nonnull
	private static List<Advice> adviceOf(@Nonnull JavaAOPTestCaseSupported area) {
		Class<?> aspectClass = switch (area) {
		case FILESYSTEM_INTERACTION -> JavaAspectJFileSystemAdviceDefinitions.class;
		case NETWORK_CONNECTION -> JavaAspectJNetworkSystemAdviceDefinitions.class;
		case COMMAND_EXECUTION -> JavaAspectJCommandSystemAdviceDefinitions.class;
		case THREAD_CREATION -> JavaAspectJThreadSystemAdviceDefinitions.class;
		};
		List<Advice> advice = new ArrayList<>();
		for (Method method : aspectClass.getDeclaredMethods()) {
			Before annotation = method.getAnnotation(Before.class);
			if (annotation != null) {
				Set<String> pointcuts = new HashSet<>();
				POINTCUT_NAME.matcher(annotation.value()).results().forEach(name -> pointcuts.add(name.group(1)));
				advice.add(new Advice(area, aspectClass, method, JavaAspectJCheckedCalls.ofPointcuts(area, pointcuts)));
			}
		}
		advice.sort(Comparator.comparingInt(candidate -> numberOf(candidate.method())));
		return advice;
	}

	/**
	 * Returns the place of an advice among those of its aspect.
	 *
	 * @param method the method holding the advice
	 * @return its number
	 */
	private static int numberOf(@Nonnull Method method) {
		Matcher number = ADVICE_NUMBER.matcher(method.getName());
		return number.find() ? Integer.parseInt(number.group(1)) : Integer.MAX_VALUE;
	}

	/**
	 * Describes the call to the aspects.
	 *
	 * @param values the object, if any, and the arguments
	 * @return the description
	 */
	@Nonnull
	private JoinPoint joinPoint(@Nonnull Object[] values) {
		return Factory.makeJP(call, null, onObject ? values[0] : null,
				onObject ? Arrays.copyOfRange(values, 1, values.length) : values);
	}

	/**
	 * Whether Ares enforces a policy with AspectJ now. In any other run the prepared
	 * class behaves as if it were unchanged.
	 *
	 * @return {@code true} if it does
	 */
	private static boolean isEnforcing() {
		return "ASPECTJ".equals(JavaAspectJAbstractAdviceDefinitions.getValueFromSettings("aopMode"));
	}

	/**
	 * Whether an advice of the file area applies.
	 *
	 * @return {@code true} if one does
	 */
	private boolean isAboutFiles() {
		return advice.stream().anyMatch(candidate -> candidate.area() == JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION);
	}

	/**
	 * Holds the file in place where a direct call would, until {@link #release}, and
	 * asks the advice.
	 *
	 * @param values the object, if any, and the arguments
	 * @throws Throwable the refusal
	 */
	private void check(@Nonnull Object[] values) throws Throwable {
		if (changesProxies) {
			JavaAspectJNetworkSystemAdviceDefinitions.watchProxies();
		}
		if (!mayRunOtherCode) {
			askAdvice(values);
			if (changesXmlParser) {
				CHANGES.get().push(joinPoint(values));
			}
			return;
		}
		Object[] held = JavaAspectJFileSystemAdviceDefinitions.holdTheTarget(joinPoint(values));
		HELD.get().push(held == null ? NOTHING_HELD : held);
		boolean permitted = false;
		try {
			askAdvice(values);
			permitted = true;
		} finally {
			if (!permitted) {
				release(values);
			}
		}
	}

	/**
	 * Ends what {@link #check} holds, when the call returned or threw or was
	 * refused. An XML parser gets its checking resolver back, and Ares watches
	 * proxies again.
	 *
	 * @param values not used
	 */
	private void release(@Nonnull Object[] values) {
		if (mayRunOtherCode) {
			JavaAspectJFileSystemAdviceDefinitions.releaseTheTarget(HELD.get().pop());
		}
		if (changesXmlParser) {
			JavaAspectJFileSystemAdviceDefinitions.guardAgain(CHANGES.get().pop());
		}
		if (changesProxies) {
			JavaAspectJNetworkSystemAdviceDefinitions.watchProxies();
		}
	}

	/**
	 * Asks every advice a direct call would run before it. Handing over tasks is
	 * checked in {@link #handOver}.
	 *
	 * @param values the object, if any, and the arguments
	 * @throws Throwable the refusal
	 */
	private void askAdvice(@Nonnull Object[] values) throws Throwable {
		if (!isEnforcing()) {
			return;
		}
		JoinPoint joinPoint = joinPoint(values);
		List<String> parameters = Arrays.stream(descriptor.parameterArray()).map(Class::getName).toList();
		for (Advice candidate : advice) {
			if ((!handsOverBatch && !handsOverTask || candidate.area() != JavaAOPTestCaseSupported.THREAD_CREATION)
					&& candidate.calls().matches(owner, member, parameters,
					receiver -> isInstance(receiver, joinPoint.getTarget()))) {
				MethodHandles.Lookup lookup = MethodHandles.publicLookup();
				Object instance = lookup
						.findStatic(candidate.aspectClass(), "aspectOf", MethodType.methodType(candidate.aspectClass())).invoke();
				MethodHandle asked = lookup.unreflect(candidate.method()).bindTo(instance);
				if (candidate.method().getParameterCount() == 0) {
					asked.invoke();
				} else {
					asked.invoke(joinPoint);
				}
			}
		}
		if (throughSuper && isAboutFiles()) {
			JavaAspectJFileSystemAdviceDefinitions.rememberCreatedHandle(null, true);
		}
	}

	/**
	 * Checks the tasks a call hands to a pool and keeps them validated until
	 * {@link #finished}, as the advice around a direct call does.
	 *
	 * @param values the object, if any, and the arguments
	 * @return the first argument, a batch guarded against changes
	 */
	@Nullable
	private Object handOver(@Nonnull Object[] values) {
		if (startsWorkers) {
			boolean begun = isEnforcing();
			if (begun) {
				JavaAspectJThreadSystemAdviceDefinitions.beginStartingWorkers(joinPoint(values));
			}
			HAND_OVERS.get().push(begun);
			return null;
		}
		Object given = values[onObject ? 1 : 0];
		Object handedOver = given;
		boolean opened = false;
		if (isEnforcing() && handsOverBatch) {
			handedOver = JavaAspectJThreadSystemAdviceDefinitions.aspectOf().checkTaskBatch(joinPoint(values),
					(Collection<?>) given);
			opened = handedOver != given;
		} else if (isEnforcing() && forksBatch) {
			handedOver = JavaAspectJThreadSystemAdviceDefinitions.aspectOf().checkForkedBatch(joinPoint(values), given);
		} else if (isEnforcing() && handsOverTask) {
			opened = JavaAspectJThreadSystemAdviceDefinitions.aspectOf().checkSingleTaskHandOver(joinPoint(values));
		}
		HAND_OVERS.get().push(opened);
		return handedOver;
	}

	/**
	 * Puts the factory of Ares before the one the code gives a pool.
	 *
	 * @param values the pool, if the call names one, and the factory
	 * @return the factory to hand on
	 */
	@Nullable
	private Object handFactory(@Nonnull Object[] values) {
		return onObject
				? JavaAspectJThreadSystemAdviceDefinitions.checkingFactoryFor(values[1], values[0],
						throughSuper ? owner : values[0].getClass())
				: JavaAspectJThreadSystemAdviceDefinitions.checkingFactory(values[0], null);
	}

	/**
	 * Returns the batch the code handed over where the call returned the copy.
	 *
	 * @param values what the call returned, the copy and the batch
	 * @return what the code gets back
	 */
	@Nullable
	private Object givenBatch(@Nonnull Object[] values) {
		return values[0] == values[1] ? values[2] : values[0];
	}

	/**
	 * Ends what {@link #handOver} began, when the call returned or threw.
	 *
	 * @param values nothing
	 */
	private void finished(@Nonnull Object[] values) {
		boolean begun = HAND_OVERS.get().pop();
		if (begun && startsWorkers) {
			JavaAspectJThreadSystemAdviceDefinitions.endStartingWorkers();
		} else if (begun) {
			JavaAspectJThreadSystemAdviceDefinitions.closeTaskScope();
		}
	}

	/**
	 * Whether an object is of the type a pointcut asks for.
	 *
	 * @param typeName the binary name of the type
	 * @param object   the object
	 * @return {@code true} if it is
	 */
	private static boolean isInstance(@Nonnull String typeName, @Nullable Object object) {
		try {
			return Class.forName(typeName, false, ClassLoader.getPlatformClassLoader()).isInstance(object);
		} catch (ClassNotFoundException unknown) {
			return true;
		}
	}

	/**
	 * Copies the source an XML parser is given, so that the check and the JDK see
	 * the same.
	 *
	 * @param values the parser and the source
	 * @return the copy, or the source itself for a parser that may keep it
	 */
	@Nullable
	private Object copySource(@Nonnull Object[] values) {
		return isAboutFiles() ? JavaAspectJFileSystemAdviceDefinitions.sourceFor(values[0], descriptor.parameterArray(),
				throughSuper, values[1]) : values[1];
	}

	/**
	 * Gives the handler of a {@code SAXParser} to its reader, so that Ares can check
	 * the files the handler does not resolve.
	 *
	 * @param values the parser and the handler
	 * @return the handler still to be passed on, or {@code null}
	 */
	@Nullable
	private Object handHandler(@Nonnull Object[] values) {
		return isAboutFiles() ? JavaAspectJFileSystemAdviceDefinitions.handedToReader(values[0],
				descriptor.parameterArray(), values[1]) : values[1];
	}

	/**
	 * Puts the selector of Ares before the one an HTTP client is given, or before a
	 * new default one.
	 *
	 * @param values the selector
	 * @return the selector to pass on, or {@code null}
	 */
	@Nullable
	private Object watchSelector(@Nonnull Object[] values) {
		if (!changesProxies) {
			return values[0];
		}
		if (!"setDefault".equals(member)) {
			return JavaAspectJNetworkSystemAdviceDefinitions.watched(values[0]);
		}
		return setsTheDefaultOfTheJdk() ? JavaAspectJNetworkSystemAdviceDefinitions.watchedDefault(values[0])
				: values[0];
	}

	/**
	 * Whether the reference leads to the JDK, not to a method of the same name that
	 * a subclass declares.
	 *
	 * @return whether it does
	 */
	private boolean setsTheDefaultOfTheJdk() {
		try {
			return owner.getMethod("setDefault", ProxySelector.class).getDeclaringClass() == ProxySelector.class;
		} catch (NoSuchMethodException hidden) {
			return false;
		}
	}

	/**
	 * Copies the options of an opening, so that the check and the JDK see the same.
	 *
	 * @param values the options
	 * @return the copy
	 */
	@Nullable
	private Object copyOptions(@Nonnull Object[] values) {
		return isEnforcing() && isAboutFiles() ? JavaAspectJFileSystemAdviceDefinitions.optionSnapshot(values[0])
				: values[0];
	}

	/**
	 * Adds {@code CREATE_NEW} to the checked options where the policy lets the code
	 * create the file but not overwrite it. The JDK then refuses a file that
	 * appeared after the check.
	 *
	 * @param values the object, if any, and the arguments
	 * @return the options to open with
	 */
	@Nullable
	private Object openOptions(@Nonnull Object[] values) {
		JoinPoint joinPoint = joinPoint(values);
		Object[] arguments = joinPoint.getArgs();
		int position = Math.max(descriptor.parameterList().lastIndexOf(java.nio.file.OpenOption[].class),
				descriptor.parameterList().lastIndexOf(Set.class));
		Object options = arguments[position];
		CREATING.remove();
		if (!isEnforcing() || !isAboutFiles()
				|| !JavaAspectJFileSystemAdviceDefinitions.needsAtomicCreation(joinPoint, arguments[0], options)) {
			return options;
		}
		CREATING.set(joinPoint);
		return JavaAspectJFileSystemAdviceDefinitions.withCreateNew(options);
	}

	/**
	 * Reports what the call returned, as the advice after a direct call does.
	 *
	 * @param values the returned object, and the object asked if there is one
	 */
	private void opened(@Nonnull Object[] values) {
		CREATING.remove();
		if (values[0] instanceof HttpClient client) {
			if ("build".equals(member) && onObject && values[1] instanceof HttpClient.Builder builder) {
				JavaAspectJNetworkSystemAdviceDefinitions.rememberClient(client, builder.getClass());
			} else if ("newHttpClient".equals(member) && owner == HttpClient.class) {
				JavaAspectJNetworkSystemAdviceDefinitions.rememberClient(client, owner);
			}
		}
		if (isEnforcing() && isAboutFiles()) {
			JavaAspectJFileSystemAdviceDefinitions.rememberOpened(values[0], onObject);
		}
	}

	/**
	 * Reports that the call threw, as the advice after a direct call does. An
	 * opening that found a file which appeared after the check is refused.
	 *
	 * @param values the exception
	 */
	private void failed(@Nonnull Object[] values) {
		if (isEnforcing() && isAboutFiles()) {
			JavaAspectJFileSystemAdviceDefinitions.rememberCreatedHandle(null, true);
			JoinPoint creating = CREATING.get();
			CREATING.remove();
			if (creating != null) {
				JavaAspectJFileSystemAdviceDefinitions.refuseReplacementThroughReference((Throwable) values[0], creating);
			}
		}
	}
}

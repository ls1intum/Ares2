package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.util.Set;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

/**
 * Checks the JDK methods that open a file with their options as a set, and
 * hands the JDK a copy of those options taken before the check. The code's own
 * set is walked once, outside the check, so it cannot show the check other
 * options than the JDK gets. Where the policy lets the code create the missing
 * file but not overwrite it, the copy also says {@code CREATE_NEW}, so a file
 * that appears between the check and the opening is refused rather than
 * replaced.
 */
public final class JavaInstrumentationOpenWithOptionSetMethodAdvice {
	/**
	 * Refuses to make an object of this class, which only holds the advice.
	 */
	private JavaInstrumentationOpenWithOptionSetMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationOpenWithOptionSetMethodAdvice"));
	}

	/**
	 * Runs before the opening: copies the options, adds {@code CREATE_NEW} where
	 * only creating is allowed, gives the JDK the copy and checks the call with the
	 * standard options of that copy. An attribute of the code's own runs before the
	 * JDK opens the file, so the file is then held in place until the call ends.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param methodSignature   its parameter types
	 * @param instance          receiver, or {@code null}
	 * @param path              the file, the first argument
	 * @param options           the option set, replaced by the copy
	 * @param held              the entry that holds the file in place, or
	 *                          {@code null}
	 * @param parameters        all arguments as the call made them
	 * @return whether {@code CREATE_NEW} was added
	 * @throws SecurityException if forbidden
	 */
	@Advice.OnMethodEnter
	public static boolean onEnter(@Advice.Origin("#t") String declaringTypeName, @Advice.Origin("#m") String methodName,
			@Advice.Origin("#s") String methodSignature, @Advice.This(optional = true) Object instance,
			@Advice.Argument(value = 0, typing = Assigner.Typing.DYNAMIC) Object path,
			@Advice.Argument(value = 1, readOnly = false, typing = Assigner.Typing.DYNAMIC) Object options,
			@Advice.Local("held") Object[] held, @Advice.AllArguments Object... parameters) {
		Set<Object> snapshot = JavaInstrumentationAdviceFileSystemToolbox.snapshotOfOpenOptions(options);
		boolean createNewAdded = JavaInstrumentationAdviceFileSystemToolbox.addCreateNewWhereOnlyCreationIsAllowed(path,
				snapshot, declaringTypeName, methodName);
		options = snapshot;
		held = JavaInstrumentationAdviceFileSystemToolbox.checkAndHoldTheTarget("read", declaringTypeName, methodName,
				methodSignature, JavaInstrumentationAdviceFileSystemToolbox.receiverAttributes(instance),
				JavaInstrumentationAdviceFileSystemToolbox.withStandardOpenOptions(parameters, snapshot), instance);
		return createNewAdded;
	}

	/**
	 * Runs after the opening. Releases the file, remembers the handle it returned
	 * if Ares allowed it to create its file, and turns the JDK's report of an
	 * existing file into the overwrite refusal where Ares added {@code CREATE_NEW}.
	 *
	 * @param createNewAdded    whether {@code CREATE_NEW} was added
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param methodSignature   its parameter types
	 * @param path              the file, the first argument
	 * @param held              the entry that holds the file in place, or
	 *                          {@code null}
	 * @param returned          the value the method returned, or {@code null}
	 * @param thrown            what the method threw, or {@code null}
	 */
	@Advice.OnMethodExit(onThrowable = Throwable.class)
	public static void onExit(@Advice.Enter boolean createNewAdded, @Advice.Origin("#t") String declaringTypeName,
			@Advice.Origin("#m") String methodName, @Advice.Origin("#s") String methodSignature,
			@Advice.Argument(value = 0, typing = Assigner.Typing.DYNAMIC) Object path,
			@Advice.Local("held") Object[] held, @Advice.Return(typing = Assigner.Typing.DYNAMIC) Object returned,
			@Advice.Thrown(readOnly = false) Throwable thrown) {
		JavaInstrumentationAdviceFileSystemToolbox.releaseTheTarget(held);
		JavaInstrumentationAdviceFileSystemToolbox.rememberCreatedHandle(returned, thrown != null);
		if (createNewAdded && thrown != null) {
			thrown = JavaInstrumentationAdviceFileSystemToolbox.replacementRefusalOr(thrown, path, declaringTypeName,
					methodName, methodSignature);
		}
	}
}

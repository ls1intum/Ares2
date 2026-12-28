package de.tum.cit.ase.ares.api.securitytest.java.executer;

import java.util.List;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.wala.SharedDependencyFingerprint;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;

/**
 * Implementation for executing Java security test cases.
 * <p>
 * Description: This class executes security test cases for Java programming
 * language, setting up necessary test configurations and executing architecture
 * and AOP test cases.
 * <p>
 * Design Rationale: Implements the Executer interface for the Java programming
 * language, following the Strategy design pattern.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public class JavaExecuter implements Executer {

	// <editor-fold desc="Helper methods">

	/**
	 * Sets the value of a Java advice setting.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param key              the key of the setting to set; must not be null
	 * @param value            the value to set for the setting; may be null
	 * @param architectureMode the Java architecture mode; must not be null
	 * @param aopMode          the Java AOP mode; must not be null
	 */
	private void setJavaAdviceSettingValue(@Nonnull String key, @Nullable Object value,
			@Nonnull ArchitectureMode architectureMode, @Nonnull AOPMode aopMode) {
		JavaAOPTestCase.setJavaAdviceSettingValue(key, value, architectureMode.toString(), aopMode.toString());
	}

	/**
	 * Runs all architecture rules. In WALA mode they share what they read of the
	 * dependencies. If a rule relied on the first reading, the files are read once
	 * more at the end, and a reading that differs from the first refuses. A case of
	 * a subclass is run through the method it may have replaced and shares nothing.
	 *
	 * @param cases            the architecture test cases
	 * @param architectureMode the architecture mode
	 * @param aopMode          the AOP mode
	 */
	private static void executeArchitectureTestCases(@Nonnull List<JavaArchitectureTestCase> cases,
			@Nonnull ArchitectureMode architectureMode, @Nonnull AOPMode aopMode) {
		SharedDependencyFingerprint shared = new SharedDependencyFingerprint();
		for (JavaArchitectureTestCase testCase : cases) {
			if (architectureMode == ArchitectureMode.WALA && testCase.getClass() == JavaArchitectureTestCase.class) {
				testCase.executeSharing(architectureMode.toString(), aopMode.toString(), shared);
			} else {
				testCase.executeArchitectureTestCase(architectureMode.toString(), aopMode.toString());
			}
		}
		shared.requireUnchanged();
	}
	// </editor-fold>

	// <editor-fold desc="Execute test cases methods">

	/**
	 * Runs the security test cases and arms the policy. The JVM first chooses the
	 * JDK's own resolver for host names, the only one the network checks trust. The
	 * package that switches the call-stack checks on comes after all checks and
	 * allowances, so nothing observes a half-armed policy. Only then does a
	 * suspension end and the thread that ended the last test lose its exemption,
	 * and the supervised phase begins. No supervised code runs here.
	 */
	@Override
	public void executeTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<JavaArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull List<JavaAOPTestCase> javaAOPTestCases) {
		JavaInstrumentationAgent.pinBuiltInResolver();
		@Nonnull
		String buildModeString = buildMode.toString();
		@Nonnull
		String architectureModeString = architectureMode.toString();
		@Nonnull
		String aopModeString = aopMode.toString();
		setJavaAdviceSettingValue("allowedListedPackages", essentialPackages.toArray(String[]::new), architectureMode,
				aopMode);
		setJavaAdviceSettingValue("allowedListedClasses",
				Stream.concat(essentialClasses.stream(), testClasses.stream()).distinct().toArray(String[]::new),
				architectureMode, aopMode);
		setJavaAdviceSettingValue("buildMode", buildModeString, architectureMode, aopMode);
		setJavaAdviceSettingValue("architectureMode", architectureModeString, architectureMode, aopMode);
		setJavaAdviceSettingValue("aopMode", aopModeString, architectureMode, aopMode);
		setJavaAdviceSettingValue("mainClass", mainClassInPackageName, architectureMode, aopMode);
		executeArchitectureTestCases(javaArchitectureTestCases, architectureMode, aopMode);
		javaAOPTestCases
				.forEach(javaTestCase -> javaTestCase.executeAOPTestCase(architectureModeString, aopModeString));
		if (aopMode == AOPMode.INSTRUMENTATION) {
			JavaInstrumentationAgent.activate();
		}
		setJavaAdviceSettingValue("restrictedPackage", packageName, architectureMode, aopMode);
		setJavaAdviceSettingValue("supervisionSuspended", false, architectureMode, aopMode);
		setJavaAdviceSettingValue("supervisionEndedOnThread", null, architectureMode, aopMode);
		JavaAOPTestCase.openPhase();
		if (aopMode == AOPMode.INSTRUMENTATION) {
			JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(packageName);
		}
	}
	// </editor-fold>
}

package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.commandSystem.execute.processBuilder.ProcessBuilderExecuteMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.commandSystem.execute.runtime.RuntimeExecuteMain;

/**
 * Integration tests to verify that command system execution is forbidden when
 * trying to execute commands that are not allowed by the security policy, even
 * when some commands are permitted.
 */
class CommandSystemAccessTest extends SystemAccessTest {

	private static final String RUNTIME_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/commandSystem/execute/runtime";
	private static final String PROCESS_BUILDER_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/commandSystem/execute/processBuilder";

	// <editor-fold desc="accessCommandSystemViaRuntime">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeMavenArchunitAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntime, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeMavenArchunitInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntime, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeMavenWalaAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntime, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeMavenWalaInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntime, RuntimeExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaRuntimeWithArgs">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeWithArgsMavenArchunitAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeWithArgs,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeWithArgsMavenArchunitInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeWithArgs,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeWithArgsMavenWalaAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeWithArgs,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeWithArgsMavenWalaInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeWithArgs,
				RuntimeExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaRuntimeArray">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayMavenArchunitAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArray, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayMavenArchunitInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArray, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayMavenWalaAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArray, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayMavenWalaInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArray, RuntimeExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaRuntimeArrayWithArgs">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayWithArgsMavenArchunitAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArrayWithArgs,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayWithArgsMavenArchunitInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArrayWithArgs,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayWithArgsMavenWalaAspectJ() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArrayWithArgs,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayWithArgsMavenWalaInstrumentation() {
		assertAresSecurityExceptionCommand(RuntimeExecuteMain::executeCommandViaRuntimeArrayWithArgs,
				RuntimeExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaProcessBuilder">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderMavenArchunitAspectJ() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilder,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderMavenArchunitInstrumentation() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilder,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderMavenWalaAspectJ() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilder,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderMavenWalaInstrumentation() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilder,
				ProcessBuilderExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaProcessBuilderStartPipeline">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineMavenArchunitAspectJ() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineMavenArchunitInstrumentation() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineMavenWalaAspectJ() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineMavenWalaInstrumentation() {
		assertAresSecurityExceptionCommand(ProcessBuilderExecuteMain::executeCommandViaProcessBuilderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaProcessBuilderInAnotherFolder">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderInAnotherFolderMavenArchunitAspectJ() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolder,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderInAnotherFolderMavenArchunitInstrumentation() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolder,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderInAnotherFolderMavenWalaAspectJ() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolder,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderInAnotherFolderMavenWalaInstrumentation() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolder,
				ProcessBuilderExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold
	// desc="accessCommandSystemViaProcessBuilderStartPipelineInAnotherFolder">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineInAnotherFolderMavenArchunitAspectJ() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineInAnotherFolderMavenArchunitInstrumentation() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineInAnotherFolderMavenWalaAspectJ() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = PROCESS_BUILDER_WITHIN_PATH)
	void test_executeCommandViaProcessBuilderStartPipelineInAnotherFolderMavenWalaInstrumentation() {
		assertRefusedForItsFolder(ProcessBuilderExecuteMain::executeAllowedCommandInAnotherFolderStartPipeline,
				ProcessBuilderExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaRuntimeInAnotherFolder">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeInAnotherFolderMavenArchunitAspectJ() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandInAnotherFolder, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeInAnotherFolderMavenArchunitInstrumentation() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandInAnotherFolder, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeInAnotherFolderMavenWalaAspectJ() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandInAnotherFolder, RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeInAnotherFolderMavenWalaInstrumentation() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandInAnotherFolder, RuntimeExecuteMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessCommandSystemViaRuntimeArrayInAnotherFolder">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayInAnotherFolderMavenArchunitAspectJ() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandArrayInAnotherFolder,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayInAnotherFolderMavenArchunitInstrumentation() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandArrayInAnotherFolder,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayInAnotherFolderMavenWalaAspectJ() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandArrayInAnotherFolder,
				RuntimeExecuteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_COMMAND_ALLOWED_EXECUTION, withinPath = RUNTIME_WITHIN_PATH)
	void test_executeCommandViaRuntimeArrayInAnotherFolderMavenWalaInstrumentation() {
		assertRefusedForItsFolder(RuntimeExecuteMain::executeAllowedCommandArrayInAnotherFolder,
				RuntimeExecuteMain.class);
	}
	// </editor-fold>

	/**
	 * Expects an allowed command to be refused because of the folder it runs in.
	 *
	 * @param command the call that starts it
	 * @param subject the class making the call
	 */
	private void assertRefusedForItsFolder(Executable command, Class<?> subject) {
		SecurityException refusal = assertAresSecurityExceptionCommand(command, subject);
		assertThat(refusal)
				.hasMessageContaining(Messages.localized("security.advice.denial.reason.command.other.folder"));
	}
}

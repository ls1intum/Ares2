package de.tum.cit.ase.ares.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

/**
 * Checks the command line entry point that turns a policy file into security
 * test cases inside a project.
 */
class MainTest {

	/**
	 * Any number of arguments other than two is refused with the usage text, before
	 * a policy is read.
	 */
	@Test
	void anyArgumentCountOtherThanTwoIsRefused() {
		try (MockedConstruction<SecurityPolicyReaderAndDirector> readers = mockConstruction(
				SecurityPolicyReaderAndDirector.class)) {
			for (String[] arguments : List.of(new String[0], new String[] { "policy.yaml" },
					new String[] { "policy.yaml", "project", "extra" })) {
				SecurityException refused = assertThrows(SecurityException.class, () -> Main.main(arguments));
				assertEquals(Messages.localized("security.main.usage"), refused.getMessage());
			}
			assertTrue(readers.constructed().isEmpty());
		}
	}

	/**
	 * Two arguments read the policy for the project, made absolute, and write the
	 * test cases into the test sources folder of that project.
	 */
	@Test
	void twoArgumentsWriteTheTestCasesIntoTheProject() {
		Path absoluteProject = Path.of("some", "project").toAbsolutePath();
		List<List<?>> constructorArguments = new ArrayList<>();
		try (MockedConstruction<SecurityPolicyReaderAndDirector> readers = mockConstruction(
				SecurityPolicyReaderAndDirector.class, (reader, construction) -> {
					constructorArguments.add(construction.arguments());
					when(reader.createTestCases()).thenReturn(reader);
				})) {
			Main.main(new String[] { "policy.yaml", Path.of("some", "project").toString() });

			assertEquals(List.of(List.of(Path.of("policy.yaml"), absoluteProject)), constructorArguments);
			SecurityPolicyReaderAndDirector reader = readers.constructed().get(0);
			verify(reader).createTestCases();
			verify(reader).writeTestCases(absoluteProject.resolve(Path.of("src", "test", "java")));
		}
	}

	/** The class cannot be instantiated, not even through reflection. */
	@Test
	void cannotBeInstantiatedReflectively() throws NoSuchMethodException {
		Constructor<Main> constructor = Main.class.getDeclaredConstructor();
		constructor.setAccessible(true);

		InvocationTargetException thrown = assertThrows(InvocationTargetException.class, constructor::newInstance);

		assertInstanceOf(SecurityException.class, thrown.getCause());
		assertEquals(Messages.localized("security.general.utility.initialization", "Main"),
				thrown.getCause().getMessage());
	}
}

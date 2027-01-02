package de.tum.cit.ase.ares.gradle;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.process.CommandLineArgumentProvider;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;

/**
 * The settings handed to the Java process that runs the tests, as system
 * properties, which JUnit passes on to Ares. The test output folders are the
 * running test task's own, read when it starts.
 */
public abstract class AresSystemProperties implements CommandLineArgumentProvider {

	/** Creates the object; Gradle fills in its properties. */
	public AresSystemProperties() {
		super();
	}

	/**
	 * The settings with a fixed value, by name.
	 *
	 * @return the settings
	 */
	@Input
	public abstract MapProperty<String, String> getProperties();

	/**
	 * The test task's compiled test classes, whose classes Ares trusts. The task
	 * already tracks them as its own input.
	 *
	 * @return the folders
	 */
	@Internal
	public abstract ConfigurableFileCollection getTestClassesDirectories();

	/**
	 * Returns one {@code -D} argument per setting.
	 *
	 * @return the arguments
	 * @throws org.gradle.api.InvalidUserDataException if a test output folder's
	 *                                                 name holds the separator of
	 *                                                 the folder list
	 */
	@Override
	public Iterable<String> asArguments() {
		List<String> arguments = new ArrayList<>();
		for (Map.Entry<String, String> property : getProperties().get().entrySet()) {
			arguments.add("-D" + property.getKey() + "=" + property.getValue());
		}
		String folders = getTestClassesDirectories().getFiles().stream().map(File::getAbsolutePath)
				.map(AresSystemProperties::withoutListSeparator).collect(Collectors.joining(File.pathSeparator));
		arguments.add("-D" + AresAutoInjectionSettings.TEST_CLASSES_DIRS + "=" + folders);
		return arguments;
	}

	/**
	 * Refuses a test output folder whose name holds the separator of the folder
	 * list, since Ares would read it as several folders and trust classes in each.
	 *
	 * @param folder the folder's absolute path
	 * @return the same path
	 */
	private static String withoutListSeparator(String folder) {
		if (folder.contains(File.pathSeparator)) {
			throw AresMessages.refusal("ares.gradle.testoutput.separator", folder, File.pathSeparator);
		}
		return folder;
	}
}

package de.tum.cit.ase.ares.testutilities;

import java.io.File;
import java.io.IOException;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJAbstractAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.util.FileTools;

/**
 * Asks a runtime backend whether Ares' own file reading tool is at work for
 * Ares, from inside that tool. The tool reads a small settings file into an
 * {@link Answer}, whose setter asks the backend, so the tool is on the call
 * stack while the question is asked. This class lies outside Ares' own
 * packages, so a read it starts counts as started by someone else.
 */
public final class SetupUtilityQuestion {

	/** Prevents creating instances of this helper. */
	private SetupUtilityQuestion() {
	}

	/**
	 * Reads a settings file naming a backend through Ares' reading tool, started
	 * from this class.
	 *
	 * @param settings the settings file
	 * @return what the backend answered while the tool was reading
	 * @throws IOException if the file cannot be read
	 */
	public static boolean askFromOutsideAres(File settings) throws IOException {
		return FileTools.readYamlFile(settings, Answer.class).inProgress();
	}

	/**
	 * Asks a backend whether Ares' reading tool is at work for Ares right now.
	 *
	 * @param backend the backend's name
	 * @return its answer
	 */
	public static boolean ask(String backend) {
		Class<?> owner = AOPMode.ASPECTJ.name().equals(backend) ? JavaAspectJAbstractAdviceDefinitions.class
				: JavaInstrumentationAdviceAbstractToolbox.class;
		return AdviceSettings.<Boolean>call(owner, "isProjectSourcesFinderInProgress", new Class<?>[0]);
	}

	/** What the settings file is read into; naming the backend asks it. */
	public static final class Answer {

		/** What the backend answered. */
		private boolean inProgress;

		/** Creates an answer that has not asked yet. */
		public Answer() {
			inProgress = false;
		}

		/**
		 * Asks the named backend, as the reading tool fills in the setting.
		 *
		 * @param backend the backend's name
		 */
		public void setBackend(String backend) {
			inProgress = ask(backend);
		}

		/**
		 * Gives what the backend answered.
		 *
		 * @return the answer
		 */
		public boolean inProgress() {
			return inProgress;
		}
	}
}

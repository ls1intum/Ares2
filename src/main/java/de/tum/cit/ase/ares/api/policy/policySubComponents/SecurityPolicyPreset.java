package de.tum.cit.ase.ares.api.policy.policySubComponents;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nonnull;

/**
 * The named presets a policy may build on: ready-made lists of permissions for
 * one library or one common exercise scenario, shipped inside Ares.
 * <p>
 * Each constant names its YAML file under {@code policy/presets/} and the kinds
 * of access it opens. Granting anything of one kind ends the architecture check
 * for that whole kind, so an instructor must be able to see it.
 *
 * @since 2.1.5
 * @author Luka Petrovic
 */
public enum SecurityPolicyPreset {

	/** Everyday JDK packages such as collections, time and text, nothing else. */
	NO_EXTERNAL_ACCESS("no-external-access.yaml"),
	/** The everyday packages plus bounded threads and parallel streams. */
	THREAD_BASED_CONCURRENCY("thread-based-concurrency.yaml", OpenedCategory.THREAD_CREATIONS),
	/**
	 * The everyday packages plus {@code java.nio.file}. It names no path: the
	 * instructor adds the read-only paths in their own file.
	 */
	SPECIFIC_FILE_READS("specific-file-reads.yaml"),
	/** The qualifier annotations of the Checker Framework. */
	CHECKER_FRAMEWORK("checker-framework.yaml"),
	/** The JavaFX packages, without a screen. */
	JAVAFX("javafx.yaml"),
	/** The libGDX packages, without a backend. */
	LIBGDX("libgdx.yaml"),
	/** The Swing and AWT packages, without a screen. */
	SWING("swing.yaml"),
	/** The Spring Framework and Reactor packages, without a server. */
	SPRING("spring.yaml"),
	/** The EasyMock package, and reading EasyMock's own settings file. */
	EASYMOCK("easymock.yaml", OpenedCategory.FILE_SYSTEM_INTERACTIONS),
	/** The Mockito package. */
	MOCKITO("mockito.yaml"),
	/** The ActiveMQ client and the JMS interfaces it implements. */
	ACTIVEMQ("activemq.yaml"),
	/** The JUnit Jupiter API only, never the launcher that starts a test run. */
	JUNIT("junit.yaml"),
	/** The Guice package and the injection annotations it reads. */
	GUICE("guice.yaml"),
	/** The Unirest client. It names no host or port. */
	UNIREST("unirest.yaml"),
	/** The Apache Commons Lang package. */
	APACHE_COMMONS("apache-commons.yaml");

	/**
	 * A kind of access whose architecture check ends once a preset grants anything
	 * of it. Imports are not listed: the import check stays on for every package a
	 * preset does not name.
	 */
	public enum OpenedCategory {
		/** File reads, writes, creations, executions and deletions. */
		FILE_SYSTEM_INTERACTIONS,
		/** Network connections. */
		NETWORK_CONNECTIONS,
		/** Commands started as a new process. */
		COMMAND_EXECUTIONS,
		/** Threads the code creates. */
		THREAD_CREATIONS
	}

	/** The preset's YAML file name under {@code policy/presets/}. */
	@Nonnull
	private final String resourceFileName;

	/** The kinds of access this preset opens; empty when it opens none. */
	@Nonnull
	private final Set<OpenedCategory> openedCategories;

	/**
	 * Creates a preset. The parameters carry no annotation on purpose: javac
	 * records them against a constructor that also has the hidden enum name and
	 * ordinal, and JDK 21.0.12 then rejects the class file.
	 *
	 * @param resourceFileName the YAML file name.
	 * @param openedCategories the kinds of access the file grants anything in.
	 */
	SecurityPolicyPreset(String resourceFileName, OpenedCategory... openedCategories) {
		this.resourceFileName = resourceFileName;
		Set<OpenedCategory> opened = EnumSet.noneOf(OpenedCategory.class);
		opened.addAll(Set.of(openedCategories));
		this.openedCategories = Set.copyOf(opened);
	}

	/**
	 * Returns the preset's YAML file name.
	 *
	 * @since 2.1.5
	 * @author Luka Petrovic
	 * @return the file name under {@code policy/presets/}; never null.
	 */
	@Nonnull
	public String resourceFileName() {
		return resourceFileName;
	}

	/**
	 * Returns the kinds of access this preset opens, whose architecture check ends
	 * in every exercise that selects it.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @return an unmodifiable set; empty when the preset opens none.
	 */
	@Nonnull
	public Set<OpenedCategory> openedCategories() {
		return openedCategories;
	}

	/**
	 * Returns the message key of the preset's description, which says what it
	 * permits and when to choose it.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @return the key, such as {@code security.policy.preset.description.junit}.
	 */
	@Nonnull
	public String descriptionKey() {
		return "security.policy.preset.description." + name().toLowerCase(Locale.ROOT);
	}
}

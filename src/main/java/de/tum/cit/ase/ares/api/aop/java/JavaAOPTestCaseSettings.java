package de.tum.cit.ase.ares.api.aop.java;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Configuration settings for Java instrumentation aspect configurations.
 * <p>
 * This class holds the static configuration settings used by Java
 * instrumentation aspects, such as allowed file paths, network hosts and ports,
 * command executions, and thread creations. These settings are used to control
 * and manage various security-related behaviours in the application.
 * </p>
 * <p>
 * As a utility class, it is not intended to be instantiated.
 * </p>
 *
 * @version 2.0.0
 * @since 2.0.0
 */
// Every setting below is read and written by name through reflection, from
// JavaInstrumentationAdviceAbstractToolbox (getValueFromSettings ->
// resolveSettingsField -> getDeclaredField) and from the woven aspects. No compiler-visible
// reference to them exists, so PMD reports each one as an unused private field. They are the
// only channel through which a security policy reaches the advice: deleting one silently
// disarms the check it configures.
@SuppressWarnings("PMD.UnusedPrivateField")
public final class JavaAOPTestCaseSettings {

	/**
	 * Lock object for synchronising access to all security-related settings.
	 * <p>
	 * This ensures thread-safe access to settings during concurrent test execution,
	 * preventing race conditions that could lead to security bypasses.
	 * </p>
	 */
	private static final Object SETTINGS_LOCK = new Object();

	/**
	 * Private constructor to prevent instantiation of this utility class.
	 * <p>
	 * The constructor throws an {@link SecurityException} to enforce the utility
	 * class pattern.
	 * </p>
	 */
	private JavaAOPTestCaseSettings() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", "JavaAOPTestCaseSettings"));
	}

	/**
	 * Returns the lock object used for synchronising access to settings.
	 * <p>
	 * External code that needs to perform atomic check-and-modify operations on
	 * settings should synchronise on this lock.
	 * </p>
	 *
	 * @return the settings lock object
	 */
	public static Object getSettingsLock() {
		return SETTINGS_LOCK;
	}

	/**
	 * Each file permission path as written, mapped to the real place it named the
	 * first time this run installed it, or to {@link #UNRESOLVABLE}. Never cleared,
	 * so a link made later cannot move a permission, not even for a later test.
	 */
	private static final Map<String, String> PINNED_PATHS = new ConcurrentHashMap<>();

	/**
	 * Marks a permission path whose real place could not be found when it was
	 * pinned. Such a path is dropped and allows nothing. A path cannot contain the
	 * NUL character, so no real place equals this mark.
	 */
	private static final String UNRESOLVABLE = "\0unresolvable";

	/**
	 * Pins file permission paths to their real places: each one the first time this
	 * run sees it, then always the same. A path whose real place cannot be found is
	 * dropped, so it allows nothing. {@code *} and an empty entry stay as written,
	 * so the checks still refuse an empty entry.
	 *
	 * @param paths the paths as written, or {@code null}
	 * @return the pinned paths, or {@code null}
	 */
	public static String[] pinnedPaths(String[] paths) {
		if (paths == null) {
			return null;
		}
		List<String> pinned = new ArrayList<>(paths.length);
		for (String path : paths) {
			String place = path == null || "*".equals(path) || path.isEmpty() ? path
					: PINNED_PATHS.computeIfAbsent(path, JavaAOPTestCaseSettings::realPlace);
			if (!UNRESOLVABLE.equals(place)) {
				pinned.add(place);
			}
		}
		return pinned.toArray(new String[0]);
	}

	/**
	 * The real place a path names now, walked as the file system walks it: its
	 * nearest existing folder with its links and parent steps followed in order,
	 * then the part still to be made, as written. A path no existing folder of
	 * which can be followed, or with a parent step in the part still to be made, is
	 * {@link #UNRESOLVABLE}.
	 *
	 * @param path the path as written
	 * @return the real place, or {@link #UNRESOLVABLE}
	 */
	private static String realPlace(String path) {
		try {
			Path absolute = Path.of(path).toAbsolutePath();
			Path ancestor = absolute;
			while (ancestor != null && !Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
				ancestor = ancestor.getParent();
			}
			if (ancestor == null) {
				return UNRESOLVABLE;
			}
			Path rest = ancestor.getNameCount() == absolute.getNameCount() ? null
					: absolute.subpath(ancestor.getNameCount(), absolute.getNameCount());
			return hasParentStep(rest) ? UNRESOLVABLE
					: rest == null ? ancestor.toRealPath().toString()
							: ancestor.toRealPath().resolve(rest.normalize().toString()).toString();
		} catch (InvalidPathException | IOException | SecurityException unreadable) {
			return UNRESOLVABLE;
		}
	}

	/**
	 * Tells whether a path still to be made steps up with {@code ..}, which the
	 * file system cannot apply to a name that does not exist yet.
	 *
	 * @param rest the part still to be made, or {@code null}
	 * @return whether it has a parent step
	 */
	private static boolean hasParentStep(Path rest) {
		if (rest == null) {
			return false;
		}
		for (Path name : rest) {
			if ("..".equals(name.toString())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Each file permission path as written, mapped to the place of the symbolic
	 * link it named the first time this run saw it, or to {@link #NO_LINK_ENTRY}.
	 * Never cleared, like {@link #PINNED_PATHS}.
	 */
	private static final Map<String, String> LINK_ENTRIES = new ConcurrentHashMap<>();

	/**
	 * Marks a permission path that named no symbolic link when it was first seen.
	 */
	private static final String NO_LINK_ENTRY = "";

	/**
	 * The places of the symbolic links that permission paths name themselves, each
	 * taken the first time this run sees the path: the link's real folder and its
	 * own name. Deleting, moving or replacing a link acts on the link, so these let
	 * that be done to the named link alone, even one that points nowhere.
	 *
	 * @param paths the paths as written, or {@code null}
	 * @return the link places, or {@code null}
	 */
	public static String[] linkEntries(String[] paths) {
		if (paths == null) {
			return null;
		}
		List<String> entries = new ArrayList<>();
		for (String path : paths) {
			String entry = path == null || "*".equals(path) || path.isEmpty() ? NO_LINK_ENTRY
					: LINK_ENTRIES.computeIfAbsent(path, JavaAOPTestCaseSettings::linkPlace);
			if (!NO_LINK_ENTRY.equals(entry)) {
				entries.add(entry);
			}
		}
		return entries.toArray(new String[0]);
	}

	/**
	 * A pinned permission list and the link places its paths name, as one value.
	 * The checks honour the link places only while the installed list is this very
	 * array, so a list and link places of different installations never combine.
	 *
	 * @param pinned  the pinned list, as installed, or {@code null}
	 * @param entries the link places, or {@code null}
	 * @return the pair, or {@code null} if either is {@code null}
	 */
	public static Object[] linkEntriesOf(String[] pinned, String[] entries) {
		return pinned == null || entries == null ? null : new Object[] { pinned, entries };
	}

	/**
	 * The place of the symbolic link a path names: its real folder and its own
	 * name, both spelt as the file system spells them.
	 *
	 * @param path the path as written
	 * @return the place, or {@link #NO_LINK_ENTRY} if the path names no link or its
	 *         folder cannot be followed
	 */
	private static String linkPlace(String path) {
		try {
			Path absolute = Path.of(path).toAbsolutePath();
			Path parent = absolute.getParent();
			Path name = absolute.getFileName();
			if (parent == null || name == null || !Files.isSymbolicLink(absolute)) {
				return NO_LINK_ENTRY;
			}
			return parent.toRealPath().resolve(name.toString()).toRealPath(LinkOption.NOFOLLOW_LINKS).toString();
		} catch (InvalidPathException | IOException | SecurityException unreadable) {
			return NO_LINK_ENTRY;
		}
	}

	/**
	 * The mode of the build.
	 */
	private static volatile String buildMode = null;

	/**
	 * The mode of the architecture tests.
	 */
	private static volatile String architectureMode = null;

	/**
	 * The mode of the aspect-oriented programming (AOP) configuration.
	 */
	private static volatile String aopMode = null;

	/**
	 * The package that is restricted from certain operations.
	 */
	private static volatile String restrictedPackage = null;

	/**
	 * The main class.
	 */
	private static volatile String mainClass = null;

	/**
	 * List of packages that are allowed to be instrumented.
	 */
	private static volatile String[] allowedListedPackages = null;

	/**
	 * List of classes that are allowed to be instrumented.
	 */
	private static volatile String[] allowedListedClasses = null;

	/**
	 * Paths that are allowed to be read.
	 */
	private static volatile String[] pathsAllowedToBeRead = null;

	/**
	 * Paths that are allowed to be overwritten.
	 */
	private static volatile String[] pathsAllowedToBeOverwritten = null;

	/**
	 * Paths that are allowed to be created.
	 */
	private static volatile String[] pathsAllowedToBeCreated = null;

	/**
	 * Paths that are allowed to be executed.
	 */
	private static volatile String[] pathsAllowedToBeExecuted = null;

	/**
	 * Paths that are allowed to be executed.
	 */
	private static volatile String[] pathsAllowedToBeDeleted = null;

	/**
	 * The paths allowed to be overwritten that name a symbolic link, with the list
	 * they belong to, see {@link #linkEntriesOf}.
	 */
	private static volatile Object[] linkEntriesAllowedToBeOverwritten = null;

	/**
	 * The paths allowed to be created that name a symbolic link, with the list they
	 * belong to, see {@link #linkEntriesOf}.
	 */
	private static volatile Object[] linkEntriesAllowedToBeCreated = null;

	/**
	 * The paths allowed to be deleted that name a symbolic link, with the list they
	 * belong to, see {@link #linkEntriesOf}.
	 */
	private static volatile Object[] linkEntriesAllowedToBeDeleted = null;

	/**
	 * Paths that no rule may let supervised code overwrite, create or delete,
	 * whatever the policy allows: every policy file of the test run, and the links
	 * and folders on the way to each. For overwrite and delete the folders above
	 * them count too, so no folder can be moved away. {@code null} or empty
	 * protects nothing.
	 */
	private static volatile String[] pathsProtectedFromChange = null;

	/**
	 * The classes of the streams Ares puts between the standard output and the
	 * console, as trusted Ares code loaded them. The policy-file protection follows
	 * a stream of exactly one of these classes although it is no JDK class;
	 * {@code null} follows none.
	 */
	private static volatile Class<?>[] aresOutputStreamClasses = null;

	/**
	 * The standard output and error as Ares found them before it first guarded a
	 * test in this JVM. Where a stream of Ares writes to one of these very objects,
	 * the policy-file protection accepts it without following it; {@code null}
	 * accepts none.
	 */
	private static volatile Object[] consoleStreamsFoundFirst = null;

	/**
	 * Gives the calling thread the sink that collects the refusals of its test, the
	 * same for both copies of the settings; {@code null} collects none.
	 */
	private static volatile Supplier<AtomicReferenceArray<String[]>> refusalSinks = null;

	/**
	 * Hosts that are allowed to be connected to.
	 */
	private static volatile String[] hostsAllowedToBeConnectedTo = null;

	/**
	 * Ports that are allowed to be connected to.
	 */
	private static volatile int[] portsAllowedToBeConnectedTo = null;

	/**
	 * Hosts that are allowed to send data to.
	 */
	private static volatile String[] hostsAllowedToBeSentTo = null;

	/**
	 * Ports that are allowed to send data to.
	 */
	private static volatile int[] portsAllowedToBeSentTo = null;

	/**
	 * Hosts that are allowed to receive data from.
	 */
	private static volatile String[] hostsAllowedToBeReceivedFrom = null;

	/**
	 * Ports that are allowed to receive data from.
	 */
	private static volatile int[] portsAllowedToBeReceivedFrom = null;

	/**
	 * The computers a version 2 policy allows connecting to, also to send to them
	 * and to receive from them.
	 */
	private static volatile String[] hostsAllowedToBeReached = null;

	/**
	 * The port of each of these computers, {@code 0} for every port.
	 */
	private static volatile int[] portsAllowedToBeReached = null;

	/**
	 * The ports a version 2 policy allows waiting on, {@code 0} for one the system
	 * picks.
	 */
	private static volatile int[] portsAllowedToBeListenedOn = null;

	/**
	 * The addresses and ranges on other machines that may be served.
	 */
	private static volatile String[] sourcesAllowedToBeServed = null;

	/**
	 * The port each of these addresses may be served on.
	 */
	private static volatile int[] portsAllowedToBeServedOn = null;

	/**
	 * Commands that are allowed to be executed.
	 */
	private static volatile String[] commandsAllowedToBeExecuted = null;

	/**
	 * Arguments that are allowed to be passed to the commands.
	 */
	private static volatile String[][] argumentsAllowedToBePassed = null;

	/**
	 * Classes of threads that are allowed to be created.
	 */
	private static volatile String[] threadClassAllowedToBeCreated = null;

	/**
	 * Number of threads that are allowed to be created.
	 */
	private static volatile int[] threadNumberAllowedToBeCreated = null;

	/**
	 * The default temp directory, resolved to its real location, that trusted Ares
	 * code fixed when the JVM started. It holds for the whole JVM, so
	 * {@link #reset()} leaves it alone; {@code null} means nothing fixed it, and a
	 * temp file without a named directory is then refused.
	 */
	private static volatile String frozenDefaultTempDirectory = null;

	/**
	 * The thread that ended the last supervised test, or {@code null} while a test
	 * runs supervised. This thread, which runs JUnit and Ares, goes unchecked after
	 * a test has ended, and so do the threads it creates from then on. Any other
	 * thread the test left running, such as a shutdown hook, keeps being checked
	 * against no allowance at all.
	 */
	private static volatile Thread supervisionEndedOnThread = null;

	/**
	 * Marks the end of the last supervised test, a new object for each end, so a
	 * thread created after an earlier end is not taken for a later one's.
	 */
	private static volatile Object supervisionEndMark = null;

	/**
	 * The end mark a thread carries: set on the thread that ended a test, and
	 * inherited by each thread that one creates afterwards.
	 */
	private static final InheritableThreadLocal<Object> INHERITED_END_MARK = new InheritableThreadLocal<>();

	/**
	 * Whether only left-over threads are checked, because Ares does not guard what
	 * runs now: a test whose policy is deactivated, or a plain JUnit test.
	 */
	private static volatile boolean supervisionSuspended = false;

	/**
	 * Whether code of a timed-out test keeps running, so no check is lifted and
	 * nothing is allowed until the JVM ends.
	 */
	private static volatile boolean supervisionAbandoned = false;

	/**
	 * The mark of a thread that arms or pauses supervision, as the one JUnit runs
	 * on. It counts as left over only while it is in {@link #leftOverHosts}.
	 */
	private static final Object HOST = new Object();

	/**
	 * The mark of a thread made during a supervised phase. A thread that inherits
	 * from a marked one is marked too. While the checks are suspended, it stays
	 * checked.
	 */
	private static final Object LEFT_OVER = new Object();

	/**
	 * The number the JDK gave a thread when the supervised phase began, or
	 * {@code -1} while none is open.
	 */
	private static volatile long phaseOpenedAt = -1;

	/**
	 * The thread numbers at the start and the end of each closed phase, in turn. A
	 * thread with a number in between was made in that phase, also one that
	 * inherits no mark. The array is replaced, never changed.
	 */
	private static volatile long[] closedPhases = new long[0];

	/**
	 * The threads that opened a supervised phase and ran on when another one closed
	 * it, as a set-up does that ignores its time limit. Each counts as left over
	 * until it calls Ares again. The array is replaced, never changed.
	 */
	private static volatile Thread[] leftOverHosts = new Thread[0];

	/** The threads that armed something in the open phase. */
	private static Thread[] openers = new Thread[0];

	/**
	 * The thread that calls Ares, and those it descends from that called Ares
	 * before. JUnit makes a thread for a time limit from the one it runs on, which
	 * then waits, so that one is never left over.
	 */
	private static final InheritableThreadLocal<Thread[]> HOSTS = new InheritableThreadLocal<>();

	/** The mark of each thread, {@link #HOST}, {@link #LEFT_OVER} or none. */
	private static final InheritableThreadLocal<Object> PHASE_MARK = new PhaseMark();

	/**
	 * Decides on the mark of a new thread when it is made. A thread that JUnit runs
	 * on can change between two phases, so no mark has to be removed later.
	 */
	private static final class PhaseMark extends InheritableThreadLocal<Object> {

		/**
		 * Marks a thread made by a left-over one or during a phase.
		 *
		 * @param parentMark the mark of the thread that makes it
		 * @return {@link #LEFT_OVER}, or {@code null}
		 */
		@Override
		protected Object childValue(Object parentMark) {
			return parentMark == LEFT_OVER || phaseOpenedAt >= 0 || contains(leftOverHosts, Thread.currentThread())
					? LEFT_OVER
					: null;
		}
	}

	/**
	 * Whether a thread is among others.
	 *
	 * @param threads the others
	 * @param thread  the thread
	 * @return {@code true} if it is
	 */
	private static boolean contains(Thread[] threads, Thread thread) {
		for (Thread other : threads) {
			if (other == thread) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Leaves out a thread, and each one that has ended.
	 *
	 * @param threads the threads
	 * @param thread  the thread to leave out
	 * @return the others that still run
	 */
	private static Thread[] without(Thread[] threads, Thread thread) {
		List<Thread> others = new ArrayList<>();
		for (Thread other : threads) {
			if (other != thread && other.isAlive()) {
				others.add(other);
			}
		}
		return others.toArray(new Thread[0]);
	}

	/**
	 * Adds a thread, and leaves out each one that has ended.
	 *
	 * @param threads the threads
	 * @param thread  the thread to add
	 * @return all of them, the new one last
	 */
	private static Thread[] with(Thread[] threads, Thread thread) {
		Thread[] others = without(threads, thread);
		Thread[] all = Arrays.copyOf(others, others.length + 1);
		all[others.length] = thread;
		return all;
	}

	/**
	 * Counts the calling thread as one that JUnit and Ares run on, so it is not
	 * left over, even if it was before.
	 */
	private static void countAsHost() {
		Thread current = Thread.currentThread();
		PHASE_MARK.set(HOST);
		Thread[] hosts = HOSTS.get();
		HOSTS.set(with(hosts == null ? new Thread[0] : hosts, current));
		leftOverHosts = without(leftOverHosts, current);
	}

	/**
	 * Begins a supervised phase, once its policy is armed. Each thread made from
	 * now on, until the phase is paused or ended, counts as left over afterwards. A
	 * phase that is open already goes on.
	 */
	public static void openPhase() {
		synchronized (SETTINGS_LOCK) {
			if (supervisionAbandoned) {
				return;
			}
			countAsHost();
			openers = with(openers, Thread.currentThread());
			if (phaseOpenedAt < 0) {
				phaseOpenedAt = nextThreadNumber();
			}
		}
	}

	/**
	 * Ends the open phase, if any. Whichever thread armed something in it is left
	 * over from now on, unless it is the calling one or that descends from it. The
	 * phase counts as open until then, so no thread made meanwhile goes without a
	 * mark. The caller holds {@link #SETTINGS_LOCK} and counts as a host.
	 */
	private static void closePhase() {
		if (phaseOpenedAt < 0) {
			return;
		}
		long[] phases = Arrays.copyOf(closedPhases, closedPhases.length + 2);
		phases[phases.length - 2] = phaseOpenedAt;
		phases[phases.length - 1] = nextThreadNumber();
		closedPhases = phases;
		for (Thread opener : openers) {
			if (!contains(HOSTS.get(), opener)) {
				leftOverHosts = with(leftOverHosts, opener);
			}
		}
		openers = new Thread[0];
		phaseOpenedAt = -1;
	}

	/**
	 * Takes the next number the JDK gives to a thread. It gives them in order, when
	 * a thread is made. The thread made here is never started and inherits nothing.
	 *
	 * @return the number
	 */
	@SuppressWarnings("deprecation")
	private static long nextThreadNumber() {
		return new Thread(null, null, "ares-phase-number", 0, false).getId();
	}

	/**
	 * Ends a supervised test. Every allowance goes, but the package, the test
	 * classes and the modes stay, so code the test left running is refused from now
	 * on. The calling thread goes unchecked, see {@link #pauseSupervision()}. The
	 * package is never cleared here, since a moment without it would check nothing.
	 */
	public static void endSupervision() {
		synchronized (SETTINGS_LOCK) {
			if (supervisionAbandoned) {
				return;
			}
			clearAllowances();
			liftSuspension();
		}
	}

	/**
	 * Allows nothing and suspends nothing for a phase without a policy, as
	 * {@link #endSupervision()} does. Threads the calling thread created since the
	 * last end stay unchecked, so one that started in such a phase is not refused
	 * before its test. If the phase was suspended, other threads keep the
	 * allowances from before it, as one of the set-up needs them in the test ahead.
	 */
	public static void keepSupervisionEnded() {
		synchronized (SETTINGS_LOCK) {
			if (!supervisionSuspended) {
				clearAllowances();
			}
			JavaAOPTestCaseSettings.supervisionSuspended = false;
			if (supervisionEndedOnThread != Thread.currentThread()) {
				pauseSupervision();
			}
		}
	}

	/**
	 * Lets the calling thread, and each thread it creates from now on, go unchecked
	 * until the next test is armed. Any other thread keeps the allowances there are
	 * now, so one that started before its test does not lose them in between. A
	 * suspension stays.
	 */
	public static void pauseSupervision() {
		synchronized (SETTINGS_LOCK) {
			if (supervisionAbandoned) {
				return;
			}
			countAsHost();
			closePhase();
			Object endMark = new Object();
			INHERITED_END_MARK.set(endMark);
			JavaAOPTestCaseSettings.supervisionEndMark = endMark;
			JavaAOPTestCaseSettings.supervisionEndedOnThread = Thread.currentThread();
		}
	}

	/**
	 * Ends a suspension without arming a test: other threads get back the
	 * allowances from before it, which are none after a test has ended.
	 */
	public static void liftSuspension() {
		synchronized (SETTINGS_LOCK) {
			pauseSupervision();
			JavaAOPTestCaseSettings.supervisionSuspended = false;
		}
	}

	/**
	 * Lets the calling thread go unchecked instead of the one that ended the last
	 * test, as when JUnit ran that test on a thread of its own. While a test is
	 * armed this changes nothing.
	 */
	public static void moveExemptionToCallingThread() {
		synchronized (SETTINGS_LOCK) {
			if (supervisionEndedOnThread != null && supervisionEndedOnThread != Thread.currentThread()) {
				pauseSupervision();
			}
		}
	}

	/**
	 * Whether the checks are lifted now, see {@link #suspendSupervision()}.
	 *
	 * @return {@code true} while a suspension holds
	 */
	public static boolean isSupervisionSuspended() {
		return supervisionSuspended;
	}

	/**
	 * Whether a supervised phase has ended and nothing was armed or reset since, so
	 * code older than that end is still checked.
	 *
	 * @return {@code true} if the end of a test still holds
	 */
	public static boolean isSupervisionEnded() {
		return supervisionEndedOnThread != null;
	}

	/**
	 * Lifts the checks, for what Ares does not guard, until a test is armed or
	 * {@link #liftSuspension()} or {@link #endSupervision()} runs. A thread made
	 * during a supervised phase stays checked and keeps the allowances there are.
	 */
	public static void suspendSupervision() {
		synchronized (SETTINGS_LOCK) {
			countAsHost();
			closePhase();
			supervisionSuspended = !supervisionAbandoned;
		}
	}

	/**
	 * Takes every allowance for the rest of the JVM's life, because code of a
	 * timed-out test keeps running. Every thread stays checked, and nothing here
	 * lifts the checks again.
	 */
	public static void abandonSupervision() {
		synchronized (SETTINGS_LOCK) {
			clearAllowances();
			JavaAOPTestCaseSettings.supervisionEndedOnThread = null;
			JavaAOPTestCaseSettings.supervisionSuspended = false;
			JavaAOPTestCaseSettings.supervisionAbandoned = true;
		}
	}

	/**
	 * Resets every setting to its default, so nothing is checked at all, except the
	 * frozen temp directory, which holds for the whole JVM. Writers synchronise on
	 * {@link #SETTINGS_LOCK}, so a reset never interleaves field by field with a
	 * write of {@code JavaAOPTestCase}; readers do not, so it is not atomic for
	 * them.
	 */
	public static void reset() {
		synchronized (SETTINGS_LOCK) {
			if (supervisionAbandoned) {
				return;
			}
			JavaAOPTestCaseSettings.buildMode = null;
			JavaAOPTestCaseSettings.architectureMode = null;
			JavaAOPTestCaseSettings.aopMode = null;
			JavaAOPTestCaseSettings.restrictedPackage = null;
			JavaAOPTestCaseSettings.mainClass = null;
			JavaAOPTestCaseSettings.allowedListedPackages = null;
			JavaAOPTestCaseSettings.allowedListedClasses = null;
			clearAllowances();
			JavaAOPTestCaseSettings.pathsProtectedFromChange = null;
			JavaAOPTestCaseSettings.aresOutputStreamClasses = null;
			JavaAOPTestCaseSettings.consoleStreamsFoundFirst = null;
			JavaAOPTestCaseSettings.refusalSinks = null;
			JavaAOPTestCaseSettings.supervisionEndedOnThread = null;
			JavaAOPTestCaseSettings.supervisionEndMark = null;
			JavaAOPTestCaseSettings.phaseOpenedAt = -1;
			JavaAOPTestCaseSettings.closedPhases = new long[0];
			JavaAOPTestCaseSettings.openers = new Thread[0];
			JavaAOPTestCaseSettings.leftOverHosts = new Thread[0];
			JavaAOPTestCaseSettings.supervisionSuspended = false;
		}
	}

	/**
	 * Removes every allowance of the policy, for files, network, commands and
	 * threads. The caller holds {@link #SETTINGS_LOCK}.
	 */
	private static void clearAllowances() {
		JavaAOPTestCaseSettings.pathsAllowedToBeRead = null;
		JavaAOPTestCaseSettings.pathsAllowedToBeOverwritten = null;
		JavaAOPTestCaseSettings.pathsAllowedToBeCreated = null;
		JavaAOPTestCaseSettings.pathsAllowedToBeExecuted = null;
		JavaAOPTestCaseSettings.pathsAllowedToBeDeleted = null;
		JavaAOPTestCaseSettings.linkEntriesAllowedToBeOverwritten = null;
		JavaAOPTestCaseSettings.linkEntriesAllowedToBeCreated = null;
		JavaAOPTestCaseSettings.linkEntriesAllowedToBeDeleted = null;
		JavaAOPTestCaseSettings.hostsAllowedToBeConnectedTo = null;
		JavaAOPTestCaseSettings.portsAllowedToBeConnectedTo = null;
		JavaAOPTestCaseSettings.hostsAllowedToBeSentTo = null;
		JavaAOPTestCaseSettings.portsAllowedToBeSentTo = null;
		JavaAOPTestCaseSettings.hostsAllowedToBeReceivedFrom = null;
		JavaAOPTestCaseSettings.portsAllowedToBeReceivedFrom = null;
		JavaAOPTestCaseSettings.hostsAllowedToBeReached = null;
		JavaAOPTestCaseSettings.portsAllowedToBeReached = null;
		JavaAOPTestCaseSettings.portsAllowedToBeListenedOn = null;
		JavaAOPTestCaseSettings.sourcesAllowedToBeServed = null;
		JavaAOPTestCaseSettings.portsAllowedToBeServedOn = null;
		JavaAOPTestCaseSettings.commandsAllowedToBeExecuted = null;
		JavaAOPTestCaseSettings.argumentsAllowedToBePassed = null;
		JavaAOPTestCaseSettings.threadClassAllowedToBeCreated = null;
		JavaAOPTestCaseSettings.threadNumberAllowedToBeCreated = null;
	}
}

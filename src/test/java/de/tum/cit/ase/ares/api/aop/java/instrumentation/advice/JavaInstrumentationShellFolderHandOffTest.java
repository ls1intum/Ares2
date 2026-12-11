package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut.JavaInstrumentationPointcutDefinitions;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

/**
 * Checks which call stacks count as the JDK handing its own Windows
 * shell-folder task to its COM thread, or asking about a file for a checked
 * {@code FileSystemView} method. The stacks are built by hand, newest frame
 * first, so these tests run on every system; a frame "of the JVM" claims a
 * class the JVM loaded itself, any other frame claims this test class.
 */
class JavaInstrumentationShellFolderHandOffTest {

	/** A feature release whose shell-folder code was checked. */
	private static final int AUDITED_RELEASE = 21;

	/** The student class at the bottom of every stack. */
	private static final String STUDENT = "de.tum.cit.ase.ares.integration.student.Student";

	/** The JDK class whose checked methods the exemptions rely on. */
	private static final String FILE_SYSTEM_VIEW = "javax.swing.filechooser.FileSystemView";

	/** The JDK's Windows subclass of that class. */
	private static final String WINDOWS_FILE_SYSTEM_VIEW = "javax.swing.filechooser.WindowsFileSystemView";

	/**
	 * A hand-made stack frame.
	 *
	 * @param className      the frame's class, by its binary name
	 * @param methodName     the frame's method
	 * @param declaringClass the class whose loader the frame reports
	 */
	private record Frame(String className, String methodName, Class<?> declaringClass)
			implements StackWalker.StackFrame {

		/** {@inheritDoc} */
		@Override
		public String getClassName() {
			return className;
		}

		/** {@inheritDoc} */
		@Override
		public String getMethodName() {
			return methodName;
		}

		/** {@inheritDoc} */
		@Override
		public Class<?> getDeclaringClass() {
			return declaringClass;
		}

		/** {@inheritDoc} */
		@Override
		public int getByteCodeIndex() {
			return 0;
		}

		/** {@inheritDoc} */
		@Override
		public String getFileName() {
			return null;
		}

		/** {@inheritDoc} */
		@Override
		public int getLineNumber() {
			return -1;
		}

		/** {@inheritDoc} */
		@Override
		public boolean isNativeMethod() {
			return false;
		}

		/** {@inheritDoc} */
		@Override
		public StackTraceElement toStackTraceElement() {
			return new StackTraceElement(className, methodName, null, -1);
		}
	}

	/**
	 * Builds a frame of a class the JVM loaded itself.
	 *
	 * @param className  the class
	 * @param methodName the method
	 * @return the frame
	 */
	private static Frame jvm(String className, String methodName) {
		return new Frame(className, methodName, String.class);
	}

	/**
	 * Builds a frame of a class some other class loader loaded.
	 *
	 * @param className  the class
	 * @param methodName the method
	 * @return the frame
	 */
	private static Frame other(String className, String methodName) {
		return new Frame(className, methodName, JavaInstrumentationShellFolderHandOffTest.class);
	}

	/**
	 * The hand-off the Windows CI refused: Ares' check inside {@code submit},
	 * reached from {@code FileSystemView.getFiles}.
	 *
	 * @return the frames from Ares' check down to {@code ShellFolder.invoke}
	 */
	private static List<Frame> handOff() {
		return new ArrayList<>(List.of(jvm(
				"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox",
				"checkThreadSystemInteraction"), jvm("java.util.concurrent.AbstractExecutorService", "submit"),
				jvm("sun.awt.shell.Win32ShellFolderManager2$ComInvoker", "invoke"),
				jvm("sun.awt.shell.ShellFolder", "invoke")));
	}

	/**
	 * The frames from {@code createShellFolder} down to the student calling
	 * {@code getFiles}.
	 *
	 * @return those frames
	 */
	private static List<Frame> checkedEntry() {
		return List.of(jvm("sun.awt.shell.Win32ShellFolderManager2", "createShellFolder"),
				jvm("sun.awt.shell.ShellFolder", "getShellFolder"),
				jvm("javax.swing.filechooser.FileSystemView", "getShellFolder"),
				jvm("javax.swing.filechooser.FileSystemView", "getFiles"), other(STUDENT, "list"));
	}

	/**
	 * Joins pieces of a stack.
	 *
	 * @param pieces the pieces, newest first
	 * @return the whole stack
	 */
	@SafeVarargs
	private static List<Frame> stack(List<Frame>... pieces) {
		List<Frame> frames = new ArrayList<>();
		for (List<Frame> piece : pieces) {
			frames.addAll(piece);
		}
		return frames;
	}

	/**
	 * Asks the toolbox about a stack on a checked release.
	 *
	 * @param frames the stack, newest first
	 * @return its answer
	 */
	private static boolean isHandOff(List<Frame> frames) {
		return isHandOff(frames, AUDITED_RELEASE);
	}

	/**
	 * Asks the toolbox about a stack, by reflection, so the question also reaches a
	 * toolbox the JVM's own class loader holds.
	 *
	 * @param frames         the stack, newest first
	 * @param featureRelease the JDK release to claim
	 * @return its answer
	 */
	private static boolean isHandOff(List<Frame> frames, int featureRelease) {
		return AdviceSettings.<Boolean>call(JavaInstrumentationAdviceAbstractToolbox.class, "isJdkShellFolderHandOff",
				new Class<?>[] { Iterator.class, int.class }, new ArrayList<StackWalker.StackFrame>(frames).iterator(),
				featureRelease);
	}

	/** The stack the Windows CI refused passes. */
	@Test
	void theRefusedListingPasses() {
		assertTrue(isHandOff(
				stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry())));
	}

	/** The first hand-off, which also starts the COM thread, passes. */
	@Test
	void theFirstWorkerStartPasses() {
		List<Frame> frames = stack(
				List.of(jvm("java.lang.Thread", "start"), jvm("java.util.concurrent.ThreadPoolExecutor", "addWorker"),
						jvm("java.util.concurrent.ThreadPoolExecutor", "execute")),
				handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry());
		assertTrue(isHandOff(frames));
	}

	/** The thread factory call that builds the COM thread passes. */
	@Test
	void theComThreadFactoryPasses() {
		List<Frame> frames = stack(
				List.of(jvm("sun.awt.shell.Win32ShellFolderManager2$ComInvoker", "newThread"),
						jvm("java.util.concurrent.ThreadPoolExecutor$Worker", "<init>"),
						jvm("java.util.concurrent.ThreadPoolExecutor", "addWorker"),
						jvm("java.util.concurrent.ThreadPoolExecutor", "execute")),
				handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry());
		assertTrue(isHandOff(frames));
	}

	/** {@code getChild} as the first checked method passes on its own. */
	@Test
	void getChildAloneIsAnEntry() {
		assertTrue(isHandOff(stack(handOff(),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "hasAttribute"),
						jvm("javax.swing.filechooser.FileSystemView", "isFileSystem"),
						jvm("javax.swing.filechooser.FileSystemView", "getChild"), other(STUDENT, "child")))));
	}

	/** {@code isParent} as the first checked method passes on its own. */
	@Test
	void isParentAloneIsAnEntry() {
		assertTrue(isHandOff(stack(handOff(),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "pidlsEqual"),
						jvm("sun.awt.shell.Win32ShellFolder2", "equals"),
						jvm("javax.swing.filechooser.FileSystemView", "isParent"), other(STUDENT, "containsEntry")))));
	}

	/**
	 * A JDK 17 or 21 stack with {@code AccessController} in the hand-off passes.
	 */
	@Test
	void aPrivilegedHandOffPasses() {
		List<Frame> frames = stack(
				List.of(jvm("java.lang.Thread", "start"), jvm("java.security.AccessController", "doPrivileged")),
				handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry());
		assertTrue(isHandOff(frames));
	}

	/** Both {@code ShellFolder.invoke} overloads in a row pass. */
	@Test
	void bothInvokeOverloadsPass() {
		assertTrue(isHandOff(stack(handOff(),
				List.of(jvm("sun.awt.shell.ShellFolder", "invoke"),
						jvm("sun.awt.shell.Win32ShellFolder2", "hasAttribute"),
						jvm("sun.awt.shell.Win32ShellFolder2", "isHidden"),
						jvm("javax.swing.filechooser.FileSystemView", "isHiddenFile"),
						jvm("javax.swing.filechooser.FileSystemView", "getFiles"), other(STUDENT, "list")))));
	}

	/** A listing reached through {@code getChild} passes. */
	@Test
	void aListingForGetChildPasses() {
		assertTrue(isHandOff(stack(handOff(),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "listFiles"),
						jvm("javax.swing.filechooser.FileSystemView", "getFiles"),
						jvm("javax.swing.filechooser.FileSystemView", "getChild"),
						jvm("javax.swing.filechooser.WindowsFileSystemView", "getChild"), other(STUDENT, "child")))));
	}

	/** Student code above {@code ComInvoker.invoke} gets no pass. */
	@Test
	void studentCodeInTheHandOffIsRefused() {
		List<Frame> frames = stack(List.of(jvm("java.lang.Thread", "start"), other(STUDENT, "callback")), handOff(),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry());
		assertFalse(isHandOff(frames));
	}

	/**
	 * A student override between the shell folder and the checked entry gets no
	 * pass, as when a student's {@code isHiddenFile} makes a file object.
	 */
	@Test
	void studentCodeBetweenProducerAndEntryIsRefused() {
		assertFalse(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName"),
				jvm("sun.awt.shell.Win32ShellFolderManager2", "createShellFolder"),
				jvm("sun.awt.shell.ShellFolder", "getShellFolder"),
				jvm("javax.swing.filechooser.FileSystemView", "createFileObject"), other(STUDENT, "isHiddenFile")),
				checkedEntry())));
	}

	/** An unchecked {@code FileSystemView} method gets no pass. */
	@Test
	void anUncheckedEntryIsRefused() {
		assertFalse(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName"),
				jvm("sun.awt.shell.Win32ShellFolderManager2", "createShellFolder"),
				jvm("sun.awt.shell.ShellFolder", "getShellFolder"),
				jvm("javax.swing.filechooser.FileSystemView", "createFileObject"), other(STUDENT, "fileObject")))));
	}

	/** {@code createNewFolder} is not counted as a checked entry. */
	@Test
	void createNewFolderIsNoEntry() {
		assertFalse(isHandOff(stack(handOff(),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "hasAttribute"),
						jvm("javax.swing.filechooser.WindowsFileSystemView", "createNewFolder"),
						other(STUDENT, "newFolderIn")))));
	}

	/** A stack that ends after the producer gets no pass. */
	@Test
	void aStackWithoutEntryIsRefused() {
		assertFalse(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")))));
	}

	/** The sorting producers get no pass, even above a checked entry. */
	@Test
	void sortingProducersAreRefused() {
		List<Frame> sortProducers = List.of(jvm("sun.awt.shell.ShellFolder", "sort"),
				jvm("sun.awt.shell.ShellFolder", "sortChildren"),
				jvm("sun.awt.shell.Win32ShellFolder2", "sortChildren"),
				jvm("sun.awt.shell.Win32ShellFolder2$ColumnComparator", "compare"));
		for (Frame producer : sortProducers) {
			assertFalse(isHandOff(stack(handOff(), List.of(producer), checkedEntry())), producer.toString());
		}
	}

	/**
	 * The sorting route through a student's {@code BasicDirectoryModel} gets no
	 * pass.
	 */
	@Test
	void theDirectoryModelSortIsRefused() {
		assertFalse(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.ShellFolder", "sort"),
				jvm("javax.swing.plaf.basic.BasicDirectoryModel", "sort"), other(STUDENT, "sortThem")))));
	}

	/** An unlisted {@code Win32ShellFolder2} method gets no pass. */
	@Test
	void anUnlistedProducerIsRefused() {
		assertFalse(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "getExecutableType")),
				checkedEntry())));
	}

	/** Each section with the right name but another class loader gets no pass. */
	@Test
	void framesOfAnotherLoaderAreRefused() {
		List<List<Frame>> forged = List.of(
				stack(handOff().subList(0, 2),
						List.of(other("sun.awt.shell.Win32ShellFolderManager2$ComInvoker", "invoke"),
								jvm("sun.awt.shell.ShellFolder", "invoke"),
								jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")),
						checkedEntry()),
				stack(handOff().subList(0, 3),
						List.of(other("sun.awt.shell.ShellFolder", "invoke"),
								jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")),
						checkedEntry()),
				stack(handOff(), List.of(other("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry()),
				stack(handOff(),
						List.of(jvm("sun.awt.shell.Win32ShellFolder2", "listFiles"),
								other("javax.swing.filechooser.FileSystemView", "getFiles"), other(STUDENT, "list"))),
				stack(List.of(other("de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.Forged", "check")),
						handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")),
						checkedEntry()));
		for (List<Frame> frames : forged) {
			assertFalse(isHandOff(frames), frames.toString());
		}
	}

	/** A student's own executor, without the JDK's COM invoker, gets no pass. */
	@Test
	void aStudentSubmitIsRefused() {
		assertFalse(isHandOff(List.of(jvm("java.util.concurrent.AbstractExecutorService", "submit"),
				other(STUDENT, "submitTask"), jvm("javax.swing.filechooser.FileSystemView", "getFiles"))));
	}

	/**
	 * {@code ComInvoker.invoke} not reached through {@code ShellFolder.invoke} gets
	 * no pass.
	 */
	@Test
	void anInvokerWithoutForwarderIsRefused() {
		assertFalse(isHandOff(stack(handOff().subList(0, 3),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")), checkedEntry())));
	}

	/** A stack cut short after any section gets no pass. */
	@Test
	void aTruncatedStackIsRefused() {
		List<Frame> whole = stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")),
				checkedEntry());
		int entryIndex = whole.size() - 2;
		for (int length = 0; length <= entryIndex; length++) {
			assertFalse(isHandOff(whole.subList(0, length)), "cut after " + length + " frames");
		}
		assertTrue(isHandOff(whole.subList(0, entryIndex + 1)));
	}

	/** The pass is refused on a JDK release whose code was not checked. */
	@Test
	void anUncheckedReleaseIsRefused() {
		List<Frame> frames = stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName")),
				checkedEntry());
		assertTrue(isHandOff(frames, 17));
		assertTrue(isHandOff(frames, 25));
		assertFalse(isHandOff(frames, 22));
		assertFalse(isHandOff(frames, 26));
	}

	/**
	 * Every {@code FileSystemView} method Ares checks as a read or a question is an
	 * entry for the hand-off, so the two lists cannot drift apart.
	 */
	@Test
	void everyCheckedFileSystemViewMethodIsAnEntry() {
		List<String> checked = Stream
				.of(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_READ_FILES,
						JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_INSPECT_FILES)
				.map((Map<String, List<String>> methods) -> methods.get(FILE_SYSTEM_VIEW)).flatMap(List::stream)
				.toList();
		assertFalse(checked.isEmpty());
		for (String method : checked) {
			assertTrue(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "parseDisplayName"),
					jvm(FILE_SYSTEM_VIEW, method), other(STUDENT, method)))), method);
		}
	}

	/**
	 * The Ares advice frames on top of a question about a file.
	 *
	 * @return those frames
	 */
	private static List<Frame> inspectionAdvice() {
		return List.of(
				jvm("de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox",
						"isCheckedFileSystemViewAskingWithoutStudentCode"),
				jvm("de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox",
						"checkInspection"));
	}

	/**
	 * Asks the toolbox whether a stack is the JDK asking about a file for a checked
	 * {@code FileSystemView} method.
	 *
	 * @param frames the stack, newest first
	 * @return its answer
	 */
	private static boolean isAsking(List<Frame> frames) {
		return AdviceSettings.<Boolean>call(JavaInstrumentationAdviceAbstractToolbox.class,
				"isCheckedFileSystemViewAsking", new Class<?>[] { Iterator.class },
				new ArrayList<StackWalker.StackFrame>(frames).iterator());
	}

	/**
	 * The desktop question the Windows CI refused while a permitted folder was
	 * listed passes.
	 */
	@Test
	void theJdkDesktopQuestionPasses() {
		assertTrue(isAsking(stack(inspectionAdvice(),
				List.of(jvm("sun.awt.shell.Win32ShellFolder2", "isDirectory"),
						jvm("sun.awt.shell.Win32ShellFolderManager2", "createShellFolderFromRelativePIDL")),
				checkedEntry())));
	}

	/** A checked method's own question gets no pass. */
	@Test
	void aCheckedMethodDoesNotExemptItself() {
		assertFalse(
				isAsking(stack(inspectionAdvice(), List.of(jvm(FILE_SYSTEM_VIEW, "isLink"), other(STUDENT, "link")))));
	}

	/**
	 * A question inside a checked override of the JDK's Windows view passes, since
	 * the override already checked the file.
	 */
	@Test
	void aQuestionInsideACheckedWindowsOverridePasses() {
		assertTrue(isAsking(stack(inspectionAdvice(), List.of(jvm(FILE_SYSTEM_VIEW, "isComputerNode"),
				jvm(WINDOWS_FILE_SYSTEM_VIEW, "isTraversable"), other(STUDENT, "traversable")))));
	}

	/** A question inside a student's own override gets no pass. */
	@Test
	void aQuestionInsideAStudentOverrideIsRefused() {
		assertFalse(isAsking(stack(inspectionAdvice(), List.of(jvm(FILE_SYSTEM_VIEW, "isComputerNode"),
				other(STUDENT + "View", "isTraversable"), other(STUDENT, "traversable")))));
	}

	/**
	 * The routes of the display name, the type description and the icon, as the JDK
	 * takes them on Windows, pass.
	 */
	@Test
	void theDisplayTypeAndIconRoutesPass() {
		assertTrue(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "getDisplayName"),
				jvm(FILE_SYSTEM_VIEW, "getSystemDisplayName"), other(STUDENT, "name")))));
		assertTrue(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "getFolderType"),
				jvm(WINDOWS_FILE_SYSTEM_VIEW, "getSystemTypeDescription"), other(STUDENT, "type")))));
		assertTrue(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "getIcon"),
				jvm(FILE_SYSTEM_VIEW, "getSystemIcon"), other(STUDENT, "icon")))));
	}

	/** A method of the Windows view outside the checked list gets no pass. */
	@Test
	void anUncheckedWindowsViewMethodIsRefused() {
		assertFalse(isHandOff(stack(handOff(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "getFileSystemPath"),
				jvm(WINDOWS_FILE_SYSTEM_VIEW, "getHomeDirectory"), other(STUDENT, "home")))));
	}

	/** Student code between the question and the checked method gets no pass. */
	@Test
	void studentCodeBelowTheQuestionIsRefused() {
		assertFalse(isAsking(stack(inspectionAdvice(), List.of(jvm("java.io.File", "isDirectory"),
				other(STUDENT, "isDirectory"), jvm(FILE_SYSTEM_VIEW, "getFiles"), other(STUDENT, "list")))));
	}

	/** Frames with the right names but another class loader get no pass. */
	@Test
	void questionFramesOfAnotherLoaderAreRefused() {
		List<List<Frame>> forged = List.of(stack(List.of(other(
				"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox",
				"checkInspection")), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "isDirectory")), checkedEntry()),
				stack(inspectionAdvice(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "isDirectory"),
						other(FILE_SYSTEM_VIEW, "getFiles"), other(STUDENT, "list"))));
		for (List<Frame> frames : forged) {
			assertFalse(isAsking(frames), frames.toString());
		}
	}

	/** A question with no checked method below it gets no pass. */
	@Test
	void aQuestionWithoutEntryIsRefused() {
		assertFalse(isAsking(stack(inspectionAdvice(), List.of(jvm("sun.awt.shell.Win32ShellFolder2", "isDirectory"),
				jvm(FILE_SYSTEM_VIEW, "createFileObject"), other(STUDENT, "fileObject")))));
		assertFalse(isAsking(inspectionAdvice()));
	}
}

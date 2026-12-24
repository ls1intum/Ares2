package de.tum.cit.ase.ares.api.internal;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.PlatformManagedObject;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lists the virtual threads that are alive. No thread group and no management
 * method holds them, only the thread dump Java 21 and later write to a file.
 * Ares compiles for Java 17, so it calls the dump by reflection.
 */
final class VirtualThreads {

	/** The class of the threads that run virtual threads. */
	private static final String CARRIER_THREAD = "jdk.internal.misc.CarrierThread"; //$NON-NLS-1$

	/**
	 * The class of threads the JDK starts for itself, and for a {@code Cleaner}.
	 */
	private static final String SYSTEM_THREAD = "jdk.internal.misc.InnocuousThread"; //$NON-NLS-1$

	/** The class of virtual threads, whose code the thread that wakes them runs. */
	private static final String VIRTUAL_THREAD = "java.lang.VirtualThread"; //$NON-NLS-1$

	/** The name of the threads that wake virtual threads. */
	private static final String UNPARKER_THREAD = "VirtualThread-unparker"; //$NON-NLS-1$

	/** The first Java version that can have virtual threads, as a preview. */
	private static final int FIRST_JAVA_WITH_THEM = 19;

	/**
	 * A thread's number in the dump. A quotation mark in a name is escaped there,
	 * so no name looks like this.
	 */
	private static final Pattern NUMBER = Pattern.compile("\"tid\": \"?(\\d+)"); //$NON-NLS-1$

	/** The bean that writes the dump, or {@code null} if this JDK has none. */
	private static final Object DUMPER;

	/** Its method that writes the dump, or {@code null} as above. */
	private static final Method DUMP;

	/** The format to ask for, or {@code null} as above. */
	private static final Object JSON;

	static {
		Object dumper = null;
		Method dump = null;
		Object json = null;
		try {
			Class<? extends PlatformManagedObject> bean = Class.forName("com.sun.management.HotSpotDiagnosticMXBean") //$NON-NLS-1$
					.asSubclass(PlatformManagedObject.class);
			Class<?> format = Class.forName(bean.getName() + "$ThreadDumpFormat"); //$NON-NLS-1$
			String tracked = System.getProperty("jdk.trackAllThreads", ""); //$NON-NLS-1$ //$NON-NLS-2$
			if (tracked.isEmpty() || Boolean.parseBoolean(tracked)) {
				json = format.getField("JSON").get(null); //$NON-NLS-1$
				dump = bean.getMethod("dumpThreads", String.class, format); //$NON-NLS-1$
				dumper = ManagementFactory.getPlatformMXBean(bean);
			}
		} catch (@SuppressWarnings("unused") ReflectiveOperationException olderJava) {
			dumper = null;
		}
		DUMPER = dumper;
		DUMP = dump;
		JSON = json;
	}

	/** Not to be created. */
	private VirtualThreads() {
	}

	/**
	 * Tells whether this Java version can have virtual threads.
	 *
	 * @return whether it can
	 */
	static boolean exist() {
		return Runtime.version().feature() >= FIRST_JAVA_WITH_THEM;
	}

	/**
	 * Tells whether a thread is one the JDK runs virtual threads on.
	 *
	 * @param thread the thread
	 * @return whether it is one
	 */
	static boolean isCarrier(Thread thread) {
		return CARRIER_THREAD.equals(thread.getClass().getName());
	}

	/**
	 * Tells whether a thread belongs to the JDK's own work for virtual threads: it
	 * carries them, or it waits in native code for one it can wake. The JDK starts
	 * both with the first virtual thread, and they stay when that one has ended.
	 *
	 * @param thread the thread
	 * @return whether it is one
	 */
	static boolean isServiceThread(Thread thread) {
		return isCarrier(thread) || SYSTEM_THREAD.equals(thread.getClass().getName())
				&& Arrays.stream(thread.getStackTrace()).anyMatch(frame -> VIRTUAL_THREAD.equals(frame.getClassName()));
	}

	/**
	 * Tells whether a thread shows that virtual threads were in use lately. A name
	 * chosen by code of a test only makes Ares look more closely.
	 *
	 * @param thread the thread
	 * @return whether it carries or wakes virtual threads
	 */
	static boolean areServedBy(Thread thread) {
		return isCarrier(thread) || thread.getName().startsWith(UNPARKER_THREAD);
	}

	/**
	 * Lists the numbers of all threads alive now, virtual and other ones. Ares
	 * refuses itself the file when supervised code called it.
	 *
	 * @return the numbers, or empty if this JVM cannot tell
	 */
	static Optional<Set<Long>> numbersOfAllThreads() {
		if (DUMPER == null) {
			return Optional.empty();
		}
		try {
			Path folder = Files.createTempDirectory("ares-threads"); //$NON-NLS-1$
			Path file = folder.resolve("threads.json").toAbsolutePath(); //$NON-NLS-1$
			try {
				DUMP.invoke(DUMPER, file.toString(), JSON);
				Set<Long> numbers = new HashSet<>();
				Matcher matcher = NUMBER.matcher(Files.readString(file, StandardCharsets.UTF_8));
				while (matcher.find()) {
					numbers.add(Long.valueOf(matcher.group(1)));
				}
				return Optional.of(numbers);
			} finally {
				Files.deleteIfExists(file);
				Files.deleteIfExists(folder);
			}
		} catch (@SuppressWarnings("unused") IOException | ReflectiveOperationException
				| SecurityException unreadable) {
			return Optional.empty();
		}
	}
}

package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Checks the extension that measures how long a test takes: it stores the start
 * time and only logs the duration.
 */
class BenchmarkExtensionTest {

	/** The key under which the start time is stored. */
	private static final String START_TIME = "start_time";

	/** Before the test, the start time is stored in the shared store. */
	@Test
	void startTimeIsStored() {
		ExtensionContext.Store store = mock(ExtensionContext.Store.class);
		ExtensionContext context = contextWith(store);

		new BenchmarkExtension().beforeTestExecution(context);

		verify(store).put(eq(START_TIME), anyLong());
	}

	/** After the test, a stored start time is read without failing. */
	@Test
	void durationIsMeasuredFromTheStoredStart() {
		ExtensionContext.Store store = mock(ExtensionContext.Store.class);
		when(store.get(START_TIME, Long.class)).thenReturn(System.nanoTime());
		ExtensionContext context = contextWith(store);

		assertDoesNotThrow(() -> new BenchmarkExtension().afterTestExecution(context));

		verify(store).get(START_TIME, Long.class);
	}

	/** Without a stored start time there is nothing to measure. */
	@Test
	void withoutStartTimeNothingIsMeasured() {
		ExtensionContext.Store store = mock(ExtensionContext.Store.class);
		ExtensionContext context = contextWith(store);

		assertDoesNotThrow(() -> new BenchmarkExtension().afterTestExecution(context));

		verify(store).get(START_TIME, Long.class);
	}

	/**
	 * Builds a context whose shared store is the given one.
	 *
	 * @param store the store
	 * @return the context
	 */
	private static ExtensionContext contextWith(ExtensionContext.Store store) {
		ExtensionContext context = mock(ExtensionContext.class);
		when(context.getStore(ExtensionContext.Namespace.GLOBAL)).thenReturn(store);
		when(context.getDisplayName()).thenReturn("measured test");
		return context;
	}

	/**
	 * The logged duration is the time since the stored start, in whole
	 * milliseconds: a start three seconds back gives at least three thousand, and
	 * no more than the time that had passed when the call returned.
	 *
	 * @throws IOException if the extension fails
	 */
	@Test
	void durationIsLoggedInMillisecondsSinceTheStoredStart() throws IOException {
		long start = System.nanoTime() - 3_000_000_000L;
		ExtensionContext.Store store = mock(ExtensionContext.Store.class);
		when(store.get(START_TIME, Long.class)).thenReturn(start);
		Logger logger = (Logger) LoggerFactory.getLogger(BenchmarkExtension.class);
		Level previousLevel = logger.getLevel();
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		logger.setLevel(Level.INFO);
		long before;
		long after;
		try {
			before = System.nanoTime();
			new BenchmarkExtension().afterTestExecution(contextWith(store));
			after = System.nanoTime();
		} finally {
			logger.setLevel(previousLevel);
			logger.detachAppender(appender);
		}

		List<ILoggingEvent> events = appender.list;
		assertEquals(1, events.size());
		assertEquals("measured test", events.get(0).getArgumentArray()[0]);
		long duration = (Long) events.get(0).getArgumentArray()[1];
		assertTrue(duration >= (before - start) / 1_000_000 && duration <= (after - start) / 1_000_000,
				"duration was " + duration + " ms");
	}
}

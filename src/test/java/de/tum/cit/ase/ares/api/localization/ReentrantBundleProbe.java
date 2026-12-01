package de.tum.cit.ase.ares.api.localization;

import java.util.ArrayList;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;

/**
 * A message text file for a made-up language that, while it is being loaded,
 * asks for a message text itself. That is what happens in a real run when a
 * check fires during loading. The file itself is the class {@code messages_qaa}
 * below, named the way the Java text file lookup expects.
 */
public final class ReentrantBundleProbe {

	/** The made-up language, from the range reserved for private use. */
	public static final Locale LANGUAGE = Locale.forLanguageTag("qaa");

	/** The message key the file asks for while it loads. */
	public static final String KEY = "security.common.not.null";

	/** The texts the file got back while it loaded, in order. */
	private static final List<String> ANSWERS = new ArrayList<>();

	/** Prevents creating instances of this holder. */
	private ReentrantBundleProbe() {
	}

	/**
	 * Lists the texts the file got back while it loaded, and forgets them.
	 *
	 * @return the texts, in order
	 */
	public static synchronized List<String> takeAnswers() {
		List<String> answers = List.copyOf(ANSWERS);
		ANSWERS.clear();
		return answers;
	}

	/**
	 * Records one text the file got back.
	 *
	 * @param answer the text
	 */
	static synchronized void record(String answer) {
		ANSWERS.add(answer);
	}
}

/**
 * The message text file of the made-up language. It holds no texts of its own,
 * so every text comes from the default file.
 */
final class messages_qaa extends ListResourceBundle {

	/**
	 * Asks for a message text while the text file lookup is still loading this one.
	 */
	public messages_qaa() {
		ReentrantBundleProbe.record(Messages.localized(ReentrantBundleProbe.KEY, "a", "b"));
	}

	/** {@inheritDoc} */
	@Override
	protected Object[][] getContents() {
		return new Object[0][];
	}
}

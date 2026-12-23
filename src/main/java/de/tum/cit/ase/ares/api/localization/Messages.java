package de.tum.cit.ase.ares.api.localization;

import java.util.*;
import java.util.Locale.Category;

import org.opentest4j.AssertionFailedError;

import de.tum.cit.ase.ares.api.util.LruCache;

public final class Messages {

	private static final String BUNDLE_NAME = "de.tum.cit.ase.ares.api.localization.messages"; //$NON-NLS-1$

	private static final Map<Locale, ResourceBundle> RESOURCE_BUNDLE_CACHE = Collections
			.synchronizedMap(new LruCache<>(100));
	private static final ThreadLocal<Boolean> LOADING_BUNDLE = ThreadLocal.withInitial(() -> Boolean.FALSE);
	private static final ResourceBundle REENTRANT_FALLBACK = new ResourceBundle() {
		@Override
		protected Object handleGetObject(String key) {
			return '!' + key + '!';
		}

		@Override
		public Enumeration<String> getKeys() {
			return Collections.emptyEnumeration();
		}
	};

	private Messages() {
	}

	public static String localized(String key, Object... args) {
		try {
			String localizedText = getBundleForCurrentLocale().getString(key);
			if (args.length == 0) {
				return localizedText;
			}
			return String.format(localizedText, args);
		} catch (@SuppressWarnings("unused") MissingResourceException e) {
			return '!' + key + '!';
		}
	}

	public static AssertionFailedError localizedFailure(String key, Object... args) {
		return new AssertionFailedError(localized(key, args));
	}

	public static AssertionFailedError localizedFailure(Throwable cause, String key, Object... args) {
		return new AssertionFailedError(localized(key, args), cause);
	}

	private static ResourceBundle getBundleForCurrentLocale() {
		Locale locale = Locale.getDefault(Category.DISPLAY);
		if (LOADING_BUNDLE.get()) {
			return REENTRANT_FALLBACK;
		}
		synchronized (RESOURCE_BUNDLE_CACHE) {
			ResourceBundle cached = RESOURCE_BUNDLE_CACHE.get(locale);
			if (cached != null) {
				return cached;
			}
			LOADING_BUNDLE.set(Boolean.TRUE);
			try {
				ResourceBundle loaded = loadBundleForLocale(locale);
				RESOURCE_BUNDLE_CACHE.put(locale, loaded);
				return loaded;
			} finally {
				LOADING_BUNDLE.remove();
			}
		}
	}

	/**
	 * Loads the message catalogue for a display language. A language without a
	 * catalogue of its own, English included, gets the base catalogue rather than
	 * the computer's default language, so the display language alone decides. It
	 * avoids a custom lookup control, which Java refuses inside a named module.
	 *
	 * @param locale the display language
	 * @return the catalogue for that language
	 */
	private static ResourceBundle loadBundleForLocale(Locale locale) {
		ResourceBundle bundle = ResourceBundle.getBundle(BUNDLE_NAME, locale);
		if (bundle.getLocale().getLanguage().equals(locale.getLanguage())) {
			return bundle;
		}
		return ResourceBundle.getBundle(BUNDLE_NAME, Locale.ROOT);
	}

	public static void init() {
		getBundleForCurrentLocale();
	}
}

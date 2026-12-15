package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset.OpenedCategory;

/**
 * Checks what each preset constant states about itself: its file, the kinds of
 * access it opens, and its description in both languages.
 */
class SecurityPolicyPresetTest {

	private static final String BUNDLE = "de.tum.cit.ase.ares.api.localization.messages";

	/**
	 * Loads one language's messages without falling back to the machine's own
	 * language, so English stays English on a German machine.
	 */
	private static ResourceBundle bundle(Locale locale) {
		return ResourceBundle.getBundle(BUNDLE, locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
	}

	@ParameterizedTest
	@EnumSource(SecurityPolicyPreset.class)
	void everyPresetHasADescriptionInEnglishAndGerman(SecurityPolicyPreset preset) {
		for (Locale locale : new Locale[] { Locale.ENGLISH, Locale.GERMAN }) {
			ResourceBundle bundle = bundle(locale);
			assertThat(bundle.containsKey(preset.descriptionKey())).as(preset + " in " + locale).isTrue();
			assertThat(bundle.getString(preset.descriptionKey())).isNotBlank();
		}
	}

	@Test
	void theEnglishAndGermanDescriptionsDiffer() {
		ResourceBundle english = bundle(Locale.ENGLISH);
		ResourceBundle german = bundle(Locale.GERMAN);
		for (SecurityPolicyPreset preset : SecurityPolicyPreset.values()) {
			assertThat(german.getString(preset.descriptionKey())).as(preset.name())
					.isNotEqualTo(english.getString(preset.descriptionKey()));
		}
	}

	@Test
	void everyPresetNamesItsOwnFile() {
		assertThat(SecurityPolicyPreset.MOCKITO.resourceFileName()).isEqualTo("mockito.yaml");
		assertThat(Arrays.stream(SecurityPolicyPreset.values()).map(SecurityPolicyPreset::resourceFileName).distinct())
				.hasSize(SecurityPolicyPreset.values().length);
	}

	@Test
	void onlyTheConcurrencyPresetOpensACategory() {
		assertThat(SecurityPolicyPreset.THREAD_BASED_CONCURRENCY.openedCategories())
				.containsExactly(OpenedCategory.THREAD_CREATIONS);
		assertThat(Arrays.stream(SecurityPolicyPreset.values())
				.filter(preset -> preset != SecurityPolicyPreset.THREAD_BASED_CONCURRENCY))
						.allMatch(preset -> preset.openedCategories().isEmpty());
	}

	@Test
	void theDescriptionKeyFollowsTheConstantName() {
		assertThat(SecurityPolicyPreset.APACHE_COMMONS.descriptionKey())
				.isEqualTo("security.policy.preset.description.apache_commons");
	}
}

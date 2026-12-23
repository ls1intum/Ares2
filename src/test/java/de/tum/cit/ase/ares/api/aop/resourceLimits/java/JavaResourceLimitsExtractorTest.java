package de.tum.cit.ase.ares.api.aop.resourceLimits.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceLimitsPermission;

/**
 * Checks how the resource limits of a security policy are read: the tightest
 * timeout wins, an empty policy gets the restrictive default timeout, and a
 * malformed list is refused when the timeout is asked for.
 */
class JavaResourceLimitsExtractorTest {

	/** A limit looser than the restrictive default. */
	private static final ResourceLimitsPermission LOOSE = new ResourceLimitsPermission(8000);

	/** The tightest limit used here, tighter than the restrictive default. */
	private static final ResourceLimitsPermission TIGHT = new ResourceLimitsPermission(500);

	/** A limit between the other two. */
	private static final ResourceLimitsPermission MIDDLE = new ResourceLimitsPermission(2000);

	/**
	 * Creates an extractor over a fixed list.
	 *
	 * @param entries the list the policy supplies, or null
	 * @return the extractor
	 */
	private static JavaResourceLimitsExtractor over(List<?> entries) {
		return new JavaResourceLimitsExtractor(() -> entries);
	}

	/** Of several timeouts, the smallest is the one that applies. */
	@Test
	void tightestTimeoutIsTheSmallest() {
		assertThat(over(List.of(LOOSE, TIGHT, MIDDLE)).getTightestTimeout()).isEqualTo(500L);
	}

	/** A single timeout looser than the default is kept, not cut to the default. */
	@Test
	void singleLooseTimeoutIsKept() {
		assertThat(over(List.of(LOOSE)).getTightestTimeout()).isEqualTo(8000L);
	}

	/** A policy without resource limits gets the restrictive default timeout. */
	@Test
	void emptyPolicyGetsTheRestrictiveTimeout() {
		assertThat(over(List.of()).getTightestTimeout())
				.isEqualTo(ResourceLimitsPermission.createRestrictive().timeout());
	}

	/** A missing list is refused rather than read as "no limits". */
	@Test
	void missingListIsRefused() {
		assertThatThrownBy(() -> over(null).getTightestTimeout()).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.resource.limits.permission.null.list"));
	}

	/** A missing entry in the list is refused. */
	@Test
	void missingEntryIsRefused() {
		assertThatThrownBy(() -> over(Arrays.asList(LOOSE, null)).getTightestTimeout())
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.resource.limits.permission.null.entry"));
	}

	/** An entry of another type is refused, naming that type. */
	@Test
	void entryOfAnotherTypeIsRefused() {
		assertThatThrownBy(() -> over(List.of(LOOSE, "not a limit")).getTightestTimeout())
				.isInstanceOf(SecurityException.class).hasMessage(
						Messages.localized("security.resource.limits.permission.invalid.type", String.class.getName()));
	}

	/**
	 * Collecting the limits keeps the smallest value per limit. Unlike the timeout
	 * lookup, it currently skips entries that are not resource limits instead of
	 * refusing them.
	 */
	@Test
	void collectedLimitsKeepTheSmallestValue() {
		Map<String, Long> limits = over(List.of(LOOSE, "not a limit", TIGHT, MIDDLE)).collectResourceLimits();
		assertThat(limits).containsExactly(Map.entry("timeout", 500L));
	}

	/** Collecting from an empty list currently gives no limits. */
	@Test
	void collectingFromAnEmptyListGivesNoLimits() {
		assertThat(over(List.of()).collectResourceLimits()).isEmpty();
	}
}

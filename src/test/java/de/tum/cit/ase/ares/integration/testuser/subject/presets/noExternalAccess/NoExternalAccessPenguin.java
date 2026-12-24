package de.tum.cit.ase.ares.integration.testuser.subject.presets.noExternalAccess;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Student code for the NO_EXTERNAL_ACCESS preset. */
public final class NoExternalAccessPenguin {

	/** Not instantiable. */
	private NoExternalAccessPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		List<String> parts = new ArrayList<>();
		parts.add(LocalDate.of(2026, 12, 15).toString());
		parts.add(NumberFormat.getInstance(Locale.ROOT).format(new BigDecimal("1.5")));
		parts.add(new String("x".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
		return String.join(",", parts);
	}
}

package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

/**
 * A receiver whose fields are declared against the alphabetical order of their
 * names. The checks must read fields in name order, since Java promises no
 * order for the declared fields, so this receiver shows which order a check
 * really uses.
 */
public final class NameOrderFixture {

	/** A static field, listed among the fields but never read as a value. */
	static final Object MIKE = "mike";

	/** Declared before {@link #alpha}, but last by name. */
	private final Object zulu;

	/** Declared after {@link #zulu}, but first by name. */
	private final Object alpha;

	/**
	 * Creates the receiver.
	 *
	 * @param zulu  the value of the field declared first
	 * @param alpha the value of the field declared last
	 */
	public NameOrderFixture(Object zulu, Object alpha) {
		this.zulu = zulu;
		this.alpha = alpha;
	}

	/**
	 * Gives both instance values, so that neither field counts as unused.
	 *
	 * @return the values of zulu and alpha
	 */
	public List<Object> values() {
		return Arrays.asList(zulu, alpha);
	}

	/**
	 * Gives the place of a field among the declared fields of a class sorted by
	 * name, worked out without the code under test.
	 *
	 * @param type the class
	 * @param name the field's name
	 * @return its place, counting from zero
	 */
	public static int placeByName(Class<?> type, String name) {
		return Arrays.stream(type.getDeclaredFields()).map(Field::getName).sorted().toList().indexOf(name);
	}

	/**
	 * Requires a field lookup to count in name order: for this class, and for the
	 * two JDK fields the checks look up, the command of a process builder and the
	 * path of a file.
	 *
	 * @param owner the class holding the lookup
	 */
	public static void assertLookupCountsInNameOrder(Class<?> owner) {
		Class<?>[] lookup = new Class<?>[] { Class.class, String.class };
		assertThat((Integer) AdviceSettings.call(owner, "findFieldIndex", lookup, NameOrderFixture.class, "alpha"))
				.isEqualTo(placeByName(NameOrderFixture.class, "alpha")).isEqualTo(1);
		assertThat((Integer) AdviceSettings.call(owner, "findFieldIndex", lookup, ProcessBuilder.class, "command"))
				.isEqualTo(placeByName(ProcessBuilder.class, "command"));
		assertThat((Integer) AdviceSettings.call(owner, "findFieldIndex", lookup, File.class, "path"))
				.isEqualTo(placeByName(File.class, "path"));
	}
}

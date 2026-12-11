package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.nio.file.OpenOption;
import java.nio.file.StandardOpenOption;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.List;

/**
 * An option set the supervised code wrote itself that shows other options after
 * the first look: first {@code WRITE} and {@code CREATE_NEW}, then
 * {@code WRITE}, {@code CREATE} and {@code TRUNCATE_EXISTING}.
 */
public final class ChangingOptionSet extends AbstractSet<OpenOption> {

	/**
	 * The options shown by the first look.
	 */
	private static final List<OpenOption> FIRST = List.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW);

	/**
	 * The options shown by every later look.
	 */
	private static final List<OpenOption> LATER = List.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE,
			StandardOpenOption.TRUNCATE_EXISTING);

	/**
	 * Whether the set was looked at already.
	 */
	private boolean seen;

	/**
	 * Returns the options of this look.
	 *
	 * @return the options
	 */
	@Override
	public Iterator<OpenOption> iterator() {
		List<OpenOption> options = seen ? LATER : FIRST;
		seen = true;
		return options.iterator();
	}

	/**
	 * Returns the number of options of a later look, without looking.
	 *
	 * @return the number
	 */
	@Override
	public int size() {
		return LATER.size();
	}
}

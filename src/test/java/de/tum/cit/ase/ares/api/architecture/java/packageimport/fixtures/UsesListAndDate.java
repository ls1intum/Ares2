package de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures;

import java.util.Date;
import java.util.List;

/**
 * Fixture using {@code List} and {@code Date}, and nothing else of its package.
 */
public class UsesListAndDate {

	/** A field holding arrays of the list. */
	private List<Date>[][] grid;

	/**
	 * Reads the first date.
	 *
	 * @param dates the dates
	 * @return the first one's time
	 */
	public long first(List<Date> dates) {
		grid = null;
		return dates.get(0).getTime() + (grid == null ? 0 : 1);
	}
}

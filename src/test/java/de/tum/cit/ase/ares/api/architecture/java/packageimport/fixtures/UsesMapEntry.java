package de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures;

import java.util.Map;

/** Fixture using a class nested in {@code Map}, without the map itself. */
public class UsesMapEntry {

	/**
	 * Reads a key.
	 *
	 * @param entry the entry
	 * @return its key
	 */
	public Object key(Map.Entry<?, ?> entry) {
		return entry.getKey();
	}
}

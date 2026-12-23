package de.tum.cit.ase.ares.integration.testuser.subject.presets.javafx;

import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/** Student code for the JAVAFX preset. */
public final class JavafxPenguin {

	/** Not instantiable. */
	private JavafxPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static int use() throws Exception {
		SimpleIntegerProperty property = new SimpleIntegerProperty(2);
		ObservableList<Integer> list = FXCollections.observableArrayList(1, 2, 3);
		return property.get() + list.size();
	}
}

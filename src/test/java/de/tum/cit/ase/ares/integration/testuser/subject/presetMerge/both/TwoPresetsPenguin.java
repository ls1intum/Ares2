package de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.both;

import java.util.ArrayList;
import java.util.List;

import javax.swing.DefaultListModel;

/** Uses a package of NO_EXTERNAL_ACCESS and one of SWING. */
public final class TwoPresetsPenguin {

	/** Not instantiable. */
	private TwoPresetsPenguin() {
	}

	/**
	 * Uses one package from each of two presets.
	 *
	 * @return how many elements both hold.
	 */
	public static int useBoth() {
		List<String> list = new ArrayList<>();
		list.add("everyday");
		DefaultListModel<String> model = new DefaultListModel<>();
		model.addElement("swing");
		return list.size() + model.size();
	}
}

package de.tum.cit.ase.ares.integration.testuser.subject.presets.swing;

import javax.swing.DefaultListModel;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;

/** Student code for the SWING preset. */
public final class SwingPenguin {

	/** Not instantiable. */
	private SwingPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static int use() throws Exception {
		DefaultListModel<String> model = new DefaultListModel<>();
		model.addListDataListener(new ListDataListener() {
			/** Does nothing on purpose: only registering the listener matters. */
			@Override
			public void intervalAdded(ListDataEvent event) {
			}

			/** Does nothing on purpose: only registering the listener matters. */
			@Override
			public void intervalRemoved(ListDataEvent event) {
			}

			/** Does nothing on purpose: only registering the listener matters. */
			@Override
			public void contentsChanged(ListDataEvent event) {
			}
		});
		model.addElement("observer");
		return model.size();
	}
}

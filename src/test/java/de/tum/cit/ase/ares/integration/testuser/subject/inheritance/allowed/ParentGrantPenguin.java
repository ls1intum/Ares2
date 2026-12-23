package de.tum.cit.ase.ares.integration.testuser.subject.inheritance.allowed;

import java.util.ArrayList;
import java.util.List;

/** Uses a package only the parent policy file grants. */
public final class ParentGrantPenguin {

	/** Not instantiable. */
	private ParentGrantPenguin() {
	}

	/**
	 * Uses a package only the parent policy grants.
	 *
	 * @return the list's size.
	 */
	public static int useList() {
		List<String> list = new ArrayList<>();
		list.add("parent");
		return list.size();
	}
}

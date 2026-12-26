package de.tum.cit.ase.ares.integration.testuser.subject.presets.libgdx;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;

/** Student code for the LIBGDX preset. */
public final class LibgdxPenguin {

	/** Not instantiable. */
	private LibgdxPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static float use() throws Exception {
		Vector2 vector = new Vector2(3, 4);
		return vector.len() + MathUtils.clamp(5f, 0f, 1f);
	}
}

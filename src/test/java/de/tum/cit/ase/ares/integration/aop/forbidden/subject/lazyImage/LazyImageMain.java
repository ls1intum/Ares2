package de.tum.cit.ase.ares.integration.aop.forbidden.subject.lazyImage;

import javax.swing.UIDefaults;

/**
 * Student code that lets the JDK create an object by the name of its class.
 */
public final class LazyImageMain {

	/** Not instantiable, as it only holds the student's call. */
	private LazyImageMain() {
	}

	/**
	 * Lets the JDK create an icon.
	 *
	 * @return the icon
	 */
	public static Object createIcon() {
		return new UIDefaults.ProxyLazyValue("javax.swing.ImageIcon", new Object[] { new byte[0] }).createValue(null);
	}
}

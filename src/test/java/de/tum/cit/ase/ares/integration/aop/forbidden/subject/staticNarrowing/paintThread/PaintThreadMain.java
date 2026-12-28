package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.paintThread;

import java.awt.Graphics;

import javax.swing.JPanel;

/**
 * Supervised code whose panel starts a thread while it is painted.
 */
public final class PaintThreadMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private PaintThreadMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/** A panel that starts a thread. */
	static final class Canvas extends JPanel {

		/** The version Swing components carry. */
		private static final long serialVersionUID = 1L;

		/** Paints the panel and starts a thread that does nothing. */
		@Override
		public void paint(Graphics graphics) {
			super.paint(graphics);
			new Thread(() -> {
			}).start();
		}
	}

	/**
	 * Names the panel's class without creating a panel.
	 *
	 * @return the simple class name
	 */
	public static String describe() {
		return Canvas.class.getSimpleName();
	}
}

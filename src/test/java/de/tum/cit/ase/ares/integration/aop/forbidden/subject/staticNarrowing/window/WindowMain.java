package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.window;

import java.awt.Graphics;

import javax.swing.JFrame;
import javax.swing.JPanel;

/**
 * Supervised code with a panel that paints itself and a window that only closes
 * itself. No window is ever created, so the test needs no screen.
 */
public final class WindowMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private WindowMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/** A panel that lets Swing paint it before it draws a line. */
	static final class Canvas extends JPanel {

		/** The version Swing components carry. */
		private static final long serialVersionUID = 1L;

		/** Paints the panel and one line. */
		@Override
		public void paint(Graphics graphics) {
			super.paint(graphics);
			graphics.drawLine(0, 0, 1, 1);
		}
	}

	/** A window that disposes of itself when the user closes it. */
	static final class Window extends JFrame {

		/** The version Swing components carry. */
		private static final long serialVersionUID = 1L;

		/** Creates the window with its panel. */
		Window() {
			setDefaultCloseOperation(DISPOSE_ON_CLOSE);
			add(new Canvas());
		}
	}

	/**
	 * Names the window's class without creating a window.
	 *
	 * @return the simple class name
	 */
	public static String describe() {
		return Window.class.getSimpleName();
	}
}

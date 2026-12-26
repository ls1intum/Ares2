package de.tum.cit.ase.ares.api.aop.java.aspectj;

import java.io.File;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Classes for {@link JavaAspectJUnobservableAccessCheckTest} that the build
 * compiles with the AspectJ compiler, as an exercise built with it does. No
 * test runs them. The compiler adds a bridge method to each class whose
 * inherited or own method stands for an interface method with another
 * signature.
 */
final class CompilerBridgeSubjects {

	/** Not instantiable. */
	private CompilerBridgeSubjects() {
	}

	/**
	 * An interface whose method takes any type.
	 *
	 * @param <T> the type
	 */
	interface Renaming<T> {

		/**
		 * Stands for {@link File#renameTo}.
		 *
		 * @param target the new name
		 * @return whether it worked
		 */
		boolean renameTo(T target);
	}

	/**
	 * An interface whose method takes any type.
	 *
	 * @param <T> the type
	 */
	interface Executing<T> {

		/**
		 * Stands for {@link ThreadPoolExecutor#execute}.
		 *
		 * @param task the task
		 */
		void execute(T task);
	}

	/** An interface with a wider return type than the method it stands for. */
	interface Listing {

		/**
		 * Stands for {@link File#listFiles()}.
		 *
		 * @return the files
		 */
		Object listFiles();
	}

	/** Inherits the method standing for {@link Renaming}. */
	static class InheritedRename extends File implements Renaming<File> {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Names a file. */
		InheritedRename() {
			super("x");
		}
	}

	/** Inherits the method standing for {@link Listing}. */
	static class InheritedListing extends File implements Listing {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Names a folder. */
		InheritedListing() {
			super("x");
		}
	}

	/** A pool without anything of its own. */
	static class Pool extends ThreadPoolExecutor {

		/** Creates a pool of one thread. */
		Pool() {
			super(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}
	}

	/** Inherits the method standing for {@link Executing} from a class between. */
	static class InheritedExecute extends Pool implements Executing<Runnable> {
	}

	/** Counts its calls and hands on the method standing for {@link Listing}. */
	static class HandedOnListing extends File implements Listing {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** How often it was listed. */
		int listed;

		/** Names a folder. */
		HandedOnListing() {
			super("x");
		}

		@Override
		public File[] listFiles() {
			listed++;
			return super.listFiles();
		}
	}

	/** Implements both interfaces with code of its own. */
	static class OwnCode extends File implements Renaming<File>, Listing {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Names a file. */
		OwnCode() {
			super("x");
		}

		@Override
		public boolean renameTo(File target) {
			return target == null;
		}

		@Override
		public File[] listFiles() {
			return new File[0];
		}
	}
}

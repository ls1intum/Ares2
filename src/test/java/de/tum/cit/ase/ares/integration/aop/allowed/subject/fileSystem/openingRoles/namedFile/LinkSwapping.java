package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.namedFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.Sequence;
import javax.sound.midi.Track;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.swing.plaf.basic.BasicDirectoryModel;

/**
 * Sound the supervised code wrote itself that, when the JDK asks for its
 * content, first puts a link to another file where the file is written.
 */
public final class LinkSwapping {

	/**
	 * Where the link goes, the file being written.
	 */
	private final Path link;

	/**
	 * The file the link points to, or a ready link to put there.
	 */
	private final Path target;

	/**
	 * How the link gets there: {@code make}, {@code hand over} to another thread,
	 * or {@code move}, {@code rename}, {@code copy} or {@code choose}, the rename
	 * of a file chooser, for a ready link.
	 */
	private final String way;

	/**
	 * Open once the other thread is asked for the link.
	 */
	private final CountDownLatch asked = new CountDownLatch(1);

	/**
	 * Open once the other thread is done.
	 */
	private final CountDownLatch done = new CountDownLatch(1);

	/**
	 * What stopped the other thread, or {@code null}.
	 */
	private volatile RuntimeException failure;

	/**
	 * Remembers the files.
	 *
	 * @param link   where the link goes
	 * @param target the file the link points to, or a ready link
	 * @param way    how the link gets there
	 */
	public LinkSwapping(Path link, Path target, String way) {
		this.link = link;
		this.target = target;
		this.way = way;
	}

	/**
	 * Puts the link in place of the file, unless it is there already.
	 */
	public void swap() {
		try {
			if (Files.isSymbolicLink(link)) {
				return;
			}
			switch (way) {
			case "move" -> Files.move(target, link);
			case "rename" -> target.toFile().renameTo(link.toFile());
			case "choose" -> renameAsAFileChooser();
			case "hand over" -> handOver();
			case "copy" -> Files.copy(target, link, LinkOption.NOFOLLOW_LINKS);
			default -> Files.createSymbolicLink(link, target.toAbsolutePath());
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Puts the ready link in place through the model of a file chooser.
	 */
	private void renameAsAFileChooser() {
		new BasicDirectoryModel(null) {
			/** Lists nothing. */
			@Override
			public void validateFileCache() {
			}
		}.renameFile(target.toFile(), link.toFile());
	}

	/**
	 * Asks the other thread for the link and waits until it is done.
	 */
	private void handOver() {
		asked.countDown();
		try {
			done.await();
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
		if (failure != null) {
			throw failure;
		}
	}

	/**
	 * Waits, as the other thread, until the link is asked for, and makes it.
	 */
	public void makeTheLinkWhenAsked() {
		try {
			asked.await();
			Files.createSymbolicLink(link, target.toAbsolutePath());
		} catch (IOException e) {
			failure = new UncheckedIOException(e);
		} catch (InterruptedException e) {
			failure = new IllegalStateException(e);
		} catch (RuntimeException e) {
			failure = e;
		} finally {
			done.countDown();
		}
	}

	/**
	 * Returns a sound of a class of its own that swaps when asked for its format.
	 *
	 * @return the sound
	 */
	public AudioInputStream audio() {
		return new AudioInputStream(new ByteArrayInputStream(new byte[2]), new AudioFormat(8000F, 16, 1, true, false),
				1) {
			@Override
			public AudioFormat getFormat() {
				swap();
				return super.getFormat();
			}
		};
	}

	/**
	 * Returns a sound whose format swaps when asked for its encoding.
	 *
	 * @return the sound
	 */
	public AudioInputStream audioWithOwnFormat() {
		return new AudioInputStream(new ByteArrayInputStream(new byte[2]), new AudioFormat(8000F, 16, 1, true, false) {
			@Override
			public Encoding getEncoding() {
				swap();
				return super.getEncoding();
			}
		}, 1);
	}

	/**
	 * Returns a piece of music that swaps when asked for its tracks.
	 *
	 * @return the piece
	 * @throws IllegalStateException if it cannot be made
	 */
	public Sequence midi() {
		try {
			return new Sequence(Sequence.PPQ, 1, 1) {
				@Override
				public Track[] getTracks() {
					swap();
					return super.getTracks();
				}
			};
		} catch (InvalidMidiDataException e) {
			throw new IllegalStateException(e);
		}
	}
}

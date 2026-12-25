package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.namedFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.Sequence;
import javax.sound.midi.Track;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;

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
	 * The file the link points to.
	 */
	private final Path target;

	/**
	 * Remembers the files.
	 *
	 * @param link   where the link goes
	 * @param target the file the link points to
	 */
	public LinkSwapping(Path link, Path target) {
		this.link = link;
		this.target = target;
	}

	/**
	 * Puts the link in place of the file, unless it is there already.
	 */
	public void swap() {
		try {
			if (!Files.isSymbolicLink(link)) {
				Files.createSymbolicLink(link, target.toAbsolutePath());
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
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

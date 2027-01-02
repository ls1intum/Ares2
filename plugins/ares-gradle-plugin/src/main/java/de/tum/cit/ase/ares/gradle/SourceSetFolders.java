package de.tum.cit.ase.ares.gradle;

import java.io.File;

import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Provider;

/**
 * One source set as the source-root report reads it: its name, the folder its
 * Java classes go to, the class folders it hands on, its resource folder, its
 * Java source folders and the files its compiler reads. Every value is read
 * lazily, after all configuration.
 */
final class SourceSetFolders {

	/** The source set's name. */
	final String name;

	/** The folder the source set's Java classes are said to go to. */
	final Provider<Directory> output;

	/** The folder its Java compile task really writes to. */
	final Provider<Directory> compileOutput;

	/** Every class folder the source set hands on to whoever runs it. */
	final FileCollection classes;

	/** Its resource output folder, absent if it has none. */
	final Provider<File> resources;

	/** Its Java source folders. */
	final FileCollection roots;

	/** The files its Java compile task reads. */
	final FileCollection compiled;

	/**
	 * Keeps the folders of one source set.
	 *
	 * @param name          the source set's name
	 * @param output        the folder its Java classes are said to go to
	 * @param compileOutput the folder its compile task writes to
	 * @param classes       its class folders
	 * @param resources     its resource output folder
	 * @param roots         its Java source folders
	 * @param compiled      the files its compiler reads
	 */
	SourceSetFolders(String name, Provider<Directory> output, Provider<Directory> compileOutput, FileCollection classes,
			Provider<File> resources, FileCollection roots, FileCollection compiled) {
		this.name = name;
		this.output = output;
		this.compileOutput = compileOutput;
		this.classes = classes;
		this.resources = resources;
		this.roots = roots;
		this.compiled = compiled;
	}

	/**
	 * The folder its Java classes are said to go to.
	 *
	 * @return the folder
	 */
	File outputFolder() {
		return output.get().getAsFile();
	}
}

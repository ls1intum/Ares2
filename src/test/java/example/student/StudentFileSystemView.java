package example.student;

import java.io.File;

import javax.swing.filechooser.FileSystemView;

/**
 * A file chooser view the student wrote, which adds no rule of its own, so the
 * file check reads its calls with the rules of the view it extends.
 */
public class StudentFileSystemView extends FileSystemView {

	/**
	 * Creates no folder; the tests only ask how a call on this view is checked.
	 *
	 * @param containingDir the folder to create a new folder in
	 * @return always {@code null}
	 */
	@Override
	public File createNewFolder(File containingDir) {
		return null;
	}
}

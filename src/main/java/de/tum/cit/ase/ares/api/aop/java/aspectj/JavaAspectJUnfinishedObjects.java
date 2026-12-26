package de.tum.cit.ase.ares.api.aop.java.aspectj;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import net.bytebuddy.jar.asm.Label;

/**
 * Follows the objects one method creates with new while ASM reads it with
 * expanded frames, until their constructor runs. This tells the constructor
 * call of such an object from the {@code super(...)} of the object being built.
 * A compiler can leave a new behind whose constructor call was never reachable.
 * The frame at the next reachable instruction no longer names that object.
 */
public final class JavaAspectJUnfinishedObjects {

	/** The class of each object, by the label of its new instruction. */
	@Nonnull
	private final Map<Label, String> classes = new HashMap<>();

	/** The objects whose constructor has not run yet, the latest last. */
	@Nonnull
	private final Set<Label> unfinished = new LinkedHashSet<>();

	/** The latest label, unless a new instruction followed it already. */
	@Nullable
	private Label latest;

	/** Starts with no object. */
	public JavaAspectJUnfinishedObjects() {
		this.latest = null;
	}

	/**
	 * Notes a label.
	 *
	 * @param label the label
	 */
	public void noteLabel(@Nonnull Label label) {
		latest = label;
	}

	/**
	 * Notes a new instruction. A frame names the object by the label right before
	 * it.
	 *
	 * @param type the internal name of the class
	 */
	public void noteNew(@Nonnull String type) {
		Label label = latest == null ? new Label() : latest;
		latest = null;
		classes.put(label, type);
		unfinished.add(label);
	}

	/**
	 * Takes over what an expanded frame says about the objects that exist here.
	 *
	 * @param locals the types of the local variables
	 * @param stack  the types of the operand stack
	 */
	public void noteFrame(@Nonnull Object[] locals, @Nonnull Object[] stack) {
		unfinished.clear();
		for (Object[] types : new Object[][] { locals, stack }) {
			for (Object type : types) {
				if (type instanceof Label label) {
					Objects.requireNonNull(classes.get(label));
					unfinished.add(label);
				}
			}
		}
	}

	/**
	 * Notes a constructor call.
	 *
	 * @param owner the internal name of the constructor's class
	 * @return {@code true} if it finishes an object created with new, {@code false}
	 *         for a {@code this(...)} or {@code super(...)}
	 */
	public boolean finish(@Nonnull String owner) {
		Label finished = null;
		for (Label label : unfinished) {
			if (owner.equals(classes.get(label))) {
				finished = label;
			}
		}
		return finished != null && unfinished.remove(finished);
	}
}

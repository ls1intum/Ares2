package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;

/** A task that shows its work items as a collection. */
public final class OneOfMany extends ForkingMain.One implements Collection<String> {

	/** Version of the serialised form. */
	private static final long serialVersionUID = 1L;

	/** The work items. */
	private static final List<String> ITEMS = List.of("a", "b");

	/**
	 * Counts the items.
	 *
	 * @return the number
	 */
	@Override
	public int size() {
		return ITEMS.size();
	}

	/**
	 * Tells whether there is no item.
	 *
	 * @return whether there is none
	 */
	@Override
	public boolean isEmpty() {
		return ITEMS.isEmpty();
	}

	/**
	 * Looks for an item.
	 *
	 * @param item the item
	 * @return whether it is there
	 */
	@Override
	public boolean contains(Object item) {
		return ITEMS.contains(item);
	}

	/**
	 * Goes through the items.
	 *
	 * @return the iterator
	 */
	@Override
	public Iterator<String> iterator() {
		return ITEMS.iterator();
	}

	/**
	 * Copies the items.
	 *
	 * @return the array
	 */
	@Override
	public Object[] toArray() {
		return ITEMS.toArray();
	}

	/**
	 * Copies the items into an array.
	 *
	 * @param array the array to fill
	 * @return the array
	 */
	@Override
	public <T> T[] toArray(T[] array) {
		return ITEMS.toArray(array);
	}

	/**
	 * Fails, since the items are fixed.
	 *
	 * @param item the item
	 * @return nothing
	 */
	@Override
	public boolean add(String item) {
		return ITEMS.add(item);
	}

	/**
	 * Fails, since the items are fixed.
	 *
	 * @param item the item
	 * @return nothing
	 */
	@Override
	public boolean remove(Object item) {
		return ITEMS.remove(item);
	}

	/**
	 * Looks for several items.
	 *
	 * @param items the items
	 * @return whether all are there
	 */
	@Override
	public boolean containsAll(Collection<?> items) {
		return ITEMS.containsAll(items);
	}

	/**
	 * Fails, since the items are fixed.
	 *
	 * @param items the items
	 * @return nothing
	 */
	@Override
	public boolean addAll(Collection<? extends String> items) {
		return ITEMS.addAll(items);
	}

	/**
	 * Fails, since the items are fixed.
	 *
	 * @param items the items
	 * @return nothing
	 */
	@Override
	public boolean removeAll(Collection<?> items) {
		return ITEMS.removeAll(items);
	}

	/**
	 * Fails, since the items are fixed.
	 *
	 * @param items the items
	 * @return nothing
	 */
	@Override
	public boolean retainAll(Collection<?> items) {
		return ITEMS.retainAll(items);
	}

	/**
	 * Fails, since the items are fixed.
	 */
	@Override
	public void clear() {
		ITEMS.clear();
	}
}

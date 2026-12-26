package de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures;

import java.util.List;

/**
 * Fixture walking a list, which the compiler turns into a use of an iterator.
 */
public class UsesForEach {

	/**
	 * Adds up the numbers.
	 *
	 * @param numbers the numbers
	 * @return the sum
	 */
	public int sum(List<Integer> numbers) {
		int sum = 0;
		for (int number : numbers) {
			sum += number;
		}
		return sum;
	}
}

package de.tum.cit.ase.ares.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LruCacheTest {

	private static final int NUMBER_OF_PUT_OPERATIONS = 100;

	@ValueSource(ints = { 1, 2, 15, 16, 42 })
	@ParameterizedTest
	void testLruCache(int size) {
		var cache = new LruCache<Long, Integer>(size);

		for (int i = 0; i < NUMBER_OF_PUT_OPERATIONS; i++) {
			long key = i;
			cache.put(key, 0);

			assertThat(cache.size()).isLessThanOrEqualTo(size);

			var expectedKeys = LongStream.iterate(key, k -> k >= 0, k -> k - 1).limit(size).boxed()
					.toArray(Long[]::new);

			assertThat(cache).containsOnlyKeys(expectedKeys);
		}
	}

	/** The cache reports the size it was created with. */
	@Test
	void reportsItsMaximumSize() {
		assertThat(new LruCache<String, String>(7).getMaxCacheSize()).isEqualTo(7);
	}

	/** A cache of size zero keeps nothing. */
	@Test
	void keepsNothingWithSizeZero() {
		var cache = new LruCache<String, String>(0);

		cache.put("key", "value");

		assertThat(cache).isEmpty();
	}

	/** The synchronised cache keeps the most recently used entries too. */
	@Test
	void synchronisedCacheEvictsTheLeastRecentlyUsedEntry() {
		Map<String, Integer> cache = LruCache.synchronizedCache(2);

		cache.put("a", 1);
		cache.put("b", 2);
		assertThat(cache.get("a")).isEqualTo(1);
		cache.put("c", 3);

		assertThat(cache).containsOnlyKeys("a", "c").containsEntry("a", 1);
	}
}

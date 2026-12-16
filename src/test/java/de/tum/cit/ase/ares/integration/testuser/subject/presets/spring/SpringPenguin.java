package de.tum.cit.ase.ares.integration.testuser.subject.presets.spring;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import reactor.core.publisher.Flux;

/** Student code for the SPRING preset. */
public final class SpringPenguin {

	/** Not instantiable. */
	private SpringPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		List<Integer> numbers = Flux.just(1, 2, 3).collectList().block();
		return StringUtils.capitalize("spring") + HttpStatus.valueOf(200).value() + numbers;
	}
}

package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks what the network rules of policy version 2 refuse when code builds
 * them, since no policy file is checked then.
 */
class NetworkPermissionsOfVersionTwoTest {

	/** An address from a range reserved for examples. */
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	private static final List<String> SOURCES = List.of("192.0.2.7");

	/**
	 * Both kinds of rule take the lowest and the highest port.
	 *
	 * @param port the port
	 */
	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 65535 })
	void aPortInRangeIsTaken(int port) {
		assertThat(new NetworkConnectionPermission("example.org", port).onThePort()).isEqualTo(port);
		assertThat(new NetworkListenerPermission(port).listenOnThePort()).isEqualTo(port);
	}

	/**
	 * Both kinds of rule refuse a port out of range and name their own field.
	 *
	 * @param port the port
	 */
	@ParameterizedTest
	@ValueSource(ints = { -1, 65536 })
	void aPortOutOfRangeIsRefused(int port) {
		assertThatThrownBy(() -> new NetworkConnectionPermission("example.org", port))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage(Messages.localized("policy.permission.network.port.invalid"));
		assertThatThrownBy(() -> new NetworkListenerPermission(port)).isInstanceOf(IllegalArgumentException.class)
				.hasMessage(Messages.localized("policy.permission.network.listener.port.invalid"))
				.hasMessageContaining("listenOnThePort");
	}

	/** A host that is missing or no host name is refused. */
	@Test
	void aHostHasToBeAHost() {
		assertThatThrownBy(() -> new NetworkConnectionPermission(null, 80)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new NetworkConnectionPermission("two words", 80))
				.isInstanceOf(IllegalArgumentException.class);
	}

	/** A rule that names clients needs the exposed port, and the reverse. */
	@Test
	void clientsAndTheExposedPortBelongTogether() {
		String message = Messages.localized("policy.permission.network.listener.pair");
		assertThatThrownBy(() -> new NetworkListenerPermission(80, null, SOURCES))
				.isInstanceOf(IllegalArgumentException.class).hasMessage(message);
		assertThatThrownBy(() -> new NetworkListenerPermission(80, 1080, null))
				.isInstanceOf(IllegalArgumentException.class).hasMessage(message);
	}

	/**
	 * The exposed port stays between its limits.
	 *
	 * @param exposed the exposed port
	 */
	@ParameterizedTest
	@ValueSource(ints = { 1023, 65536 })
	void anExposedPortOutOfRangeIsRefused(int exposed) {
		assertThatThrownBy(() -> new NetworkListenerPermission(80, exposed, SOURCES))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage(Messages.localized("policy.permission.network.listener.exposed.range", exposed));
		assertThatCode(() -> new NetworkListenerPermission(80, 1024, SOURCES)).doesNotThrowAnyException();
	}

	/** What is exposed needs another, fixed port behind it. */
	@Test
	void anExposedPortNeedsAnotherFixedPortBehindIt() {
		assertThatThrownBy(() -> new NetworkListenerPermission(0, 1080, SOURCES))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage(Messages.localized("policy.permission.network.listener.exposed.any"));
		assertThatThrownBy(() -> new NetworkListenerPermission(8080, 8080, SOURCES))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage(Messages.localized("policy.permission.network.listener.exposed.listened", 8080));
	}

	/** A name is no address, so it cannot say who is served. */
	@Test
	void aClientIsNamedByItsAddress() {
		assertThatThrownBy(() -> new NetworkListenerPermission(80, 1080, List.of("example.org")))
				.isInstanceOf(IllegalArgumentException.class);
	}
}

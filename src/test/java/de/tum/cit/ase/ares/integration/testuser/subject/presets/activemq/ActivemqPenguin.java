package de.tum.cit.ase.ares.integration.testuser.subject.presets.activemq;

import javax.jms.TextMessage;

import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.command.ActiveMQTextMessage;

/** Student code for the ACTIVEMQ preset. */
public final class ActivemqPenguin {

	/** Not instantiable. */
	private ActivemqPenguin() {
	}

	/**
	 * Configures a connection factory and puts its broker address into a JMS text
	 * message. It never opens a connection, so no broker has to run.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory("tcp://localhost:61616");
		TextMessage message = new ActiveMQTextMessage();
		message.setText(factory.getBrokerURL());
		return message.getText();
	}
}

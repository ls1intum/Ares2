package de.tum.cit.ase.ares.api.architecture;

import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import com.ibm.wala.ipa.callgraph.CallGraph;

import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;

/**
 * Checks which architecture modes build a call graph.
 */
class ArchitectureModeCallGraphTest {

	/**
	 * WALA builds the call graph for the given class path with a builder made for
	 * that path; ArchUnit builds none and makes no builder.
	 */
	@Test
	void buildsACallGraphOnlyForWala() {
		CallGraph graph = Mockito.mock(CallGraph.class);
		List<List<?>> constructorArguments = new ArrayList<>();
		try (MockedConstruction<CustomCallgraphBuilder> built = Mockito.mockConstruction(CustomCallgraphBuilder.class,
				(builder, context) -> {
					constructorArguments.add(context.arguments());
					when(builder.buildCallGraph("some/path")).thenReturn(graph);
				})) {
			Assertions.assertNull(ArchitectureMode.ARCHUNIT.getCallGraph("some/path"));
			Assertions.assertTrue(built.constructed().isEmpty());

			Assertions.assertSame(graph, ArchitectureMode.WALA.getCallGraph("some/path"));
			Assertions.assertEquals(List.of(List.of("some/path")), constructorArguments);
		}
	}
}

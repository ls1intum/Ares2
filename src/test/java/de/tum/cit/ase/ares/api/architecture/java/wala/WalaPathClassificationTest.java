package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IClassLoader;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeName;
import com.ibm.wala.types.TypeReference;

import de.tum.cit.ase.ares.api.localization.Messages;

class WalaPathClassificationTest {

	// ----------------------------------------------------------------
	// Mock helpers
	// ----------------------------------------------------------------

	private static CGNode mockNode(ClassLoaderReference loaderRef, TypeReference typeRef) {
		CGNode node = mock(CGNode.class);
		IMethod method = mock(IMethod.class);
		IClass cls = mock(IClass.class);
		IClassLoader loader = mock(IClassLoader.class);
		when(node.getMethod()).thenReturn(method);
		when(method.getDeclaringClass()).thenReturn(cls);
		when(cls.getClassLoader()).thenReturn(loader);
		when(loader.getReference()).thenReturn(loaderRef);
		when(cls.getReference()).thenReturn(typeRef);
		return node;
	}

	private static TypeReference ref(ClassLoaderReference clr, String descriptor) {
		return TypeReference.findOrCreate(clr, TypeName.findOrCreate(descriptor));
	}

	private static CGNode primordialNode(String descriptor) {
		return mockNode(ClassLoaderReference.Primordial, ref(ClassLoaderReference.Primordial, descriptor));
	}

	private static CGNode applicationNode(String descriptor) {
		return mockNode(ClassLoaderReference.Application, ref(ClassLoaderReference.Application, descriptor));
	}

	// ----------------------------------------------------------------
	// isInfraFrame — cases 1-5
	// ----------------------------------------------------------------

	@Test
	void primordialJdkClassIsInfra() {
		assertThat(WalaPathClassification.isInfraFrame(primordialNode("Ljava/lang/String;"))).isTrue();
	}

	@Test
	void applicationStudentClassIsNotInfra() {
		assertThat(WalaPathClassification
				.isInfraFrame(applicationNode("Lorg/example/classloadingsystem/ClassLoadingAccess;"))).isFalse();
	}

	/**
	 * A helper class of the exercise is code the student is examined with, not
	 * infrastructure, whatever its package is called.
	 */
	@Test
	void applicationHelperOfTheExerciseIsNotInfra() {
		assertThat(WalaPathClassification.isInfraFrame(applicationNode("Lorg/example/helpers/Helper;"))).isFalse();
	}

	/**
	 * Skipping a package while looking for the student frame is only safe while no
	 * student class can be declared there, so every infrastructure prefix must lie
	 * inside a reserved one.
	 */
	@Test
	void everyInfrastructurePrefixIsReserved() {
		assertThat(WalaPathClassification.INFRA_PREFIXES).allSatisfy(infra -> assertThat(
				WalaPathClassification.RESERVED_PACKAGE_PREFIXES.stream().anyMatch(infra::startsWith))
						.as("%s must be reserved", infra).isTrue());
	}

	@Test
	void applicationAresClassIsInfra() {
		assertThat(WalaPathClassification.isInfraFrame(applicationNode("Lde/tum/cit/ase/ares/api/SomeClass;")))
				.isTrue();
	}

	/**
	 * The package precompile writes its hooks into is reserved, so student output
	 * cannot claim it, but it is not Ares infrastructure: a call from there is
	 * still analysed like any other application frame.
	 */
	@Test
	void generatedPackageIsReservedButNotInfra() {
		assertThat(WalaPathClassification.RESERVED_PACKAGE_PREFIXES).contains("de.tum.cit.ase.ares.generated.");
		assertThat(WalaPathClassification.INFRA_PREFIXES).doesNotContain("de.tum.cit.ase.ares.generated.");
		assertThat(WalaPathClassification
				.isInfraFrame(applicationNode("Lde/tum/cit/ase/ares/generated/GeneratedFailureReporting;"))).isFalse();
	}

	@Test
	void applicationLoadedJavaxLibraryIsNotMistakenForPlatformCode() {
		assertThat(WalaPathClassification.isInfraFrame(applicationNode("Ljavax/activation/FileDataSource;"))).isFalse();
	}

	@Test
	void applicationArrayOfStudentClassIsNotInfra() {
		CGNode node = mockNode(ClassLoaderReference.Application,
				ref(ClassLoaderReference.Application, "[Lorg/example/Student;"));
		assertThat(WalaPathClassification.isInfraFrame(node)).isFalse();
	}

	// ----------------------------------------------------------------
	// nearestStudentFrame — cases 6-12
	// ----------------------------------------------------------------

	@Test
	void emptyPathReturnsEmpty() {
		assertThat(WalaPathClassification.nearestStudentFrame(List.of()).isEmpty()).isTrue();
	}

	@Test
	void singleStudentNodeReturnsZero() {
		CGNode student = applicationNode("Lorg/example/Student;");
		assertThat(WalaPathClassification.nearestStudentFrame(List.of(student))).isEqualTo(OptionalInt.of(0));
	}

	@Test
	void singleInfraNodeReturnsEmpty() {
		CGNode infra = primordialNode("Ljava/lang/String;");
		assertThat(WalaPathClassification.nearestStudentFrame(List.of(infra)).isEmpty()).isTrue();
	}

	@Test
	void studentThenInfraSinkReturnsZero() {
		CGNode student = applicationNode("Lorg/example/Student;");
		CGNode sink = primordialNode("Ljava/lang/Class;");
		assertThat(WalaPathClassification.nearestStudentFrame(List.of(student, sink))).isEqualTo(OptionalInt.of(0));
	}

	@Test
	void studentThenMultipleInfraSinksReturnsZero() {
		CGNode student = applicationNode("Lorg/example/Student;");
		CGNode infra1 = primordialNode("Lsun/nio/ch/DatagramChannelImpl;");
		CGNode infra2 = primordialNode("Lsun/nio/ch/DatagramChannelImpl;");
		CGNode sink = primordialNode("Ljava/net/InetAddress;");
		assertThat(WalaPathClassification.nearestStudentFrame(List.of(student, infra1, infra2, sink)))
				.isEqualTo(OptionalInt.of(0));
	}

	@Test
	void nearestStudentIsReturnedWhenMultipleStudentFrames() {
		CGNode studentA = applicationNode("Lorg/example/A;");
		CGNode infra = primordialNode("Lsun/nio/ch/SomeImpl;");
		CGNode studentB = applicationNode("Lorg/example/B;");
		CGNode sink = primordialNode("Ljava/lang/Thread;");
		assertThat(WalaPathClassification.nearestStudentFrame(List.of(studentA, infra, studentB, sink)))
				.isEqualTo(OptionalInt.of(2));
	}

	/**
	 * A helper class that calls the forbidden method itself is the frame the
	 * violation is blamed on, not the student class that called the helper.
	 */
	@Test
	void aHelperOfTheExerciseIsTheNearestStudentFrame() {
		CGNode student = applicationNode("Lorg/example/A;");
		CGNode helper = applicationNode("Lorg/example/helpers/Helper;");
		CGNode sink = primordialNode("Ljava/lang/Thread;");
		List<CGNode> path = List.of(student, helper, sink);
		assertThat(WalaPathClassification.nearestStudentFrame(path)).isEqualTo(OptionalInt.of(1));
		assertThat(WalaPathClassification.isFalsePositiveTransitivePath(path, 1)).isFalse();
	}

	// ----------------------------------------------------------------
	// packageNameOf — cases 13-16
	// ----------------------------------------------------------------

	@Test
	void packageNameOfJavaLangString() {
		IClass cls = mock(IClass.class);
		when(cls.getReference()).thenReturn(TypeReference.JavaLangString);
		assertThat(WalaPathClassification.packageNameOf(cls)).isEqualTo("java.lang.");
	}

	@Test
	void packageNameOfStringArray() {
		IClass cls = mock(IClass.class);
		when(cls.getReference()).thenReturn(ref(ClassLoaderReference.Primordial, "[Ljava/lang/String;"));
		assertThat(WalaPathClassification.packageNameOf(cls)).isEqualTo("java.lang.");
	}

	@Test
	void packageNameOfTwoDimensionalStudentArray() {
		IClass cls = mock(IClass.class);
		when(cls.getReference()).thenReturn(ref(ClassLoaderReference.Application, "[[Lorg/example/Student;"));
		assertThat(WalaPathClassification.packageNameOf(cls)).isEqualTo("org.example.");
	}

	@Test
	void packageNameOfPrimitiveIntArray() {
		IClass cls = mock(IClass.class);
		when(cls.getReference()).thenReturn(TypeReference.IntArray);
		assertThat(WalaPathClassification.packageNameOf(cls)).isEqualTo("");
	}

	// ----------------------------------------------------------------
	// isInfraFrame edge cases — cases 17-18
	// ----------------------------------------------------------------

	@Test
	void extensionClassLoaderIsInfra() {
		// ClassLoaderReference.Synthetic does not exist in WALA 1.6.x.
		// Extension loader (platform/endorsed) is the correct secondary infra signal.
		CGNode node = mockNode(ClassLoaderReference.Extension,
				ref(ClassLoaderReference.Primordial, "Ljava/lang/String;"));
		assertThat(WalaPathClassification.isInfraFrame(node)).isTrue();
	}

	@Test
	void declaringClassFailureFailsClosed() {
		CGNode node = mock(CGNode.class);
		IMethod method = mock(IMethod.class);
		when(node.getMethod()).thenReturn(method);
		when(method.getDeclaringClass()).thenThrow(new RuntimeException("simulated WALA error"));
		assertThatThrownBy(() -> WalaPathClassification.isInfraFrame(node)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("WALA").hasCauseInstanceOf(RuntimeException.class);
	}

	@Test
	void nullNodeFailsClosed() {
		assertThatThrownBy(() -> WalaPathClassification.isInfraFrame(null)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("missing call-graph node or method");
	}

	@Test
	void missingMethodFailsClosed() {
		CGNode node = mock(CGNode.class);
		assertThatThrownBy(() -> WalaPathClassification.nearestStudentFrame(List.of(node)))
				.isInstanceOf(SecurityException.class).hasMessageContaining("missing call-graph node or method");
	}

	@Test
	void missingDeclaringClassFailsClosedForTransitiveClassification() {
		CGNode node = mock(CGNode.class);
		IMethod method = mock(IMethod.class);
		when(node.getMethod()).thenReturn(method);
		assertThatThrownBy(() -> WalaPathClassification.isTransitiveFalsePositiveFrame(node))
				.isInstanceOf(SecurityException.class).hasMessageContaining("missing declaring class");
	}

	// ----------------------------------------------------------------
	// Generic all-infra invariant — case 19
	// ----------------------------------------------------------------

	@Test
	void allInfraPathWithMixedLoadersReturnsEmpty() {
		// Primordial (JDK) + Application (Ares infra) — both infra, different
		// classloaders.
		// Asserts the no-student-frame contract independent of forbidden-API family.
		CGNode primordial = primordialNode("Ljava/lang/String;");
		CGNode ares = applicationNode("Lde/tum/cit/ase/ares/api/SomeHelper;");
		assertThat(WalaPathClassification.nearestStudentFrame(List.of(primordial, ares)).isEmpty()).isTrue();
	}

	/**
	 * A JDK frame between the student and the sink makes the path a false positive.
	 */
	@Test
	void checksEveryFrameStrictlyBetweenStudentAndSink() {
		CGNode student = applicationNode("Lorg/example/Student;");
		CGNode jdk = primordialNode("Lsun/nio/ch/SomeImpl;");
		CGNode sink = applicationNode("Lorg/example/Sink;");
		assertThat(WalaPathClassification.isTransitiveFalsePositiveFrame(sink)).isFalse();
		assertThat(WalaPathClassification.isFalsePositiveTransitivePath(List.of(student, jdk, sink), 0)).isTrue();
	}

	/**
	 * No frame is called unreserved infrastructure: one that cannot be classified
	 * is refused, and every infrastructure prefix is also reserved.
	 */
	@Test
	void answersNoForAnUnclassifiableFrame() {
		CGNode noMethod = mock(CGNode.class);
		CGNode throwing = mock(CGNode.class);
		when(throwing.getMethod()).thenThrow(new IllegalStateException("simulated WALA error"));
		CGNode noLoader = mockNode(ClassLoaderReference.Application,
				ref(ClassLoaderReference.Application, "Lnet/bytebuddy/Helper;"));
		when(noLoader.getMethod().getDeclaringClass().getClassLoader()).thenReturn(null);
		CGNode noReference = mockNode(null, ref(ClassLoaderReference.Application, "Lnet/bytebuddy/Helper;"));
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(null)).isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(noMethod)).isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(throwing)).isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(noLoader)).isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(noReference)).isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(applicationNode("Lnet/bytebuddy/Helper;")))
				.isFalse();
	}

	/**
	 * An ordinary student frame is not infrastructure of any kind.
	 */
	@Test
	void answersNoForAnOrdinaryStudentFrame() {
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(applicationNode("Lorg/example/Student;")))
				.isFalse();
	}

	/**
	 * Asked on its own, the check calls a path no harmless detour when a frame
	 * between the given student frame and the forbidden method is student code. The
	 * WALA rule never asks this, since it passes the nearest student frame.
	 */
	@Test
	void keepsAPathWithStudentCodeInTheMiddle() {
		CGNode student = applicationNode("Lorg/example/Student;");
		CGNode middle = applicationNode("Lorg/example/Middle;");
		CGNode sink = primordialNode("Ljava/lang/Class;");

		assertThat(WalaPathClassification.isFalsePositiveTransitivePath(List.of(student, middle, sink), 0)).isFalse();
	}

	/** A node without a class loader identity is refused. */
	@Test
	void refusesANodeItCannotClassify() {
		CGNode noReference = mockNode(null, ref(ClassLoaderReference.Application, "Lorg/example/Student;"));
		assertThatThrownBy(() -> WalaPathClassification.isInfraFrame(noReference)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.architecture.wala.unclassifiable.node",
						"missing class-loader identity"));
		CGNode noLoader = mockNode(ClassLoaderReference.Application,
				ref(ClassLoaderReference.Application, "Lorg/example/Student;"));
		when(noLoader.getMethod().getDeclaringClass().getClassLoader()).thenReturn(null);
		assertThatThrownBy(() -> WalaPathClassification.isInfraFrame(noLoader)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.architecture.wala.unclassifiable.node",
						"missing class-loader identity"));
	}

	/** Primitive arrays and the default package have no package name. */
	@Test
	void namesNoPackageForPrimitiveArraysAndTheDefaultPackage() {
		assertThat(WalaPathClassification.packageNameOf(TypeReference.IntArray)).isEqualTo("");
		assertThat(WalaPathClassification
				.packageNameOf(TypeReference.findOrCreate(ClassLoaderReference.Application, "LFoo"))).isEqualTo("");
	}

	/**
	 * A frame without a declaring class, and a frame defined by the JDK's own or
	 * the platform class loader, are not unreserved infrastructure.
	 */
	@Test
	void answersNoForAFrameWithoutAClassOrFromAJdkLoader() {
		CGNode noClass = applicationNode("Lnet/bytebuddy/Helper;");
		when(noClass.getMethod().getDeclaringClass()).thenReturn(null);

		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(noClass)).isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(primordialNode("Lnet/bytebuddy/Helper;")))
				.isFalse();
		assertThat(WalaPathClassification.isUnreservedInfrastructureFrame(mockNode(ClassLoaderReference.Extension,
				ref(ClassLoaderReference.Primordial, "Lnet/bytebuddy/Helper;")))).isFalse();
	}
}

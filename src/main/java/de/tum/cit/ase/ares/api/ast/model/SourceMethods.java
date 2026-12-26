package de.tum.cit.ase.ares.api.ast.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apiguardian.api.API;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;

/**
 * The methods declared in the checked files, by name and number of parameters,
 * so a call the parser cannot pin down can be linked to every method it might
 * reach instead of to none.
 */
@API(status = API.Status.INTERNAL)
final class SourceMethods {

	/**
	 * Logs methods whose own declaration cannot be resolved.
	 */
	private static final Logger LOG = LoggerFactory.getLogger(SourceMethods.class);

	/**
	 * The checked files whose methods are collected.
	 */
	private final Collection<CompilationUnit> units;

	/**
	 * The methods, collected on first use, in the order of the files and of the
	 * methods in them.
	 */
	private List<Method> methods;

	/**
	 * Creates the index of the methods of the given files.
	 *
	 * @param units the checked files
	 */
	private SourceMethods(Collection<CompilationUnit> units) {
		this.units = units;
	}

	/**
	 * The index of every method declared in the files, local and anonymous classes
	 * included, collected only when a call first needs it. A method whose
	 * declaration cannot be resolved is left out.
	 *
	 * @param units the checked files
	 * @return the index
	 */
	static SourceMethods of(Collection<CompilationUnit> units) {
		return new SourceMethods(units);
	}

	/**
	 * The methods of the files, collected on the first call.
	 *
	 * @return the methods
	 */
	private List<Method> methods() {
		if (methods == null) {
			List<Method> collected = new ArrayList<>();
			for (CompilationUnit unit : units) {
				for (MethodDeclaration declaration : unit.findAll(MethodDeclaration.class)) {
					methodOf(declaration).ifPresent(collected::add);
				}
			}
			methods = collected;
		}
		return methods;
	}

	/**
	 * The entry for one declared method, if its declaration can be resolved.
	 *
	 * @param declaration the method declaration
	 * @return the entry, or empty
	 */
	private static Optional<Method> methodOf(MethodDeclaration declaration) {
		try {
			String declaringType = declaration.findAncestor(TypeDeclaration.class)
					.flatMap(type -> ((TypeDeclaration<?>) type).getFullyQualifiedName()).orElse("");
			ResolvedMethodDeclaration resolved = declaration.resolve();
			return Optional.of(new Method(declaration.getNameAsString(), declaration.getParameters().size(),
					declaration.getParameters().stream().anyMatch(parameter -> parameter.isVarArgs()), declaringType,
					resolved.getQualifiedSignature(), resolved));
		} catch (RuntimeException e) {
			LOG.debug("Left out a method whose declaration cannot be resolved: {}", declaration.getNameAsString(), e); //$NON-NLS-1$
			return Optional.empty();
		}
	}

	/**
	 * The names of the methods a call might reach: same name, a parameter count
	 * that takes the arguments, and, if given, declared in one of the types.
	 *
	 * @param name           the method name
	 * @param arguments      the number of arguments, or -1 for any number
	 * @param declaringTypes the full names of the types to search, or null for all
	 * @return the qualified signatures of the matching methods
	 */
	List<String> matching(String name, int arguments, Set<String> declaringTypes) {
		return methods().stream().filter(method -> method.name().equals(name))
				.filter(method -> takes(method.parameters(), method.varargs(), arguments))
				.filter(method -> declaringTypes == null || declaringTypes.contains(method.declaringType()))
				.map(Method::signature).toList();
	}

	/**
	 * The declarations of the methods with the given signatures.
	 *
	 * @param signatures the qualified signatures, as {@link #matching} gives them
	 * @return the resolved declarations
	 */
	List<ResolvedMethodDeclaration> declarations(List<String> signatures) {
		return methods().stream().filter(method -> signatures.contains(method.signature())).map(Method::declaration)
				.toList();
	}

	/**
	 * Whether a method or constructor with this many parameters takes a call with
	 * this many arguments: a varargs one takes at least one fewer, any other
	 * exactly as many.
	 *
	 * @param parameters the number of parameters
	 * @param varargs    whether the last parameter is varargs
	 * @param arguments  the number of arguments, or -1 for any number
	 * @return true if the call fits
	 */
	static boolean takes(int parameters, boolean varargs, int arguments) {
		return arguments < 0 || (varargs ? arguments >= parameters - 1 : arguments == parameters);
	}

	/**
	 * One declared method.
	 *
	 * @param name          its simple name
	 * @param parameters    its number of parameters
	 * @param varargs       whether its last parameter is varargs
	 * @param declaringType the full name of the nearest named type around it, or
	 *                      the empty text for a method of a local class
	 * @param signature     its qualified signature, the name of its node in the
	 *                      call graph
	 * @param declaration   its resolved declaration
	 */
	private record Method(String name, int parameters, boolean varargs, String declaringType, String signature,
			ResolvedMethodDeclaration declaration) {
	}
}

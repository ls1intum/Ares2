package de.tum.cit.ase.ares.api.ast.model;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.apiguardian.api.API;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;

/**
 * Finds the classes, interfaces, enums and records of the student's files the
 * recursion check has already read and checked, and nothing else, so no file
 * the check refused or never saw can stand in for one of them.
 */
@API(status = API.Status.INTERNAL)
final class CheckedSourcesTypeSolver implements TypeSolver {

	/**
	 * The checked type declarations, by their full name, nested types included.
	 */
	private final Map<String, TypeDeclaration<?>> declarations = new HashMap<>();

	/**
	 * The solver this one is part of, which may be null.
	 */
	private TypeSolver parent;

	/**
	 * Adds every top-level and member type declared in the checked files; local
	 * types have no full name of their own. Two declarations with the same full
	 * name are refused, since the compiler would refuse them too.
	 *
	 * @param units the checked files
	 * @throws SourceFileRejectedException if two files declare the same type
	 */
	void addAll(Collection<CompilationUnit> units) {
		for (CompilationUnit unit : units) {
			for (TypeDeclaration<?> declaration : unit.findAll(TypeDeclaration.class,
					CheckedSourcesTypeSolver::isNamed)) {
				declaration.getFullyQualifiedName().ifPresent(name -> add(name, declaration));
			}
		}
	}

	/**
	 * Whether a type is declared at the top of a file or as a member of another
	 * type, and so can be named from elsewhere.
	 *
	 * @param declaration the declaration
	 * @return true unless it is local to a method or block
	 */
	private static boolean isNamed(TypeDeclaration<?> declaration) {
		return declaration.getParentNode()
				.filter(parent -> parent instanceof CompilationUnit || parent instanceof TypeDeclaration).isPresent();
	}

	/**
	 * Adds one declaration under its full name, refusing a second one.
	 *
	 * @param name        the full name
	 * @param declaration the declaration
	 * @throws SourceFileRejectedException if the name is already taken
	 */
	private void add(String name, TypeDeclaration<?> declaration) {
		TypeDeclaration<?> earlier = declarations.putIfAbsent(name, declaration);
		if (earlier != null) {
			throw new SourceFileRejectedException(
					localized("ast.source.duplicate.type", name, fileOf(earlier), fileOf(declaration)));
		}
	}

	/**
	 * The file a declaration was read from, as the check reached it.
	 *
	 * @param declaration the declaration
	 * @return the file, or the empty text if unknown
	 */
	private static String fileOf(TypeDeclaration<?> declaration) {
		return declaration.findCompilationUnit().flatMap(CompilationUnit::getStorage)
				.map(storage -> String.valueOf(storage.getPath())).orElse("");
	}

	/**
	 * {@inheritDoc}
	 */
	@Override
	public TypeSolver getParent() {
		return parent;
	}

	/**
	 * {@inheritDoc}
	 */
	@Override
	public void setParent(TypeSolver parent) {
		this.parent = parent;
	}

	/**
	 * Finds a checked declaration by its full name.
	 *
	 * @param name the full name
	 * @return the solved declaration, or an unsolved reference
	 */
	@Override
	public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveType(String name) {
		return Optional.ofNullable(declarations.get(name))
				.map(declaration -> SymbolReference.solved(JavaParserFacade.get(this).getTypeDeclaration(declaration)))
				.orElseGet(SymbolReference::unsolved);
	}

	/**
	 * Modules are not looked up here, so nothing is found.
	 *
	 * @param qualifiedModuleName the module
	 * @param simpleTypeName      the type
	 * @return an unsolved reference
	 */
	@Override
	public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveTypeInModule(String qualifiedModuleName,
			String simpleTypeName) {
		return SymbolReference.unsolved();
	}
}

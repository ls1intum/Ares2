---
title: "Testing for Recursion"
sidebar_position: 6
description: "Requiring or ruling out recursive calls with UnwantedRecursionAssert."
---

:::tip[Simple Story]
The instructions on this page are about one way of answering. A pupil solves the question by
asking themselves a smaller version of it, or by asking another pupil who asks them back.

No single word shows that. So while marking by the grading instructions, the teacher reads what
the pupils wrote, follows who asks whom, and looks for a chain that leads back to where it
started. The instructions say whether such a chain has to be there or must not be.

When a chain has to be there, any chain counts, even one in a pupil the question does not
concern. The head teacher can name the pupil it has to start from.

[Who is who](/instructor/who-is-who)
:::

## Position in the example test class

Red marks the test method this page documents. Every page in this section shows the same example
class, so reading them in order walks it from top to bottom.

```java title="src/test/java/org/example/PenguinStructureTest.java (Maven)"
package org.example;

import com.github.javaparser.ParserConfiguration.LanguageLevel;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.ast.asserting.UnwantedNodesAssert;
import de.tum.cit.ase.ares.api.ast.asserting.UnwantedRecursionAssert;
import de.tum.cit.ase.ares.api.ast.type.ClassType;
import de.tum.cit.ase.ares.api.ast.type.ConditionalType;
import de.tum.cit.ase.ares.api.ast.type.ExceptionHandlingType;
import de.tum.cit.ase.ares.api.ast.type.LoopType;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;

/** One check per family. A real exercise keeps only the checks its task needs. */
@Policy(value = "src/test/resources/SecurityPolicy.yaml", withinPath = "classes/org/example")
public class PenguinStructureTest {

    /** Checks that the source contains no if, no ?: and no switch. */
    @PublicTest
    void usesNoConditionals() {
        UnwantedNodesAssert.assertThatProjectSources()
                .withinPackage("org.example")
                .withLanguageLevel(LanguageLevel.JAVA_17)
                .excludeMainMethod()
                .hasNo(ConditionalType.ANY);
    }

    /** Checks that the source contains no for, no for-each, no while and no do-while. */
    @PublicTest
    void usesNoLoops() {
        UnwantedNodesAssert.assertThatProjectSources()
                .withinPackage("org.example")
                .withLanguageLevel(LanguageLevel.JAVA_17)
                .excludeMainMethod()
                .hasNo(LoopType.ANY);
    }

    /** Checks that the source contains no assert, no throw and no catch. */
    @PublicTest
    void usesNoExceptionHandling() {
        UnwantedNodesAssert.assertThatProjectSources()
                .withinPackage("org.example")
                .withLanguageLevel(LanguageLevel.JAVA_17)
                .excludeMainMethod()
                .hasNo(ExceptionHandlingType.ANY);
    }

    /** Checks that the source declares no class and no record inside a body of code. */
    @PublicTest
    void declaresNoLocalClassesOrRecords() {
        UnwantedNodesAssert.assertThatProjectSources()
                .withinPackage("org.example")
                .withLanguageLevel(LanguageLevel.JAVA_17)
                .excludeMainMethod()
                .hasNo(ClassType.ANY);
    }

// policy-focus-start
    /** Checks that the source contains at least one recursive chain of calls. */
    @PublicTest
    void solvesRecursively() {
        UnwantedRecursionAssert.assertThatProjectSources()
                .withLanguageLevel(LanguageLevel.JAVA_17)
                .hasRecursion();
    }
// policy-focus-end
}
```

The example uses the Maven layout. For Gradle, write
`withinPath = "classes/java/main/org/example"`, and set `value` to wherever your policy file
lives. `PenguinStructureTest` has to appear in `theFollowingClassesAreTestClasses` of that
policy, as [the overview](./what-is-an-ast-check.md#before-you-write-one) explains.

## Methods

Implemented by `UnwantedRecursionAssert` in
[`ast/asserting/UnwantedRecursionAssert.java`](https://github.com/ls1intum/Ares2/blob/main/src/main/java/de/tum/cit/ase/ares/api/ast/asserting/UnwantedRecursionAssert.java).
The abstract syntax tree (AST) check builds a call graph from the source: one node per method, one
edge per call inside it.

| Method | What it does | Example |
| --- | --- | --- |
| `hasRecursion()` | Fails with "Wanted recursion not found" when no chain of calls leads back to the method it started from | `.hasRecursion()` |
| `hasNoRecursion()` | Fails when such a chain exists, whether a method calls itself or several methods call one another, across classes too | `.hasNoRecursion()` |
| `startingWithMethod(String)` | Counts only the chains that the named method reaches | `.startingWithMethod("org.example.Penguin.countLetters(java.lang.String)")` |
| `excludeMethods(String...)` | Leaves the calls inside the named methods out of the graph, so a chain through them no longer counts | `.excludeMethods("org.example.Penguin.debugPrint(java.lang.String)")` |

A method name for `startingWithMethod` and `excludeMethods` takes the form of the package, the
class, the method and its parameter types in brackets, every type written out in full. A name in
any other form fails the test with "does not match the regular expression".

## Notes

- `hasRecursion()` without `startingWithMethod` accepts any recursive method in the folder, a helper
  the task does not concern included. Name the method the task asks about when that matters.
- A call inside a lambda in the method body counts, and so does a method reference such as
  `this::count`. A constructor counts as well: creating an object with `new Node(...)` or
  `Node::new` calls it, and it calls whatever its field initialisers and its implicit `super()`
  call reach. A call through an interface or an abstract method does not lead on to the methods
  that override it.
- The check reads the calls written in the source, not the calls that run. A method that only
  refers to itself, as in `Runnable r = this::f;` inside `f`, satisfies `hasRecursion()`, as a
  call in a branch that never runs does.
- Where the parser cannot tell which method or constructor a call means, the call counts for every
  one of that name in the student code that takes its arguments. For a method, the check looks at
  the type the call is made on and its supertypes, and at every class if that type is unknown. For
  a call without one, it looks at the classes around the call and theirs, and at every class if
  those hold none. That can report a chain that never runs. For example,
  `map.computeIfAbsent(k, x -> new ArrayList<>()).add(v)` in a constructor or field initialiser counts as a call to every `add` with one parameter, so a
  data-structure exercise whose own `add` creates that class reports recursion. The name rules
  below often keep `excludeMethods` from naming such a method, so check that exercise with a
  functional test instead.
- A call on the result of a library method that takes several kinds of numbers, as in
  `Arrays.stream(numbers).sum()` with an `int[]`, counts as a library call, and so do further calls
  in that chain. If the chain gets one of the student's own objects, or something Ares cannot
  identify, a later call in it counts for every method of that name in the student's code.
- A method reference such as `this::f` counts for the overload of `f` that fits its target
  interface. Ares reads this interface from the code around the reference, such as a variable, a
  cast, a `return`, a container type or a called method. If the interface stays unknown, the
  reference counts for every overload. One case is a container handed
  to another call, as in `list.addAll(List.of(this::f))`. Another is a generic method such as
  `<T, R> R apply(Function<T, R> f, T value)`. The call `apply(this::f, 1)` inside an overload of `f`
  is then reported. Assigning the reference to a variable first avoids this. If the type of the object before
  `::` stays unknown, the methods that hold the reference do not count.
- `startingWithMethod` and `excludeMethods` reject a name with a parameter of a primitive type such
  as `int`, and a name with more than one parameter. Neither of them can therefore name
  `fib(int)` today. Use them for methods without parameters or with one parameter of a reference
  type.
- `withinPackage(...)` narrows the files the parser reads. A class outside the package is then known
  only in its compiled form, so a chain through its methods is not followed. Leave it out of a
  recursion check and let `assertThatProjectSources()` read the whole source folder, as the example
  does.
- Two local classes of the same name, declared in different methods of one class, count as one
  class, so their calls can form a chain that never runs.
- A call inside a method of an anonymous class counts for the method or constructor that creates
  the anonymous class, even if nothing calls that method. The parser gives an anonymous class a
  new name each time it looks at it, so the check cannot follow a call into such a method.
- A file the parser cannot read fails `hasRecursion()` and `hasNoRecursion()` alike, as
  [the overview](./what-is-an-ast-check.md#notes) explains. Two files that declare the same class
  fail them too.
- The failure message names each method in the chain with its position. The file name it shows is
  the source folder followed by the class name, without the package folders in between.

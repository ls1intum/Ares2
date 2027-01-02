---
title: "Policy Configuration"
sidebar_position: 5
description: "The security-policy.yaml file and the eight supported programming language configurations."
---

:::tip[Simple Story]
This page is where the head teacher writes the rule sheet. It lists what a pupil is allowed to
do, and the teacher refuses anything it leaves out.

The strictest rule sheet is one written out with nothing allowed. A blank page is not strict:
the teacher does not accept it at all. A time limit written on the rule sheet bounds nothing
yet; only the teacher's stopwatch does.

[Who is who](/instructor/who-is-who)
:::

Ares 2 security enforcement is driven by a central configuration file. It defines how the
supervised program is built, analysed and instrumented, as well as which resources and
operations are permitted at runtime.

Both [Precompile and Postcompile](precompile-or-postcompile.md) mode rely on this
configuration.

You can create the file manually, or with [Ares2UI](https://github.com/ls1intum/Ares2UI).

:::tip[Full reference]
This page introduces the format. For every supported option and how each is enforced, see the
[Security Policy Manual](/contributor/subsystems/policy/security-policy-manual).
:::

## Example configuration

The file has two main parts: metadata describing the supervised code, and resource access
rules that define the sandbox policy.

```yaml
thisPolicyFileCompliesToThePolicyVersion: 2
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_WALA_AND_ASPECTJ
  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.ase.aresUI"
  theMainClassInsideThisPackageIs: "Main"

  theFollowingClassesAreTestClasses:
    - "de.tum.cit.ase.example.ExampleTest"

  theFollowingResourceAccessesArePermitted:

    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "pom.xml"
        readAllFiles: true
        overwriteAllFiles: true
        createAllFiles: true
        executeAllFiles: false
        deleteAllFiles: false

    regardingNetworkConnections:
      - onTheHost: "www.example.com"
        onThePort: 80

    regardingCommandExecutions:
      - executeTheCommand: "ls"
        withTheseArguments:
          - "-l"

    regardingThreadCreations:
      - createTheFollowingNumberOfThreads: 10
        ofThisClass: "java.lang.Thread"

    regardingPackageImports:
      - importTheFollowingPackage: "java.util"

    regardingTimeouts:
      - timeout: 120000
```

## Field reference

| Field | Meaning |
| --- | --- |
| `thisPolicyFileCompliesToThePolicyVersion` | The policy format the file is written against. A root field rather than a member of `regardingTheSupervisedCode`. Must be `1` or `2`; Ares refuses a file that omits it. Version `2` adds [other network rules](/instructor/policy-reference/network-system-access#the-two-formats) and settings for the behaviour of the tests. |
| `theFollowingProgrammingLanguageConfigurationIsUsed` | Selects the processing pipeline (build system, static analysis tool and dynamic analysis backend). See the table below. |
| `theSupervisedCodeUsesTheFollowingPackage` | The root package containing all student code to be supervised. If `@Policy` names a `withinPath`, this package must hold every class below that folder. Without a `withinPath`, Ares refuses a compiled class outside this package, see [below](#classes-outside-the-supervised-package). |
| `theMainClassInsideThisPackageIs` | The simple name of the main class of the student code. Ares checks only that it is a valid Java type name, and no check reads it: the call graph starts from every method of the student classes. A name that matches no class therefore changes nothing. |
| `theFollowingClassesAreTestClasses` | Test classes that execute student code. These are trusted and not sandboxed. Ares sandboxes an unlisted test class, helper class or superclass inside the supervised package like student code, constructor and setup and teardown methods included. |
| `regardingFileSystemInteractions` | Which paths the student code may interact with, and which operations (read, create, overwrite, execute, delete) are allowed. |
| `regardingNetworkConnections` | Hosts and ports the student program may connect to. |
| `regardingNetworkListeners` | Ports the student program can wait on for connections. Optional, and only in version `2`. |
| `regardingCommandExecutions` | System commands the supervised program may execute. |
| `regardingThreadCreations` | Thread creation limits and allowed thread classes. |
| `regardingPackageImports` | External packages the supervised code may import, including the packages of its type annotations such as `@NonNull`. |
| `regardingTimeouts` | The execution budget for supervised code, in milliseconds. Parsed and validated, but not dispatched from the in-process path today; see [Resource Limits](../policy-reference/resource-limits.md). |

:::warning[Everything is default-deny]
Any resource not listed is denied. An empty list such as `regardingNetworkConnections: [ ]`
forbids all network access.
:::

:::note[Setup code and the class policy]
Ares restricts student code that runs from a field initialiser, a constructor, `@BeforeEach` or
`@AfterEach`, not only from the test method. The `@Policy` on the test method covers a test
instance created for that method. A `@BeforeAll`, an `@AfterAll` and an instance shared by the
whole class (`@TestInstance(PER_CLASS)`) run before any method policy is known, so Ares restricts
them only when the test class itself carries `@Policy`. `@BeforeAll` and `@AfterAll` need
`@Public` or `@Hidden` on the class as well.

The argument source of a parameterised test, such as a `@MethodSource` method, runs under the
policy of that test, even for arguments it builds between two invocations. The same holds for
arguments JUnit closes after an invocation and for the tests a `@TestFactory` stream builds after
the factory has returned. The argument source of a `@ParameterizedClass` and the static
initialiser of a test class are class phases: Ares restricts them under the `@Policy` of the
class when the class carries `@Public` or `@Hidden` as well. The static initialiser escapes this,
and the time limit of the class, if something initialises the class before Ares sees it. JUnit does so for a class with a static
`@RegisterExtension` or `@ExtendWith` field, and an extension registered before Ares can too.
If Ares cannot apply the policy of the class, for example because the static check refuses the
student code, every test under that policy fails with the reason. A static `@TempDir` or
`@AutoClose` field can then still make JUnit run the initialiser unrestricted before those tests
fail.

Ares itself does not run the initialiser of a class whose hidden tests all still wait for their
deadline. JUnit or other code that uses the class earlier can still run it, for example for such a
field. Avoid such fields in a hidden test class.

A thread that starts before its test, in a field, a constructor or `@BeforeAll`, keeps the
allowances of that phase until Ares applies the policy of the next test. A set-up or set-down
without a policy runs unrestricted, with one limit. Once an Ares test has run, Ares can refuse a
parallel stream or another shared thread pool there, because Java reuses threads from before. Put
the `@Policy` on the class to give the set-up and the set-down their own allowances.

Once a test has ended, Ares refuses everything the policy restricts to code the test left running,
such as a thread or a shutdown hook. Between two tests of a parameterised test, a parameterised
class or a test factory with a policy, such code gets the allowances of that container instead,
until the container ends. An extension of your own that runs between two of these tests, such as an
`AfterEachCallback`, gets the allowances of the container as well.

Ares does not guard a later test without `@Public` or `@Hidden`, or one with a deactivated policy.
While that test runs, or a whole class without any Ares test, Ares checks only threads that were
made during a supervised test or its guarded set-up. It checks as well a thread on which a
set-up or clean-up still runs after its time limit, and one of your own to which an extension of
yours moved a guarded set-up. Such a thread keeps the allowances from before:
none after a test has ended, those of the container inside a container, and those of a
guarded `@BeforeAll` before the first test of its class. So a helper thread or an executor made in
a supervised test can be refused when a later unguarded test runs student code on it. That includes
a helper thread Java makes only once, such as the one behind `CompletableFuture.orTimeout`. Give
that later test an Ares annotation and a policy that allows what this code does.

Some code left over is still unchecked while an unguarded test runs:

- a task in the common pool
- a thread made outside every supervised phase, even if a supervised test used it
- a thread made while no supervised test runs, if it inherits nothing from a left-over thread. A
  pool can make one without any thread allowance, for example to replace a worker after a task
  failed. It inherits nothing if it was made so, or if its maker inherited nothing itself
- code the unguarded test calls itself, such as an exchanged `System.out`

Such code stays checked if every test that runs after student code has an Ares annotation and an
active policy. The flag `--add-opens java.base/java.lang=ALL-UNNAMED` from the set-up pages lets
Ares see when a thread was made. Without it, Ares checks each other thread that inherits nothing
from the thread JUnit runs on, or that was made before the last supervised test ended. A thread the
unguarded test makes in the usual way stays unchecked.
:::

## Classes outside the supervised package

Ares checks the classes of the supervised package only. A class beside it, such as `org.evil.Evil`
next to `org.example`, runs outside these checks. With a policy whose `@Policy` names no
`withinPath`, Ares therefore refuses every test if the compiled production output holds a class
outside the supervised package. The refusal names the class. Ares refuses a class without a package
as well, such as a `Scratch.java` a student left in the source folder. Generated sources and further
source folders count too, since the build compiles them to the same output, and so does a `.class`
file you keep as a resource. The check leaves out Ares' own packages, the test classes the policy
names, and package and module descriptors.

Ares looks in `target/classes` for Maven. For Gradle it looks in the `main` folder of each language
below `build/classes` and in `build/resources/main`. It does not read the output of other modules.
Ares analyses the output of Java only. Among the resources of a Gradle project, it therefore refuses
a `.class` file of the supervised package as well. An exact copy of a class in the output of Java is
no problem.

Precompile mode checks the same before the first test. If it finds such a class, no test runs at all
and the message names the class.

If your exercise has such a class of your own, choose one of these ways:

- Move it below the supervised package, for example to `org.example.helper`. Ares then supervises
  it like student code.
- Name a common parent in `theSupervisedCodeUsesTheFollowingPackage`, for example `org.example` for
  `org.example.student` and `org.example.helper`, and leave `withinPath` out. Ares refuses a parent
  such as `org` or `com`, which holds the packages of JUnit and other libraries as well.
- Keep it with the tests, if only the tests use it.
- Provide it as a library, a dependency of the exercise that students cannot change.

### Accept such classes with `withinPath`

Some exercises hold several packages on purpose, and each test gives one of them other permissions.
Name the folder of the tested package in `withinPath` then. Ares checks the classes in that folder
before the test and accepts classes outside it:

```java
@Policy(value = "reader.yaml", withinPath = "classes/java/main/org/example/reader")
```

The path starts with `classes/java/main/` for Gradle and with `classes/` for Maven. A class inside
the folder must still lie in the supervised package, so Ares still finds a misspelt package.

:::warning
With `withinPath` set, Ares does not guarantee to check any class outside that folder, neither before
the tests nor while they run. This includes a class of the supervised package, for example a `.class`
file a student adds to the resources of a Gradle project. Leave `withinPath` out unless you need it.
:::

Precompile does not read `withinPath` and always refuses such classes.

`theFollowingClassesAreTestClasses` is no way out for such a class, because Ares looks for the
classes listed there in the compiled test output.

## Keep the output folders

Before the first test, Ares reads the compiled production classes: in `target/classes` for Maven and
in `build/classes/java/main` for Gradle. A build can write its classes elsewhere. If the tests
take classes from a folder of the project Ares does not know, Ares cannot check them. It then refuses
the run, with and without a policy, and the message names both folders.

- **Maven:** keep the default output folders. If you remove a setting that moved them, run
  `mvn clean test` once, so that no class of an earlier build stays behind.
- **Gradle:** keep the default output folders, or apply `GradleSourceRoots.gradle`, which tells Ares
  the folders in use. See
  [Report the source folders](./postcompile/gradle.md#report-the-source-folders-for-tests-without-a-policy).
- **Precompile:** always keep the default output folders.

Further Gradle source sets, such as `integrationTest`, can stay on the class path of the tests. So can
another module of the build, if it is on the class path as a JAR or its folder lies outside the project.
With Gradle, use the JAR, which `project(':lib')` gives you. On an empty submission, Ares refuses a
class folder outside the project, because Gradle then leaves the output folder off the class path.

Ares still runs your tests on an empty submission, because students can hand in an empty repository
and still need feedback. In Postcompile with Gradle, this needs `GradleSourceRoots.gradle`, and with a
policy the default output folders as well.

## Supported programming language configurations

Ares 2 currently supports eight Java-based configurations, formed by combining three
orthogonal dimensions:

1. **Build system**
   - Maven
   - Gradle

2. **Static analysis and structural validation**
   - **ArchUnit**: validates the architectural structure of the supervised codebase and
     ensures that forbidden packages, imports and dependencies cannot be referenced.
   - **T. J. Watson Libraries for Analysis (WALA)**: performs static call-graph and data-flow analysis to detect disallowed code
     paths before execution.

3. **Dynamic analysis backend**
   - **AspectJ**: uses aspect-oriented programming to intercept method calls at runtime and
     block access to specified operations.
   - **Instrumentation application programming interface (API)**: uses a Java agent (Byte Buddy) to instrument bytecode at runtime
     and block access to specified operations.

The resulting matrix contains eight modes:

- `JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ`
- `JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION`
- `JAVA_USING_MAVEN_WALA_AND_ASPECTJ`
- `JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION`
- `JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ`
- `JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION`
- `JAVA_USING_GRADLE_WALA_AND_ASPECTJ`
- `JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION`

Each mode determines how the submission is statically analysed (ArchUnit or WALA), how the
project is built (Maven or Gradle), and how the bytecode is instrumented at runtime (AspectJ
or Java agent).

This field must be set correctly. It controls the entire supervision pipeline and is required
for both precompile and postcompile mode.

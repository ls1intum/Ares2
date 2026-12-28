---
title: "Package Overview"
sidebar_position: 1
description: "Conceptual overview of every package under de.tum.cit.ase.ares.api."
---

:::tip[Simple Story]
This page walks through the whole school one part at a time. Many parts have a place in the
story: the rule sheet, the teacher clearing the desks and watching, and the instructions
forbidding certain words. So do the special examination room, the pupils answering out loud and
the teacher telling a pupil off for a broken rule. The remaining parts are tools the rest
share, and have no place in the story.

Each part gets a sentence or two, so you know where to look before you read further.

[Who is who](/instructor/who-is-who)
:::

This document provides a high-level conceptual overview of each package in `src/main/java/de/tum/cit/ase/ares/api/`.

---

## `aop`: Aspect-Oriented Programming Security Enforcement

This package implements **runtime security enforcement** via aspect-oriented programming. It intercepts method calls that access the file system, network, command line, or thread management and blocks unauthorised operations according to a security policy.

Two AOP modes are supported (defined in the `AOPMode` enum):

- **INSTRUMENTATION**: Byte Buddy-based load-time weaving via a Java agent (`JavaInstrumentationAgent`)
- **ASPECTJ**: compile-time weaving via AspectJ `.aj` files

The abstract `AOPTestCase` class aggregates four dedicated extractors (file system, network system, command system, thread system), one for each guarded subsystem, which derive the set of permitted operations from the active security policy:

| Sub-Package | Responsibility |
|---|---|
| `fileSystem/` | Extracts permitted file paths and action levels |
| `networkSystem/` | Extracts permitted hosts, ports, and connection operations |
| `commandSystem/` | Extracts permitted commands and arguments |
| `threadSystem/` | Extracts permitted thread creation limits |
| `resourceLimits/` | Extracts execution timeout limits (tightest timeout in milliseconds); separate from the four `AOPTestCase` extractors |
| `java/aspectj/` | AspectJ pointcut and advice definitions (`.aj` files) |
| `java/instrumentation/` | Byte Buddy agent, advice toolboxes, and pointcut definitions |
| `java/javaAOPModeData/` | CSV-based configuration data loaders |
| `java/javaAOPTestCaseToolbox/` | Helper classes for test-case generation |

`JavaAOPTestCaseSettings` stores active restrictions in static fields and is synchronised across the application and bootstrap class loaders via reflection.

**Key design patterns:** Strategy (extractors), Template Method (`AOPTestCase`), Abstract Factory (AOP mode variants).

---

## `architecture`: Static Architecture Analysis

This package performs **static code analysis** to verify that student code does not use forbidden APIs or packages. Two analysis back-ends are available (selected via the `ArchitectureMode` enum):

- **ArchUnit** (`java/archunit/`): rule-based package and class checks, including a custom `TransitivelyAccessesMethodsCondition`
- **T. J. Watson Libraries for Analysis (WALA)** (`java/wala/`): whole-programme call-graph construction (`CustomCallgraphBuilder`) with rule checking via `WalaRule` (forward BFS from entry points plus a per-sink reverse walk, with false-positive classification in `WalaPathClassification`); `ReachabilityChecker` and `CustomDFSPathFinder` remain as legacy helpers

The abstract `ArchitectureTestCase` holds `JavaClasses`, a `CallGraph`, and permitted `PackagePermission` sets.

| Sub-Package | Responsibility |
|---|---|
| `java/archunit/` | ArchUnit-based architecture rule checks and custom conditions |
| `java/wala/` | WALA-based call-graph construction and reachability analysis |

The supported check categories are: `FILESYSTEM_INTERACTION`, `NETWORK_CONNECTION`, `COMMAND_EXECUTION`, `THREAD_CREATION`, `PACKAGE_IMPORT`, `TERMINATE_JVM`, `REFLECTION`, `SERIALIZATION`, `CLASS_LOADING`, `NATIVE_CODE`, `AGENT_ATTACH`, `ENVIRONMENT_ACCESS`, `MODULE_SYSTEM`, `JNDI_INJECTION`.

**Key design patterns:** Abstract Factory (ArchUnit/WALA as concrete products), Strategy (analysis back-ends).

---

## `ast`: AST-Based Code Analysis

This package uses **JavaParser** for abstract-syntax-tree analysis of student source files. It detects undesired syntactic constructs such as specific loop types, conditionals, exception-handling patterns, or forbidden recursion.

| Sub-Package | Responsibility |
|---|---|
| `asserting/` | Fluent AssertJ-style assertions (`UnwantedNodesAssert`, `UnwantedRecursionAssert`) |
| `model/` | abstract syntax tree (AST) node models (`JavaFile`, `RecursionCheck`, `MethodCallGraph`) |
| `type/` | Category enums for AST node types (`LoopType`, `ConditionalType`, `ExceptionHandlingType`, `ClassType`) |

`UnwantedNodesAssert` and `UnwantedRecursionAssert` provide a fluent application programming interface (API) for specifying which syntactic constructs should be absent from student submissions.

**Key design patterns:** Strategy (node-type categories), Fluent API (AssertJ style).

---

## `buildtoolconfiguration`: Build Tool Configuration

This package abstracts **Maven and Gradle build configurations**. The `BuildMode` enum provides build-directory paths, template references (e.g. `pom.xml` header/footer vs. `build.gradle`), and output paths depending on the active build tool.

| Class | Purpose |
|---|---|
| `BuildMode` | Enum providing build directories, template paths, and output file names per build tool |
| `BuildToolConfiguration` | Marker interface serving as an extension point |
| `GradleReportedSourceRoots` | Reads the source and output folders Gradle reports to the test run through `GradleSourceRoots.gradle` |

`BuildMode` centralises the differences between Maven and Gradle so that the rest of the framework can operate in a build-tool-agnostic manner.

**Key design patterns:** Strategy (build mode variants).

---

## `context`: Test Context Management

This package provides an **adapter layer** over JUnit Jupiter's `ExtensionContext`. The `TestContext` interface exposes the current test method, test class, test instance, and display name in a framework-agnostic way.

| Class | Purpose |
|---|---|
| `AresContext` | Abstract base class wrapping a `TestContext` |
| `TestContext` | Adapter interface for JUnit 5 test context (method, class, instance, display name) |
| `TestContextUtils` | Static utilities for finding annotations in the class hierarchy (repeatable-annotation-aware) |
| `TestType` | Enum distinguishing `PUBLIC` and `HIDDEN` tests for Artemis visibility |

`TestContextUtils` traverses the class hierarchy and supports repeatable annotations, ensuring that inherited annotations are correctly resolved.

**Key design patterns:** Adapter (framework-agnostic test context).

---

## `dynamic`: Dynamic Reflection API

This package offers a **type-safe reflection API** for testing. It allows dynamic loading, inspection, and invocation of classes, methods, constructors, and fields with localised error messages. In contrast to raw `java.lang.reflect`, the API provides lazy loading, existence checks (`exists()`), and fluent chaining, which is useful for testing student code without compile-time dependencies.

| Class | Purpose |
|---|---|
| `DynamicClass<T>` | Lazy class loading with existence checks |
| `DynamicMethod<T>` | Type-safe method invocation via `invokeOn()` |
| `DynamicConstructor<T>` | Constructor invocation via `newInstance()` |
| `DynamicField<T>` | Field access via typed getters/setters |
| `Check` | Enum for modifier validation (STATIC, FINAL, PUBLIC, etc.) |
| `Checkable` | Interface with `exists()` and `check()` |

`DynamicClass` serves as the entry point: once a class is resolved, methods, constructors, and fields can be looked up from it using a fluent API.

**Key design patterns:** Wrapper/Decorator (around Java Reflection), Fluent API.

---

## `internal`: Internal Infrastructure Utilities

This package contains **internal infrastructure classes** not intended for public consumption. It provides privileged invocation, configuration generation, test guarding, timeout enforcement, I/O extension logic, and reporting utilities.

| Class | Purpose |
|---|---|
| `BlacklistedInvoker` | Executes privileged lambdas/callables whose stack frames appear on the blacklist |
| `ConfigurationUtils` | Resolves retained non-policy annotations for output and exception reporting |
| `TestGuardUtils` | Pre- and post-test guard logic |
| `TimeoutUtils` | Timeout computation and strict-timeout enforcement |
| `IOExtensionUtils` | I/O extension helper logic |
| `ReportingUtils` | Test reporting helper logic |
| `RefusalSink` | Collects the actions Ares refuses while one test runs |
| `PrivilegedException` | Wrapper for exceptions thrown during privileged execution |

The `sanitization/` sub-package (18 classes) cleanses `Throwable` instances to prevent security-relevant information from leaking through stack traces and error messages. A chain of type-specific sanitisers (`SpecificThrowableSanitizer` implementations) handles `AssertionFailedError`, `MultipleFailuresError`, `ExceptionInInitializerError`, and others.

**Key design patterns:** Chain of Responsibility (sanitiser chain), Strategy (type-specific sanitisers).

---

## `io`: Console I/O Testing

This package enables testing of **console input and output** (`System.in` / `System.out` / `System.err`). The central `IOTester` class provides `System.in` with the lines of a test and captures the output, so that expected inputs can be fed to the programme and produced outputs can be asserted against.

At the first Ares call, `PermanentConsoleStreams` sets one permanent stream each as `System.in`, `System.out` and `System.err`. A test only switches where these read from and write to: the console between tests, the provided lines and the capture of the running test during one. A reference to `System.out` that code kept from that point on therefore writes into the capture and output limit of the test running when the code uses it. In the same way, a scanner in a static field reads the lines of that test. Such a scanner still holds text it had already read ahead in an earlier test, and once the code closes the scanner itself, it stays closed. `System.in.available()` and `BufferedReader.ready()` report the next provided line. Only a reader of Java itself that asks while it reads gets 0 after each line, so it takes one line at a time and leaves the rest to the next reader. Software outside Ares, such as JUnit's own output capture, can set `System.out` to something else in between. While a test runs, Ares sets the permanent stream back and uses that stream as the console. Text that such a console writes back into the permanent stream at once, on the same thread, goes to the console Ares found first. In the same way, a `System.in` set by other software that reads from the permanent stream gets the input of that first console between tests. When a test ends, Ares sets that stream back as well, so the other software can take it away again. A reference kept before the first Ares call still points at the console.

| Class | Purpose |
|---|---|
| `IOTester` | Installs/uninstalls test streams; thread-safe |
| `PermanentConsoleStreams` | Sets and keeps the permanent `System.in`, `System.out` and `System.err` |
| `SwitchableInputStream` | The permanent input stream, which reads from the console or the lines of the current test |
| `SwitchablePrintStream` | A permanent output stream, which writes to the console or the current capture |
| `IOManager<T>` | Strategy interface for I/O test lifecycle |
| `IOTesterManager` | Default `IOManager` implementation backed by `IOTester` |
| `InputTester` / `OutputTester` | Management of expected inputs and output assertions |
| `TestInStream` / `TestOutStream` | Test stream for `System.in`, capture of `System.out`/`err` |
| `Line` / `StaticLine` / `DynamicLine` | Models for input/output lines (static text or callback-based) |

`IOTester` is thread-safe: all static methods (`isInstalled()`, `installNew()`, `uninstallCurrent()`) are synchronised, and a volatile flag tracks the installation state.

**Key design patterns:** Strategy (`IOManager` interface), Decorator (stream wrapping), Observer/Callback (`LineAcceptor`, `LineProvider`).

---

## `jupiter`: JUnit Jupiter Integration

This package integrates Ares with **JUnit Jupiter**. It is the primary test-framework binding and defines the most commonly used annotations.

| Class | Purpose |
|---|---|
| `@PublicTest` / `@HiddenTest` | Convenience meta-annotations combining `@Test` with `@Public`/`@Hidden` |
| `@Hidden` / `@Public` | Type-level visibility markers for Artemis |
| `JupiterAresTest` | Internal meta-annotation registering all four extensions |
| `JupiterIOExtension` | Redirects `System.in`/`out`/`err` |
| `JupiterTestGuard` | Applies pre- and post-test guards |
| `JupiterSecurityExtension` | Reads the `@Policy` annotation, configures and activates the security policy, resets settings before and after each test |
| `JupiterStrictTimeoutExtension` | Enforces strict timeouts |
| `JupiterLocaleExtension` | Applies the `@UseLocale` annotation before/after all tests of a class |
| `UnifiedInvocationInterceptor` | Collapses all `InvocationInterceptor` callbacks into a single generic method |
| `JupiterContext` | Adapts JUnit's `ExtensionContext` to the Ares `TestContext` |
| `BenchmarkExtension` | Performance benchmarking extension |

`UnifiedInvocationInterceptor` collapses all JUnit `InvocationInterceptor` callback methods into a single generic `interceptGenericInvocation()` method, reducing boilerplate in extension implementations.

**Key design patterns:** Adapter (`JupiterContext`), Template Method (`UnifiedInvocationInterceptor`), Composite (meta-annotation), Decorator (extensions).

---

## `localization`: Internationalisation

This package manages **internationalisation** for error messages and test output. Two resource bundles are shipped: English (`messages.properties`) and German (`messages_de.properties`).

| Class | Purpose |
|---|---|
| `Messages` | Central localisation class with `localized(key, args)` and `localizedFailure(key, args)` factory methods; uses an LRU cache for `ResourceBundle` lookups |
| `@UseLocale` | Annotation to pin the locale for a test class (e.g. `@UseLocale("de")`) |
| `Localisation` | Utility for copying localisation files into target projects |

`Messages.localized(key, args)` returns the localised text, which Ares throws as its own failures, such as a blocked access, a timeout or a hidden test run before its deadline, inside a `SecurityException`. `Messages.localizedFailure(key, args)` returns a localised `AssertionFailedError`; the structural and dynamic test helpers use it for assertions about the student's code, which are not Ares failures.

### Error message template

The error messages in the two catalogues follow one standard template, each in its own language:

```text
Ares Security Error (Reason: <Ares-Code | Student-Code>; Stage: <Creation | Execution>): <text>
Ares Sicherheitsfehler (Grund: <Ares-Code | Student-Code>; Phase: <Erstellung | Ausführung>): <Text>
```

| Part | Value | Meaning |
|---|---|---|
| Reason | `Student-Code` | Ares blames the student's code: it did something the policy forbids, or it contains something Ares refuses, such as a class that takes the name of a test class |
| Reason | `Ares-Code` | The student is not at fault: Ares itself, the policy or the exercise setup is wrong |
| Stage | `Creation` (`Erstellung`) | Ares was preparing the checks: reading the policy, scanning the project or creating the security test cases |
| Stage | `Execution` (`Ausführung`) | A security test case or a test method was running |

Reason and stage are labels a person chose for each message. `MessagesCatalogueTest` checks that each label is one of the allowed values and that both languages agree, but no test checks whether a label is right for the code that throws it. A label that does not match the code that throws it therefore passes the test.

Ares throws these messages as `java.lang.SecurityException`. A few checks on the setup throw `IllegalArgumentException` or `IllegalStateException` with the same prefix. Every `Student-Code` message is a `SecurityException`. Not every error follows the template: some messages sit straight in the Java code without the prefix, and a key missing from the catalogue shows up as `!key!`. If the advice cannot reach `Messages` at all, it shows the bare key.

A new error message follows four rules:

1. Write it under the same key in `messages.properties` and in `messages_de.properties`, with the same reason and stage in both.
2. Keep the German catalogue plain ASCII and write every other character as a `\uXXXX` escape, so `Ausführung` becomes `Ausf\u00fchrung`.
3. Build the text with `Messages.localized(key, args)`. The advice, the code Ares adds around forbidden calls, cannot import `Messages`, so it calls its own `localize(key, args)` helper, which reads the same catalogue.
4. Throw it as a `SecurityException`.

`MessagesCatalogueTest` checks the prefix in two passes. The first takes every English value that starts with `Ares Security Error`: that value and its German partner each need the full prefix, and both have to name the same reason and stage. The second takes every German value that starts with `Ares` and contains `Sicherheitsfehler`, and checks its prefix alone. So the test misses a German prefix whose English partner has none, a message without any prefix, and text written straight into the Java code. Those cases still need a reviewer.

**Key design patterns:** Singleton (ResourceBundle cache), Utility.

---

## `phobos`: Container and Sandbox-Based Security

Phobos provides an alternative security mechanism based on **external sandboxing**. Unlike the in-process AOP approach, Phobos generates `SpecificExercise.cfg` for an external sandbox runtime, maintained in [ls1intum/phobos](https://github.com/ls1intum/phobos).

| Class | Purpose |
|---|---|
| `Phobos` | Utility class for file copy/edit configuration (CSV-based) |
| `PhobosTestCase` | Abstract base class with extractors for file-system, network, and resource-limit permissions |
| `JavaPhobosTestCase` | Java implementation producing sandbox configuration from the security policy |
| `PhobosTestCaseSupported` | Interface for supported Phobos test cases |
| `JavaPhobosTestCaseSupported` | Enum: `FILESYSTEM_INTERACTION`, `NETWORK_CONNECTION`, `TIMEOUT` |

`JavaPhobosTestCase` transforms the abstract permission model into concrete configuration-file content for an external sandbox runtime.

**Key design patterns:** Builder (`JavaPhobosTestCase.Builder`), Strategy (extractors), Template Method.

---

## `policy`: Security Policy Model

This package defines the **central security-policy data model** as immutable Java records and orchestrates the end-to-end policy workflow.

The data model is structured as follows:

```
SecurityPolicy
└── SupervisedCode
    ├── ProgrammingLanguageConfiguration  (enum, 8 combinations)
    ├── package name, main class, test classes
    └── ResourceAccesses
        ├── FilePermission[]
        ├── NetworkPermission[]
        ├── CommandPermission[]
        ├── ThreadPermission[]
        ├── PackagePermission[]
        └── ResourceLimitsPermission[]
```

| Sub-Package | Responsibility |
|---|---|
| `reader/yaml/` | YAML policy parsing via Jackson (`SecurityPolicyYAMLReader`) |
| `director/java/` | Translation of parsed policy into a `TestCaseAbstractFactoryAndBuilder` (`SecurityPolicyJavaDirector`) |
| `policySubComponents/` | Permission records: `FilePermission`, `NetworkPermission`, `CommandPermission`, `ThreadPermission`, `PackagePermission`, `ClassPermission`, `ResourceLimitsPermission` |

`SecurityPolicyReaderAndDirector` orchestrates the full workflow: read the YAML policy, create test cases, write them to disc, and execute them.

**Key design patterns:** Builder (`SecurityPolicy`, `SupervisedCode`), Abstract Factory (reader/director), Strategy (YAML vs. other formats), Immutable Record Pattern.

---

## `security`: Runtime Security Support

This package contains supporting runtime constants and diagnostics. Security permissions are configured exclusively through `@Policy` and its YAML document.

| Class | Purpose |
|---|---|
| `SecurityConstants` | Static whitelist/blacklist sets for stack-frame analysis (Java standard library, JUnit, Ares internals, etc.) |
| `AresSystemProperties` | System properties consumed by Ares |
| `FixSystemErrAppender` | Logback appender writing to the original `System.err` so logging does not collide with `IOTester` |
| `ConfigurationException` | Thrown on configuration errors |

The removed annotation API and its policy replacements are listed in `policy/EnforcementModel.md`.

---

## `securitytest`: Test Case Factory and Lifecycle

This package implements the **central factory** for creating, configuring, serialising, and executing security test cases. It combines the Abstract Factory and Builder patterns into a unified lifecycle: **Create**, then **Write**, then **Execute**.

| Class | Purpose |
|---|---|
| `TestCaseAbstractFactoryAndBuilder` | Abstract base orchestrating the full lifecycle |
| `JavaTestCaseFactoryAndBuilder` | Java-specific implementation |
| `Creator` / `JavaCreator` | Creates architecture and AOP test cases from `ResourceAccesses` |
| `Writer` / `JavaWriter` | Serialises generated test code to files |
| `Executer` / `JavaExecuter` | Executes test cases with proper build, architecture, and AOP mode settings |
| `ProjectScanner` / `JavaProjectScanner` | Detects build mode, package name, and test classes |
| `EssentialDataReader` / `EssentialDataYAMLReader` | Reads essential packages/classes from YAML |
| `StudentCompiledClassesPath` | Annotation for the path to compiled student classes |
| `PathLocationProvider` | ArchUnit `LocationProvider` based on the annotation |

`TestCaseAbstractFactoryAndBuilder` unifies creation, serialisation, and execution into a single orchestration point, delegating each step to language-specific implementations.

**Key design patterns:** Abstract Factory + Builder, Strategy (Creator, Writer, Executer, ProjectScanner), Template Method.

---

## `structural`: Structural Conformance Testing

This package verifies that student code **structurally matches** a predefined oracle (`test.json`). Tests are generated as JUnit 5 `DynamicTest` instances.

| Provider | Checks |
|---|---|
| `ClassTestProvider` | Superclass, interfaces, annotations, modifiers (`abstract`, `enum`, etc.) |
| `MethodTestProvider` | Method signatures, return types, parameters, modifiers |
| `ConstructorTestProvider` | Constructor signatures, parameters, modifiers, annotations |
| `AttributeTestProvider` | Field declarations, types, modifiers, enum values |

The abstract `StructuralTestProvider` base class loads the `test.json` structure oracle and provides shared reflection-based helper methods. The `testutils/` sub-package contains `ClassNameScanner` and `ScanResult` for classpath scanning.

**Key design patterns:** Template Method (`StructuralTestProvider`), Factory Method (dynamic test generation).

---

## `util`: General Utility Classes

This package provides a **cross-cutting collection of utility classes** used throughout the framework.

| Class | Purpose |
|---|---|
| `FileTools` | File read/write/copy, YAML parsing, JAR extraction, path resolution |
| `ProjectSourcesFinder` | Detects Maven/Gradle projects and extracts source directories from build files |
| `StartUpProperties` | The system properties as the Java Virtual Machine started with them, which `System.setProperty` does not change |
| `DependencyManager` | Dependency resolution utilities |
| `LruCache` | Simple LRU cache (extends `LinkedHashMap`) |
| `ClassMemberAccessor` | Reflective member discovery across class hierarchies |
| `ReflectionTestUtils` | Assertion helpers for structural tests |
| `DelayedFilter` | Predicate-based delayed filtering |
| `StringSimilarity` | Vendored string-similarity metrics (Levenshtein, Damerau, Jaro-Winkler) |
| `YamlPlaceholderResolver` | Resolves a fixed set of placeholders (e.g. `${PROJECT_ROOT}`) as scalar values after YAML parsing |
| `IgnorantUnmodifiableList` | List wrapper that silently ignores mutating operations |
| `UnexpectedExceptionError` | Specialised `Error` for wrapping unexpected exceptions |

`FileTools` is the largest utility class, centralising all file-system interactions (reading, writing, copying, formatting, YAML parsing, and JAR extraction) behind a consistent API.

**Key design patterns:** Utility (static methods), Strategy (rule matching), LRU Cache.

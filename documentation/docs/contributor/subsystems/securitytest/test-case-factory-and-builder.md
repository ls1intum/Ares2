---
title: "Test Case Factory and Builder"
sidebar_position: 1
description: "The abstract factory and builder that turn a security policy into generated security tests."
---

:::tip[Simple Story]
Once someone has read the rule sheet, something has to turn it into checks. This part makes
every check the rule sheet calls for. Then the head teacher can print them onto the grading
instructions beforehand. Or the teacher picks up the rule sheet for each question, and this
part prepares that question's checks then.

It makes checks for the special examination room too, but it never hands those on when the
teacher picks up the rule sheet for each question. And once a rule sheet exists, only the rule
sheet says which grading instructions the teacher trusts. Otherwise a pupil could call their
own work grading instructions and escape every check.

[Who is who](/instructor/who-is-who)
:::

> **Audience:** IT-Education experts with no security background.
> **Scope:** All classes inside `de.tum.cit.ase.ares.api.securitytest` — the abstract factory/builder, the Java-specific factory, and the `creator`, `essentialModel`, `executer`, `writer`, `projectScanner`, and `specific` sub-packages.
> **Ares Version:** 2.3.0

**Related documentation:**
- [Security Policy Manual](../policy/security-policy-manual.md) — how to write a security policy YAML file
- [Security Policy Reader and Director Manual](../policy/reader-and-director.md) — how the policy is read, directed, and handed to this factory
- [Precompile or Postcompile](/instructor/protect-a-java-project/precompile-or-postcompile) — choosing a mode, and the walkthrough for your build tool

---

## 1 Prerequisites

- **Java 17** or later
- **Gradle** or **Maven 3.8+** for building, with versions compatible with the AspectJ and test plugins used by the project
- **JUnit 5** (Jupiter) for test execution
- **Ares 2**

---

## 2 Purpose — What Problem Does This Solve?

The [Security Policy Reader and Director](../policy/reader-and-director.md) reads a YAML policy file and selects the correct toolchain. But the actual **generation, serialisation, and execution** of the security test cases happens in this package.

Given a parsed `SecurityPolicy`, this package must:

1. **Discover** which packages, classes, and build tools the student project uses — either from the policy or by scanning the project directory.
2. **Load essential data** — the list of packages and classes that Ares itself needs at runtime and that must never be blocked by the security policy.
3. **Create** both architecture test cases (static bytecode checks via ArchUnit or WALA) and aspect-oriented programming (AOP) test cases, which intercept at runtime through AspectJ or ByteBuddy Instrumentation.
4. **Write** the generated test-case source files to disk.
5. **Execute** the test cases — first the static architecture checks, then the dynamic AOP enforcement.

Without this package, Ares would know *what* to enforce but could not turn that knowledge into runnable tests. The next section describes how the package is organised to fulfil this responsibility.

---

## 3 Architecture Overview

The package is structured around five sub-packages, each handling one step of the pipeline. The table below summarises the design patterns used — understanding these patterns is **not required** to use Ares.

<details>
<summary>Click to expand: Design Pattern Reference</summary>

| Pattern | Where it is used | Why |
|---|---|---|
| **Abstract Factory + Builder** | `TestCaseAbstractFactoryAndBuilder` → `JavaTestCaseFactoryAndBuilder` | The factory must produce different kinds of test artefacts (architecture tests, AOP tests, Phobos tests) for different toolchain combinations (Maven/Gradle × ArchUnit/WALA × AspectJ/Instrumentation). The Abstract Factory hides the concrete toolchain behind a uniform interface, while the Builder allows step-by-step configuration of the many required parameters (modes, paths, collaborators, policy). |
| **Template Method** | Constructor of `TestCaseAbstractFactoryAndBuilder` | The test-case creation lifecycle always follows the same steps: inject tools → resolve modes → load essential data → extract policy configuration → guard the supervised package → create test cases. The abstract base class fixes this sequence while letting the Java-specific subclass provide concrete implementations of `writeTestCases()` and `executeTestCases()`. |
| **Strategy** | `Creator`, `Writer`, `Executer`, `ProjectScanner`, `EssentialDataReader` (all interfaces) | Each step of the pipeline (creating, writing, executing, scanning, reading) must be independently swappable for different programming languages or frameworks. Defining each step as an interface with a Java-specific implementation allows future language support (e.g., Python) without modifying the abstract factory. |
| **Builder** | `JavaTestCaseFactoryAndBuilder.Builder`, `EssentialClasses.Builder`, `EssentialPackages.Builder` | The factory requires 12 parameters (5 collaborators, 2 essential-data paths, 3 modes, 1 policy, 1 project path). A builder with named setter methods prevents parameter-ordering mistakes, enforces mandatory fields via `Objects.requireNonNull` in `build()`, and makes the construction code self-documenting. |
| **Caching (Memoisation)** | `JavaCreator.cacheResult(classPath, supplier)` | Building call graphs (WALA) and importing Java classes (ArchUnit) from compiled bytecode is computationally expensive. A `ConcurrentHashMap`-based cache — deliberately an **instance** field, since a `JavaCreator` lives for exactly one factory build — ensures that these operations are performed at most once per factory build, even when that build processes multiple test cases, without leaking one run's analysis to a later run in a long-lived Java Virtual Machine (JVM). One factory build serves more than one run only within a single test method, while `analysisStillApplies()` reports that nothing it was made from has changed. `JupiterSecurityExtension` then arms it again in the later phases of a test. It does the same in the invocations of a parameterised or repeated test and in the dynamic tests of a factory. |
| **Immutable Value Objects (Java Records)** | `EssentialClasses`, `EssentialPackages` | The lists of essential packages and classes must not be accidentally modified after parsing — a mutated list could silently weaken security enforcement. Java Records guarantee immutability and provide automatic `equals()`, `hashCode()`, and `toString()`. |
| **Annotation-Driven Configuration** | `@StudentCompiledClassesPath` + `PathLocationProvider` | The location of compiled student classes varies between Learning Management Systems. Rather than hard-coding paths, an annotation lets instructors declare the path on their test class, and ArchUnit's `LocationProvider` SPI reads it at runtime — fully decoupling the test framework from the deployment environment. |

</details>

**Package structure:**

```
securitytest/
├── TestCaseAbstractFactoryAndBuilder.java    ← abstract base (Template Method)
├── ReservedPackageGuard.java                 ← rejects supervised packages under trusted prefixes
└── java/
    ├── JavaTestCaseFactoryAndBuilder.java     ← concrete factory (Builder)
    ├── StudentCompiledClassesPath.java        ← annotation
    ├── creator/       ← generates test-case objects from the policy
    ├── essentialModel/ ← reads essential (always-allowed) packages/classes
    ├── executer/      ← runs architecture + AOP tests at runtime
    ├── projectScanner/ ← auto-detects build tool, packages, main class
    ├── specific/      ← ArchUnit LocationProvider integration
    └── writer/        ← serialises generated test sources to disk
```

---

## 4 The Abstract Factory and Builder — `TestCaseAbstractFactoryAndBuilder`

This is the **central orchestration class** of the entire package. Its constructor acts as a Template Method: it fixes the exact sequence of steps required to set up security test cases, while its abstract methods (`writeTestCases`, `executeTestCases`) let subclasses provide language-specific logic.

### 4.1 Attributes

The class holds five groups of attributes:

**Tool Collaborators** (injected, all `@Nonnull`):

| Attribute | Type | Responsibility |
|---|---|---|
| `creator` | `Creator` | Generates test-case objects from the policy |
| `writer` | `Writer` | Serialises generated test sources to disk |
| `executer` | `Executer` | Runs architecture and AOP tests |
| `essentialDataReader` | `EssentialDataReader` | Reads essential packages/classes from YAML |
| `projectScanner` | `ProjectScanner` | Auto-detects build tool, packages, main class |

**Modes and Paths** (resolved at construction time):

| Attribute | Type | Source |
|---|---|---|
| `buildMode` | `BuildMode` | From policy, or auto-detected by `projectScanner.scanForBuildMode()` |
| `architectureMode` | `ArchitectureMode` | From policy, or default `WALA` |
| `aopMode` | `AOPMode` | From policy, or default `INSTRUMENTATION` |
| `projectPath` | `Path` (nullable) | Injected — where the student project lives |

**Essential Data** (loaded from YAML at construction time):

| Attribute | Type | Content |
|---|---|---|
| `essentialPackagesPath` | `Path` | File system path to `EssentialPackages.yaml` |
| `essentialClassesPath` | `Path` | File system path to `EssentialClasses.yaml` |
| `essentialPackages` | `List<String>` | Aggregated list of all essential packages |
| `essentialClasses` | `List<String>` | Aggregated list of all essential classes |

**Policy-Derived Configuration** (pinned by the `SecurityPolicy`, or scanned when no policy is present):

| Attribute | Type | Meaning |
|---|---|---|
| `testClasses` | `List<String>` | FQCNs of the instructor's test classes — never restricted |
| `packageName` | `String` | The student's main package — subject to the security policy |
| `mainClassInPackageName` | `String` | The student's main class (e.g., `Main`) |
| `resourceAccesses` | `ResourceAccesses` | Which I/O operations the student is allowed to perform |

**Generated Test-Case Lists** (populated by the `creator` during construction):

| Attribute | Type | Contains |
|---|---|---|
| `architectureTestCases` | `List<ArchitectureTestCase>` | Static bytecode analysis rules (ArchUnit / WALA) |
| `aopTestCases` | `List<AOPTestCase>` | Runtime interception configurations (AspectJ / Instrumentation) |
| `phobosTestCases` | `List<PhobosTestCase>` | Phobos framework test cases |

### 4.2 Constructor — The Template Method

The constructor executes a **fixed sequence** of six steps. This sequence is the same regardless of the programming language or toolchain:

```
Step 1 — Inject tools
  ├── Objects.requireNonNull for all 5 collaborators

Step 2 — Resolve modes
  ├── buildMode         ← explicit value || projectScanner.scanForBuildMode()
  ├── architectureMode  ← explicit value || default WALA
  └── aopMode           ← explicit value || default INSTRUMENTATION

Step 3 — Load essential data
  ├── essentialPackages ← essentialDataReader.readEssentialPackagesFrom(path)
  │                        .getEssentialPackages()
  └── essentialClasses  ← essentialDataReader.readEssentialClassesFrom(path)
                           .getEssentialClasses()

Step 4 — Extract configuration (fail-closed when a policy is present)
  ├── Policy present:
  │     ├── null SupervisedCode          → SecurityException
  │     │                                  ("security.policy.supervised.code.required")
  │     ├── packageName                  ← policy value; null/blank → SecurityException
  │     │                                  ("security.policy.supervised.package.required")
  │     ├── mainClassInPackageName       ← policy value || projectScanner
  │     │                                  .scanForMainClassInPackage()  (only fallback)
  │     ├── resourceAccesses             ← policy.resourceAccesses
  │     └── testClasses                  ← ONLY policy.testClasses (never scanned)
  └── No policy (legacy scan path):
        ├── packageName                  ← projectScanner.scanForPackageName()
        ├── mainClassInPackageName       ← projectScanner.scanForMainClassInPackage()
        ├── resourceAccesses             ← ResourceAccesses.createRestrictiveWithoutPolicy()
        └── testClasses                  ← projectScanner.scanForTestClasses()

Step 5 — Guard the supervised package
  └── ReservedPackageGuard.validatePackage(packageName)
        → SecurityException if the package falls under a trusted
          infrastructure prefix

Step 6 — Create test cases
  └── creator.createTestCases(...)  ← fills architectureTestCases,
                                       aopTestCases, phobosTestCases
```

Step 5 exists because the static analysers and the runtime AOP treat certain package prefixes (Ares internals, WALA's infrastructure prefixes) as **trusted** — a student submission declaring such a package would be trusted by name and bypass every check. `ReservedPackageGuard` therefore fails closed before any analysis or execution. The same guard is applied again later: `JavaCreator.createTestCases` validates the class names in the imported bytecode via `ReservedPackageGuard.validateClassNames(...)` (catching precompiled or generated classes that never appear in the scanned source), and `JavaProjectScanner.scanForPackageName()` filters reserved prefixes out of its candidates.

### 4.3 Policy vs. Scanner Fallback

The constructor distinguishes **two modes**, depending on whether a `SecurityPolicy` was supplied:

**Mode 1 — Policy present (fail-closed):** A present policy must authoritatively determine the enforcement scope. Missing or blank values are **not** silently filled in by scanning the student-controlled project — the constructor refuses to run instead:

| Policy field | Behaviour |
|---|---|
| `regardingTheSupervisedCode` is `null` | `SecurityException` (`security.policy.supervised.code.required`) — no scanner fallback |
| `theSupervisedCodeUsesTheFollowingPackage` is `null`/blank | `SecurityException` (`security.policy.supervised.package.required`) — no scanner fallback |
| `theMainClassInsideThisPackageIs` is `null`/blank | Falls back to `projectScanner.scanForMainClassInPackage()` — the **only** remaining scanner fallback, safe because no check reads the main class |
| `theFollowingClassesAreTestClasses` | Used as-is — test classes come **only** from the policy. Deriving the exempt set from the project would let a student add an `@Test` class to obtain a blanket exemption from every check |
| `theFollowingResourceAccessesArePermitted` | Used as-is from the policy |

**Mode 2 — No policy (legacy scan path):** Without a policy, the scanner auto-detects everything: `packageName` via `scanForPackageName()`, `mainClassInPackageName` via `scanForMainClassInPackage()`, `testClasses` via `scanForTestClasses()`, and `resourceAccesses` is set to `ResourceAccesses.createRestrictiveWithoutPolicy()`. That is fully restrictive, except that it permits every `java.*` package. This mode serves Postcompile only. Precompile writes the derived package into generated checks, and nothing verifies it against the compiled classes before those checks use it. `writeTestCases()` therefore refuses this mode (`security.precompile.scope.derived`) before it writes anything, and both architecture writers refuse it too.

This design allows Ares to work **without** a policy file, while a present policy pins the enforcement scope instead of merely taking precedence over the scanner.

### 4.4 Abstract Methods

| Method | Signature | Responsibility |
|---|---|---|
| `writeTestCases` | `List<Path> writeTestCases(Path testFolderPath)` | Serialises the generated test cases to files in the given directory. Returns the list of created file paths. |
| `executeTestCases` | `void executeTestCases()` | Runs the generated architecture tests (static analysis) and AOP tests (agent configuration). |

---

## 5 The Java Factory — `JavaTestCaseFactoryAndBuilder`

This is the **concrete implementation** of `TestCaseAbstractFactoryAndBuilder` for the Java programming language. It delegates all work to the injected collaborators after casting the generic test-case lists to Java-specific types.

### 5.1 Write and Execute

**`writeTestCases(Path testFolderPath)`:** Casts the generic lists and delegates:

```java
writer.writeTestCases(buildMode, architectureMode, aopMode,
    essentialPackages, essentialClasses, testClasses,
    packageName, mainClassInPackageName,
    architectureTestCases.stream()
        .map(tc -> (JavaArchitectureTestCase) tc).toList(),
    aopTestCases.stream()
        .map(tc -> (JavaAOPTestCase) tc).toList(),
    phobosTestCases.stream()
        .map(tc -> (JavaPhobosTestCase) tc).toList(),
    testFolderPath);
```

**`executeTestCases()`:** Same casting approach, delegates to `executer.executeTestCases(...)`.

### 5.2 The Builder API

The factory is constructed via a fluent builder with 12 parameters:

```java
JavaTestCaseFactoryAndBuilder.builder()
    .creator(new JavaCreator())
    .writer(new JavaWriter())
    .executer(new JavaExecuter())
    .essentialDataReader(new EssentialDataYAMLReader())
    .projectScanner(new JavaProjectScanner())
    .essentialPackagesPath(Path.of("EssentialPackages.yaml"))
    .essentialClassesPath(Path.of("EssentialClasses.yaml"))
    .buildMode(BuildMode.GRADLE)
    .architectureMode(ArchitectureMode.WALA)
    .aopMode(AOPMode.INSTRUMENTATION)
    .securityPolicy(policy)
    .projectPath(Path.of("/path/to/project"))
    .build();
```

The first five parameters (`creator`, `writer`, `executer`, `essentialDataReader`, `projectScanner`) plus the two essential-data paths (`essentialPackagesPath`, `essentialClassesPath`) are **mandatory** — `build()` throws `NullPointerException` if any is missing. The remaining five parameters (`buildMode`, `architectureMode`, `aopMode`, `securityPolicy`, `projectPath`) are **optional** — they fall back to scanner defaults or safe defaults.

> **Note:** In practice, instructors do not call this builder directly. The `SecurityPolicyJavaDirector` (see [Reader and Director Manual](../policy/reader-and-director.md)) constructs the factory automatically based on the policy file.

---

## 6 Creating Test Cases — The `creator` Package

### 6.1 `Creator` Interface

| Aspect | Detail |
|---|---|
| **Role** | Defines the strategy interface for generating test-case objects from a parsed security policy. Implementations populate three lists: `architectureTestCases`, `aopTestCases`, and `phobosTestCases`. |
| **Pattern** | Strategy Pattern. The interface allows different implementations per programming language (currently `JavaCreator`, potentially `PythonCreator` in the future). |
| **Key method** | `createTestCases(BuildMode, ArchitectureMode, AOPMode, List<String> essentialPackages, List<String> essentialClasses, List<String> testClasses, String packageName, String mainClassInPackageName, List<ArchitectureTestCase>, List<AOPTestCase>, List<PhobosTestCase>, ResourceAccesses, Path projectPath)` — populates the provided test-case lists in place. |

### 6.2 `JavaCreator` — The Core Test-Case Generator

| Aspect | Detail |
|---|---|
| **Implements** | `Creator` |
| **Role** | The heart of this package. Extracts bytecode metadata, computes allowed packages/classes, and generates both fixed (always-on) and variable (policy-dependent) test cases for Java projects. |
| **Pattern** | Strategy (implements `Creator`), plus internal use of Caching (Memoisation) to avoid recomputing expensive call graphs. |

**What it does step by step:**

Each invocation proceeds through two phases — extraction (reading class data from disk) and preparation (computing permissions) — before generating the final test-case objects:

1. **Extraction (cached):**
   - Computes the `classPath` via `BuildMode.getClasspath(projectPath, packageName)`. This is more than picking `target/classes` (Maven) vs `build/classes/java/main` (Gradle): the method appends the package path to the build directory and interprets `withinPath`-style prefixes such as `classes/java/main/...` or `classes/...` by rewriting them onto the actual build directory.
   - Validates the imported bytecode via `ReservedPackageGuard.validateClassNames(...)` — any compiled class declared under a trusted infrastructure prefix aborts test-case creation with a `SecurityException`.
   - Imports `JavaClasses` via the `ArchitectureMode` (ArchUnit's `ClassFileImporter`).
   - Obtains the `CallGraph` as a **lazy `Supplier`** via the `ArchitectureMode` — it is never eagerly built here (null for ArchUnit, WALA's `CustomCallgraphBuilder` for WALA mode). Only the `classPath` and the `JavaClasses` are computed eagerly; the call graph is constructed on first use, and the disk-backed T. J. Watson Libraries for Analysis (WALA) outcome cache can short-circuit rule checks before the supplier is ever invoked.
   - The results are memoised in an **instance-level** `ConcurrentHashMap` keyed by `projectPath_packageName_artifact`, so they are computed at most once per factory build (a `JavaCreator` lives for exactly one build — the cache is deliberately not static, so it cannot leak across runs in a long-lived JVM).

2. **Preparation — computing allowed packages:**
   Two sources are merged into a single `Set<PackagePermission>`:

   | Source | Rationale |
   |---|---|
   | Essential packages (from YAML) | `java.lang` and `java.io`, each with the packages below it, and Ares infrastructure such as `org.aspectj`, which must never be blocked |
   | Policy-permitted packages | Packages the instructor explicitly allows via `regardingPackageImports`; without a policy, `java` and every package below it |

   The student's own packages are not part of this set. The `PACKAGE_IMPORT` rule adds them when it runs, each with the packages below it, from the classes it checks. A test class does not grant its package, and the supervised code must never depend on a test class or on a class named like one nested in it.

3. **Preparation — computing allowed classes:**
   Two sources are merged: `essentialClasses` ∪ `testClasses`, each wrapped in a `ClassPermission`. These classes are exempt from all restrictions.

4. **Priority test cases** (always-on, generated first):
   - Before the variable cases, four architecture test cases are always generated via `JavaArchitectureTestCaseSupported.getPriority()`: `NATIVE_CODE`, `AGENT_ATTACH`, `ENVIRONMENT_ACCESS`, and `MODULE_SYSTEM`. These represent domain-specific checks whose APIs overlap with broader domains (e.g., FILESYSTEM, REFLECTION) — running them first ensures the more specific domain fires before the broader one.

5. **Variable test cases** (policy-dependent):
   - For each `JavaAOPTestCaseSupported` value (`FILESYSTEM_INTERACTION`, `NETWORK_CONNECTION`, `COMMAND_EXECUTION`, `THREAD_CREATION`), creates a `JavaAOPTestCase`.
   - The matching `ResourceAccesses` method is selected by an exhaustive `switch` on the enum constant (e.g., `FILESYSTEM_INTERACTION` → `regardingFileSystemInteractions()`). Indexing by `ordinal()` was deliberately replaced: it would silently pair the wrong supplier with the aspect if the enum were ever reordered, whereas the switch turns a divergence into a compile error.
   - **Automatic escalation:** If the policy declares **no** permissions for a category (e.g., no file-system permissions at all), the creator adds a `JavaArchitectureTestCase` for the same category **in addition** to the AOP test case. This provides double protection: static analysis catches forbidden application programming interface (API) imports at the bytecode level, and the AOP agent intercepts any calls that slip through. When permissions **do** exist, only the AOP test is created (static analysis would be too coarse to distinguish allowed from forbidden calls).
   - Phobos test cases are created similarly for `FILESYSTEM_INTERACTION`, `NETWORK_CONNECTION`, and `TIMEOUT`.

6. **Fixed test cases** (always-on, generated last):
   - Six architecture test cases are always generated regardless of the policy: `PACKAGE_IMPORT`, `TERMINATE_JVM`, `REFLECTION`, `SERIALIZATION`, `CLASS_LOADING`, and `JNDI_INJECTION`. These are retrieved via `JavaArchitectureTestCaseSupported.getStatic()` (invoked on the arbitrarily chosen constant `TERMINATE_JVM`, since the method cannot be called on the interface).

---

## 7 Essential Data — The `essentialModel` Package

This package manages the lists of packages and classes that Ares itself needs at runtime. These are **always permitted**, regardless of the security policy — without them, the test framework would block itself.

### 7.1 `EssentialClasses` and `EssentialPackages` Records

Both are isomorphic Java Records with seven sub-lists:

| Sub-list | Example content (`EssentialClasses.yaml`) | Example content (`EssentialPackages.yaml`) |
|---|---|---|
| `essentialJava*` | *(empty)* | `java.lang`, `java.io` (each with the packages below it) |
| `essentialArchunit*` | `de.tum.cit.ase.ares.api.architecture.java.archunit` | *(empty)* |
| `essentialWala*` | `de.tum.cit.ase.ares.api.architecture.java.wala` | *(empty)* |
| `essentialAspectJ*` | `de.tum.cit.ase.ares.api.aop.java.aspectj` | `org.aspectj` |
| `essentialInstrumentation*` | `de.tum.cit.ase.ares.api.aop.java.instrumentation` | `de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut` |
| `essentialAres*` | 18 Ares classes (Creator, Writer, Executer, PolicyReader, etc.) | *(empty)* |
| `essentialJUnit*` | `de.tum.cit.ase.ares.api.jupiter` | *(empty)* |

Each record provides a `getEssentialClasses()` / `getEssentialPackages()` method that concatenates all seven sub-lists into a single flat `List<String>` using `Stream.of(...).flatMap(...)` from `java.util.stream`.

Both records include a **Builder** with explicit `Objects.requireNonNull` checks on all seven fields.

### 7.2 `EssentialDataReader` Interface

| Aspect | Detail |
|---|---|
| **Role** | Defines the strategy for reading essential-data YAML files into `EssentialClasses` and `EssentialPackages` records. |
| **Pattern** | Strategy Pattern. Different implementations can read different file formats. |
| **Key methods** | `readEssentialClassesFrom(Path)` → `EssentialClasses` and `readEssentialPackagesFrom(Path)` → `EssentialPackages`. |
| **Error handling** | Provides a `default` method `readerError(identifier, parameter, exception)` that **returns** (rather than throws) a `SecurityException` with a localised message via `Messages.localized(...)` — callers `throw` it explicitly, which keeps the `@Nonnull` read methods free of an unreachable `return null`. |

### 7.3 `EssentialDataYAMLReader`

| Aspect | Detail |
|---|---|
| **Implements** | `EssentialDataReader` |
| **Library** | Uses Jackson YAML via `FileTools.readYamlFile(FileTools.readFile(path), yamlClass)`. |
| **Error handling** | Four specific catch blocks, each producing a localised error message: |

| Exception | Meaning |
|---|---|
| `StreamReadException` | The YAML file has syntax errors |
| `DatabindException` | The YAML structure does not match the expected record schema |
| `UnsupportedOperationException` | The file format is not supported |
| `IOException` | The file was not found or is not readable |

---

## 8 Writing Test Cases — The `writer` Package

### 8.1 `Writer` Interface

| Aspect | Detail |
|---|---|
| **Role** | Defines the strategy for serialising generated test-case artefacts to disk. |
| **Pattern** | Strategy Pattern — one implementation per target language. |
| **Key method** | `writeTestCases(BuildMode, ArchitectureMode, AOPMode, ..., List<JavaArchitectureTestCase>, List<JavaAOPTestCase>, List<JavaPhobosTestCase>, Path testFolderPath)` → `List<Path>` |

### 8.2 `JavaWriter` — File Generation

| Aspect | Detail |
|---|---|
| **Implements** | `Writer` |
| **Role** | Generates four categories of files and writes them into the student project's test folder. |

**File categories:**

| Category | Method | What is generated |
|---|---|---|
| **Architecture files** | `createJavaArchitectureFiles()` | ArchUnit/WALA test source files. Uses the `ArchitectureMode` to determine which template files to copy and how to format them. Includes both file-system-based (FS) and non-file-system-based (non-FS) files. |
| **AOP files** | `createJavaAOPFiles()` | AspectJ aspects or ByteBuddy Instrumentation configuration files. Uses the `AOPMode` to select the appropriate templates. |
| **Localisation files** | `createLocalisationFiles()` | Copies `messages*.properties` files into a `resources` directory derived from the test folder path: the trailing two segments of `testFolderPath` are stripped and `resources` is appended (e.g. `src/test/java` → `src/resources`), and the files land under `<resources>/ares/api/localization/`. This enables localised error messages during test execution. |
| **Phobos files** | `createPhobosFiles()` | Phobos framework configuration files for file-system, network, and timeout test cases. |

**Template mechanism (Three-Parted Pattern):**

All generated files follow the same structure:

```
Header template  → formatted with (packageName)
Body             → dynamically built from the test-case list
Footer template  → static
→ Concatenated → Written to target path
```

The `FileTools.createThreePartedFormatStringFile(...)` utility handles template expansion and file writing. This uniform approach ensures that all generated files are consistent in structure.

---

## 9 Executing Test Cases — The `executer` Package

### 9.1 `Executer` Interface

| Aspect | Detail |
|---|---|
| **Role** | Defines the strategy for executing the generated security tests against student code. |
| **Pattern** | Strategy Pattern — one implementation per target language. |
| **Key method** | `executeTestCases(BuildMode, ArchitectureMode, AOPMode, ..., List<JavaArchitectureTestCase>, List<JavaAOPTestCase>)` |

### 9.2 `JavaExecuter` — Runtime Configuration and Execution

| Aspect | Detail |
|---|---|
| **Implements** | `Executer` |
| **Role** | Configures the runtime agent and then executes all generated test cases. |

The execution happens in three ordered steps: agent configuration first, architecture tests second, AOP tests third.

**What it does step by step:**

1. **Configure the AOP agent settings.** Seven key-value pairs are written into the agent's configuration via `JavaAOPTestCase.setJavaAdviceSettingValue(...)`:

   | Key | Value | Purpose |
   |---|---|---|
   | `buildMode` | `"MAVEN"` or `"GRADLE"` | Tells the agent which build directory to use |
   | `architectureMode` | `"ARCHUNIT"` or `"WALA"` | Tells the agent which analysis framework is active |
   | `aopMode` | `"ASPECTJ"` or `"INSTRUMENTATION"` | Tells the agent which interception mechanism is active |
   | `allowedListedPackages` | `String[]` of essential packages | Packages the agent must never intercept |
   | `allowedListedClasses` | `String[]` of essential + test classes | Classes the agent must never intercept |
   | `restrictedPackage` | Student's package name | The package whose code the agent should monitor |
   | `mainClass` | Student's main class name | Stored only; no advice reads it |

2. **Execute architecture tests.** Each `JavaArchitectureTestCase` is executed in order, performing static bytecode analysis. If the student code imports or calls a forbidden API, the test fails immediately.

3. **Execute AOP tests.** Each `JavaAOPTestCase` is executed in order, configuring the runtime interception rules. After this step, any forbidden I/O call made by the student code will be intercepted and will throw a `SecurityException`.

> **Important:** Architecture tests run **before** AOP tests. This means static violations are detected first (fast, no code execution needed), and runtime enforcement is configured second (covers dynamic behaviour).

---

## 10 Scanning the Student Project — The `projectScanner` Package

### 10.1 `ProjectScanner` Interface

Defines five scanning methods that auto-detect project metadata:

| Method | Returns | What it discovers |
|---|---|---|
| `scanForBuildMode()` | `BuildMode` | Whether the project uses Maven (`pom.xml`) or Gradle (`build.gradle`) |
| `scanForTestClasses()` | `String[]` | Fully qualified names of all classes in the **test source directory** containing a test annotation (`@Test`, `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory`, `@TestTemplate`, JUnit 4's `@Test`, or Ares's `@PublicTest` and `@HiddenTest`), or extending JUnit 3's `TestCase` |
| `scanForPackageName()` | `String` | The build descriptor's group if it contains every declared package, otherwise the topmost declared non-reserved package (the heaviest between unrelated ones), otherwise the configured default |
| `scanForMainClassInPackage()` | `String` | The class containing `public static void main(String[])` |
| `scanForTestPath()` | `Path` | The file system path to the test source directory |

### 10.2 `JavaProjectScanner`

| Aspect | Detail |
|---|---|
| **Implements** | `ProjectScanner` |
| **Technique** | JavaParser-backed source analysis. Walks the `.java` files under the discovered source roots and reads the parsed syntax tree; the compiled output is read with ArchUnit's `ClassFileImporter` where the sources yield nothing. |

**What is read from the syntax tree:**

| Fact | Read from | Used by |
|---|---|---|
| Package declaration | the compilation unit's `PackageDeclaration` | `scanForPackageName()` |
| Type declarations | the top-level `TypeDeclaration`s, nested types included | `scanForMainClassInPackage()`, `scanForTestClasses()` |
| `main` method | a `public static void main(String[])` declaration, varargs included | `scanForMainClassInPackage()` |
| Test classes | a test annotation (`@Test`, `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory`, `@TestTemplate`, JUnit 4's `@Test`, `@PublicTest` or `@HiddenTest`), or a JUnit 3 `TestCase` supertype resolved through the imports of the file | `scanForTestClasses()` |

Resolving the supertype through the imports is why this is not a regex: `extends TestCase` names a type, and which type it names depends on what the file imported.

**Scanning pipeline:**

```
ProjectSourcesFinder.discover(projectRoot, mode)      → BuildToolConfiguration
  → configuration.productionSourceRoots() / testSourceRoots()
    → Files.walk(root), filtered to *.java and sorted
      → JavaParser.parse(file) → CompilationUnit
  and, where the sources answer nothing:
  → ClassFileImporter().importPath(productionOutputRoot)
```

The sort is not cosmetic: it is what makes two runs over one project agree.
The legacy `findProjectSourcesPath()` route still exists for callers that
predate `BuildToolConfiguration`, and differs in kind: it returns the
descriptor's own string, relative and unvalidated, where `discover(...)`
canonicalises every root and refuses one that escapes the project.

**`scanForPackageName()` algorithm:** The scanner first collects the declared packages, then picks one.

The declared packages come from one of two sources, the second read only when the first yields nothing:

1. **Production sources.** Reserved infrastructure prefixes are filtered out first (via `ReservedPackageGuard.reservedPrefixOf(...)`), so a package inside a trusted namespace cannot become the derived enforcement scope. Every remaining `package` declaration counts once per file.
2. **Compiled production output.** Only top-level classes are counted, so a package is not weighted by how many nested or anonymous classes it happens to contain; nesting is read from the class file rather than from the `$` in the binary name, which is a legal identifier character. This step covers a project whose build descriptor the source-root discovery cannot parse, because the build tool writes its output to the conventional directory the scanner reads.

The pick then follows this order:

1. **The build descriptor's own group** (`ProjectSourcesFinder.declaredGroup`). For Maven that is the project's `groupId` in `pom.xml`, never one inherited from `<parent>`. For Gradle it is a plain `group = '...'` or `project.group = '...'` at the top level of the descriptor, as its only use of `group` and after a finished statement, else `group` in `gradle.properties`. A `return` before it or a next line continuing its value yields no group. So does `project.group` where the descriptor uses `project` other than as a receiver or a call, for example to declare a local of that name. Any other use of `group` anywhere in the descriptor yields no group, and so do `setGroup`, `getGroup`, the name `group` as a string and any spelling of `group` after the first `${...}` inside a string. A local variable, a parameter or a computed value can only be read by a Groovy or Kotlin interpreter. It counts only where it is a literal Java package name that lies neither inside nor above a reserved namespace and contains every declared package. Otherwise the scanner logs why and goes on.
2. **The topmost declared package.** A declared package with another declared package above it drops out, so nested packages always yield their parent. Between unrelated packages each weighs with everything below it, the heaviest wins, and ties go by name. A broad answer is not a gap but can be a false positive. Both runtime backends match a frame's class name against the package as a plain prefix, so a wide scope takes in unrelated classes whose names start the same way. The check before enforcement refuses a derived package that contains a reserved namespace, which keeps the framework and the test runtime outside.
3. **The configured default** (see [Section 10.3](#103-javaprogrammingexerciseprojectscanner)), where the project declares nothing at all, with a warning naming the roots that were searched.

Step 1 is skipped entirely when the discovered source roots are not known to be the whole of the main source set. Two things lead there: a descriptor can declare a root this reader cannot resolve, such as a computed list, and it can declare one that resolves cleanly but names a directory the project does not contain, which is passed over. Either way `BuildToolConfiguration.productionRootsComplete()` reports it, for Maven as well as for Gradle. For a Gradle project that applies `GradleSourceRoots.gradle`, Gradle reports the source folders to the test run. `GradleReportedSourceRoots` takes them as complete and never reads the build file. The exempt test classes are then the ones the scan recognises across the reported test source set, whatever `--tests`, includes or tags select for the run. Counting declarations across part of a project produces an answer indistinguishable from one taken across all of it, so a partial set is not counted at all and the compiled output is read instead.

> **The derived package is a heuristic. What turns it into a boundary is the check that follows it.**
>
> Before Ares arms enforcement, `requireDerivedScopeToCoverTheProject()` reads the compiled production output. It refuses the run unless every class file in it yields a class of its own. In addition, every executable class, nested ones included, must declare a non-blank, non-reserved package that is the derived scope or lies below it. The comparison respects segment boundaries, so `de.tum.cit.aet` does not swallow `de.tum.cit.aetevil`. The check refuses each of these by name:
>
> - a class the scope leaves out;
> - a class in the default package;
> - a class in a reserved package;
> - a class file the importer cannot read, or one that defines a class another file already defines;
> - a class file under `META-INF/versions`;
> - an output root that exists but cannot be read.
>
> The importer never reads `module-info.class`, so the check does not count it. This runs on the policy-free path only. With a policy, `SupervisedScopeCheck` refuses a class the analysis reads that lies outside the pinned package. If `@Policy` names a `withinPath`, it checks nothing more. Otherwise it refuses a class outside the pinned package in the same output as well. It refuses such a class in Gradle's further output folders too, `build/resources/main` and those of other languages, such as `build/classes/kotlin/main`. Among the resources it refuses a class of the pinned package as well, unless it equals the one in the output of Java. It leaves only Ares' own packages and exempted classes out. Only `executeTestCases()` calls it. In Precompile the copied `PrecompileGuard` checks the same through `JavaArchunitSupervisedClasses.requireEveryClassSupervised` before the first test.
>
> **An output root holding nothing passes, with a warning, and so does one holding only `package-info` or `module-info`.** There is then no supervisable class, so enforcement is vacuous rather than mis-scoped, and an exercise whose supervised package is still empty must not fail for being empty. Students can hand in an empty repository and still need feedback. That log line is the only signal, and a suite that analyses nothing reports success.
>
> That closes the case where a decoy package is voted the scope while the assignment runs beside it. Two things it still does not establish.
>
> The **vote is influenceable by whoever can add files to the project**, and in an Artemis exercise that includes the student. The check above refuses a scope that leaves compiled classes out, but not one drawn *around* them: a scope that covers everything passes by construction. The package-import allow-list no longer follows the scope for that reason, and names the packages the validated output declares instead.
>
> **The last-resort default guarantees nothing by itself.** If the project does not contain it, the analysis path resolves to a directory that does not exist. Where anything at all is compiled, the check above catches it: those classes lie outside the default, so the run is refused by name. Where nothing is compiled it does not, and the warning is again all a reader gets.
>
> The output directory is assumed, not read, except for a Gradle project that applies `GradleSourceRoots.gradle`, whose main output Gradle reports. Otherwise step 2 and the check both look in `target/classes` or `build/classes/java/main`. `OutputFolderCheck` exists to tell a build that writes its classes elsewhere from a project that compiled nothing. With and without a policy, `executeTestCases()` calls it first, and the copied `PrecompileGuard` calls it in Precompile. It lists the folders on the class path of the test JVM and refuses a folder Ares does not know when two things hold:
>
> - The folder holds a class file, or cannot be read.
> - The folder lies in the project, or the class path does not name the production output at all. The output of another module, which lies outside the project, therefore passes.
>
> It knows the two outputs Ares reads and, for Gradle, the folder of every source set in the same build folder, such as `build/classes/java/integrationTest`. It stops knowing the further source sets when the production output holds classes the tests do not run. A build that moves `main` to such a folder and leaves the default one empty looks like an empty submission with a further source set, so this check lets it pass.
>
> An exercise that needs a scope it can rely on declares its package in the security policy. The scanner is then not consulted at all, which is the only version of this that cannot be steered from the submission.

**`scanForTestClasses()` algorithm:** Scans only the **test source directory** (see `scanForTestPath()`) and returns every class whose file contains a test annotation (`@Test`, `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory`, `@TestTemplate`, JUnit 4's `@Test`, `@PublicTest` or `@HiddenTest`) or `extends TestCase`.

**`scanForMainClassInPackage()` algorithm:** Collects all classes with a `main` method → prefers a class named `Main` or `Application` → otherwise returns the first match → defaults to `"Main"`.

**`scanForTestPath()` algorithm:** Answers the first discovered test source root; without a build configuration it accepts the conventional `src/test/java`, or a bare `test/` directory for the Artemis Gradle layout, and otherwise falls back to the literal `src/test/java` **whether or not it exists**. That fall-back is a placeholder forced by the non-null return type rather than a claim, and no production code currently consults this method.

### 10.3 `JavaProgrammingExerciseProjectScanner`

| Aspect | Detail |
|---|---|
| **Extends** | `JavaProjectScanner` |
| **Purpose** | Overrides defaults for TUM Artemis programming exercises. |

| Override | Default in `JavaProjectScanner` | Override in `JavaProgrammingExerciseProjectScanner` |
|---|---|---|
| Default package | `""` (empty string) | `"de.tum.cit.aet"` |
| Default main class | `"Main"` | `"Main"` (unchanged) |

When the base scanner finds no package or main class, these TUM-specific defaults ensure reasonable behaviour for Artemis-hosted exercises.

---

## 11 ArchUnit Integration — The `specific` Package

This package contains a single class: `PathLocationProvider`.

| Aspect | Detail |
|---|---|
| **Implements** | `com.tngtech.archunit.junit.LocationProvider` |
| **Purpose** | Tells ArchUnit where to find the compiled student `.class` files. Normally ArchUnit analyses its own classpath, but student submissions may be compiled to a custom directory (e.g., by a Learning Management System). |
| **Mechanism** | Reads the `@StudentCompiledClassesPath` annotation from the test class → converts its `value()` to a `Path` → wraps it in an ArchUnit `Location`. |
| **Error handling** | Throws a `SecurityException` if the test class is not annotated with `@StudentCompiledClassesPath`. |

---

## 12 The `StudentCompiledClassesPath` Annotation

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface StudentCompiledClassesPath {
    @Nonnull String value();  // file system path to compiled classes
}
```

| Aspect | Detail |
|---|---|
| **Target** | Test classes that use `PathLocationProvider` |
| **Retention** | `RUNTIME` — the annotation is available to ArchUnit's reflection-based `LocationProvider` at test time |
| **Usage** | `@StudentCompiledClassesPath("build/classes/java/main")` on the instructor's test class |

---

## 13 Processing Pipeline (Overview)

The following diagram shows the end-to-end flow from a `SecurityPolicy` object to enforced security tests:

```
                    SecurityPolicy (parsed record)
                           │
                           ▼
           ┌───────────────────────────────┐
           │ TestCaseAbstractFactory       │  ← Constructor (Template Method)
           │ AndBuilder                    │
           ├───────────────────────────────┤
           │ Step 1: Inject tools          │  Creator, Writer, Executer,
           │                               │  EssentialDataReader, ProjectScanner
           │ Step 2: Resolve modes         │  BuildMode, ArchitectureMode, AOPMode
           │ Step 3: Load essential data   │  ← EssentialDataYAMLReader reads YAML
           │ Step 4: Extract config        │  ← from Policy (fail-closed) or Scanner
           │ Step 5: Guard package         │  ← ReservedPackageGuard.validatePackage()
           │ Step 6: Create test cases     │  ← JavaCreator generates tests
           └───────────┬───────────────────┘
                       │
        ┌──────────────┼──────────────┐
        ▼              ▼              ▼
   Architecture    AOP Test      Phobos Test
   TestCases       Cases         Cases
        │              │              │
        └──────────────┼──────────────┘
                       │
          ┌────────────┴────────────┐
          ▼                         ▼
   writeTestCases()          executeTestCases()
          │                         │
          ▼                         ▼
   JavaWriter                 JavaExecuter
   ├─ Architecture files      ├─ Configure agent (7 settings)
   ├─ AOP files               ├─ Run architecture tests (static)
   ├─ Localisation files      └─ Run AOP tests (dynamic)
   └─ Phobos files
          │                         │
          ▼                         ▼
   List<Path>               SecurityException if
   (generated files)         student code violates policy
```

---

## 14 End-to-End Example

**1. Instructor writes `SecurityConfiguration.yaml`:**

```yaml
thisPolicyFileCompliesToThePolicyVersion: 2
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION
  theSupervisedCodeUsesTheFollowingPackage: com.student
  theMainClassInsideThisPackageIs: "Main"
  theFollowingClassesAreTestClasses:
    - com.student.test.SecurityTest
  theFollowingResourceAccessesArePermitted:
    regardingFileSystemInteractions: []
    regardingNetworkConnections: []
    regardingCommandExecutions: []
    regardingThreadCreations: []
    regardingPackageImports: []
    regardingTimeouts:
      - timeout: 5000
```

**2. Instructor writes a JUnit test:**

```java
import de.tum.cit.ase.ares.api.Policy;
import org.junit.jupiter.api.Test;

class SecurityTest {
    @Test
    @Policy("SecurityConfiguration.yaml")
    void studentCodeMustNotAccessFileSystem() {
        com.student.Main.main(new String[]{});
    }
}
```

**3. What happens inside this package at runtime:**

1. The `SecurityPolicyJavaDirector` calls `JavaTestCaseFactoryAndBuilder.builder()` with all 12 parameters.
2. The `TestCaseAbstractFactoryAndBuilder` constructor begins:
   - **Mode Resolution:** `BuildMode.GRADLE`, `ArchitectureMode.WALA`, `AOPMode.INSTRUMENTATION`.
   - **Essential Data:** `EssentialDataYAMLReader` reads `EssentialPackages.yaml` (→ `java.lang`, `java.io`, `org.aspectj`, etc.) and `EssentialClasses.yaml` (→ 18 Ares classes).
   - **Policy Extraction:** `packageName = "com.student"`, `mainClass = "Main"`, `testClasses = ["com.student.test.SecurityTest"]`, `resourceAccesses` = all empty (fully restrictive).
3. `JavaCreator.createTestCases()` runs:
   - Computes the classpath: `build/classes/java/main`.
   - Imports `JavaClasses` and builds a WALA `CallGraph` (cached).
   - Computes allowed packages: `{java.lang, java.io, org.aspectj, …}` (the rule adds the student's own packages when it runs).
   - **Priority test cases:** `NATIVE_CODE`, `AGENT_ATTACH`, `ENVIRONMENT_ACCESS`, and `MODULE_SYSTEM` architecture tests (always-on, generated first).
   - **Variable test cases:** Since all resource-access lists are empty, for each category (FS, Network, Command, Thread) both an `ArchitectureTestCase` **and** an `AOPTestCase` are created (automatic escalation).
   - **Fixed test cases:** `PACKAGE_IMPORT`, `TERMINATE_JVM`, `REFLECTION`, `SERIALIZATION`, `CLASS_LOADING`, and `JNDI_INJECTION` architecture tests (always-on).
4. `JavaWriter.writeTestCases()` serialises ArchUnit test files, Instrumentation configuration, and Phobos configs into `src/test/java/com/student/`, and localisation properties into `src/resources/ares/api/localization/`.
5. `JavaExecuter.executeTestCases()`:
   - Configures the ByteBuddy agent with `restrictedPackage = "com.student"` and `allowedListedClasses`.
   - Runs the WALA-based architecture tests → if `com.student.Main` calls `java.io.File` anywhere in the call graph, the test fails.
   - Configures the AOP interception rules → when `Main.main()` runs, any `File.read()` call is intercepted and throws `SecurityException`.

---

## 15 Troubleshooting

| Problem | Possible Cause | Solution |
|---------|---------------|----------|
| `NullPointerException` in `JavaTestCaseFactoryAndBuilder.build()` | A mandatory builder parameter (creator, writer, executer, essentialDataReader, projectScanner, or an essential-data path) was not set | Ensure all 7 mandatory parameters are set before calling `build()` |
| `NullPointerException` with message "essentialClassesPath must not be null" | The path to `EssentialClasses.yaml` was not provided | Verify that the director or builder sets `essentialClassesPath` and `essentialPackagesPath` |
| `SecurityException` from `EssentialDataYAMLReader` — "read failed" or "data bind failed" | The `EssentialClasses.yaml` or `EssentialPackages.yaml` file is malformed or missing | Check that the YAML files exist at the expected classpath location and have the correct schema (7 list fields each) |
| Architecture tests pass but runtime enforcement is missing | The Java agent JAR is not loaded via `-javaagent` | See the [Maven](/instructor/protect-a-java-project/postcompile/maven) or [Gradle](/instructor/protect-a-java-project/postcompile/gradle) walkthrough for agent setup |
| Scanner detects the wrong package name | The most-frequent-package heuristic picks a utility package instead of the student's main package | Specify `theSupervisedCodeUsesTheFollowingPackage` explicitly in the security policy YAML |
| Scanner finds no test classes | Java source files do not contain test annotations (or `extends TestCase`), or files are not under the test source directory | Specify `theFollowingClassesAreTestClasses` explicitly in the security policy YAML (note: with a policy present, test classes come **only** from the policy — the scanner is not consulted) |
| `SecurityException` from `PathLocationProvider` — "can only be used on classes annotated with…" | The test class using `PathLocationProvider` is missing the `@StudentCompiledClassesPath` annotation | Add `@StudentCompiledClassesPath("build/classes/java/main")` to the test class |
| Call-graph analysis is slow | WALA call-graph construction is computationally expensive for large projects | Switch to `ArchitectureMode.ARCHUNIT` (rule-based, faster but less precise), or ensure the cache is not invalidated between runs |

---

## 16 Glossary

| Term | Meaning |
|------|---------|
| **Abstract Factory** | A design pattern that provides an interface for creating families of related objects (here: architecture tests and AOP tests) without specifying their concrete classes. |
| **Template Method** | A design pattern where an abstract class defines the skeleton of an algorithm in a method, deferring some steps to subclasses. Here, the constructor of `TestCaseAbstractFactoryAndBuilder` fixes the 6-step initialisation sequence. |
| **Strategy Pattern** | A design pattern that defines a family of interchangeable algorithms. Here: `Creator`, `Writer`, `Executer`, `ProjectScanner`, and `EssentialDataReader` are all strategy interfaces with swappable implementations. |
| **AOP (Aspect-Oriented Programming)** | A technique for intercepting method calls at defined points ("pointcuts") without modifying the original code. Ares uses AOP to block forbidden I/O operations at runtime. |
| **ArchUnit** | A Java library for checking architecture rules on compiled bytecode (e.g., "no class in package X may call class Y"). |
| **WALA** | A static analysis framework that builds inter-procedural call graphs to detect forbidden API usage even through chains of method calls. |
| **AspectJ** | A compile-time AOP framework that weaves interception code directly into bytecode. |
| **Instrumentation (Java Agent)** | A runtime AOP approach using the `java.lang.instrument` API and ByteBuddy. A Java agent modifies class bytecode at load time. |
| **ByteBuddy** | A library for creating and modifying Java classes at runtime, used by Ares to implement the instrumentation agent. |
| **Phobos** | A further test framework within Ares that generates test cases for file-system interactions, network connections, and timeout enforcement. |
| **Essential Packages / Classes** | Packages and classes that Ares itself needs at runtime (e.g., JUnit, ArchUnit, ByteBuddy, Ares internals). These are always permitted, regardless of the security policy, to prevent the test framework from blocking itself. |
| **Automatic Escalation** | When the security policy declares no permissions for a resource category (e.g., no file-system permissions), the `JavaCreator` generates both an architecture test (static) and an AOP test (dynamic) for that category, providing double protection. |
| **Three-Parted File** | A generated file consisting of a Header template, a dynamically built Body, and a Footer template. Used by the `Writer` to produce all test-case source files. |
| **`ResourceAccesses`** | A record from the `policy` package that holds six lists of permissions: file-system, network, command, thread, package-import, and timeout. The factory uses this record to decide which test cases to generate. |

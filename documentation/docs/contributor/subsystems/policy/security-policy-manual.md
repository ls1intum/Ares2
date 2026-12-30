---
title: "Security Policy Manual"
sidebar_position: 5
description: "Full reference for the Ares 2 security policy file: structure, every supported option and how each is enforced."
---

:::tip[Simple Story]
This page is the full guide to the rule sheet, for the head teacher who writes one. It explains
every line, what it means and what happens when they set it.

The rule sheet only lists what a pupil is allowed to do; everything it leaves out is forbidden.
Two traps catch head teachers most often. The teacher follows the rule sheet only for a
question that says when the pupil hears the result: straight away, or after the whole
examination. Any other question runs with nobody following the rule sheet. And a time limit on
the rule sheet bounds nothing yet; the teacher's stopwatch does.

[Who is who](/instructor/who-is-who)
:::

> **Audience:** IT-Education experts with no security background.
> **Scope:** All classes inside `SecurityPolicy.java`, and the `policySubComponents` package.
> **Ares Version:** 2.2.2

**Related documentation:**
- [Precompile or Postcompile](/instructor/protect-a-java-project/precompile-or-postcompile), and from there the walkthrough for your build tool
- [Security Policy Reader and Director Manual](reader-and-director.md), internal processing pipeline

---

## 1. Prerequisites

- **Java 17** or later
- **Gradle** or **Maven 3.8+** for building, with versions compatible with the AspectJ and test plugins used by the project
- **JUnit 5** (Jupiter) for test execution
- **Ares 2**

---

## 2. Purpose: What Problem Does This Solve?

When you teach programming exercises, you need to prevent students from performing dangerous operations, such as deleting files, accessing the network, or executing system commands, that could compromise your grading infrastructure or other students' work. Writing manual security tests for each operation is tedious and error-prone.

Ares 2 automates this by letting you write a simple **security policy** (a YAML configuration file) that declares exactly which operations are allowed and which are forbidden. The system then automatically generates and runs security tests that enforce your policy, catching violations before they cause damage.

This manual covers how to write these policies.

> **Static/runtime boundary:** Static ArchUnit or T. J. Watson Libraries for Analysis (WALA) rules deny an entire
> operation domain only when that domain has no allowance. Once a policy grants
> any file, network, command or thread permission, argument-sensitive enforcement
> belongs to AspectJ or instrumentation. A narrow allowance therefore removes the
> domain-wide static deny rule, while every non-matching runtime operation remains
> forbidden. The reviewed interception inventory is maintained in
> [EnforcementModel.md](enforcement-model.md).

---

## 3. Introduction

### 3.1 What is a Security Policy?

A security policy is a simple configuration file that acts as an allowlist. It specifies:

- Which files can be read, written, created, or deleted
- Which network connections can be opened, and whether data can be sent or received
- Which system commands can be executed
- Which threads (by class) can be created and how many of each
- Which Java packages can be imported
- How long the code can run

**Key principle:** Everything is forbidden by default. You only grant the permissions that are absolutely necessary for the exercise.

---

## 4. Architecture Overview

The architecture follows multiple well-known software design patterns. The table below summarises them for reference, understanding these patterns is **not required** to use Ares.

<details>
<summary>Click to expand: Design Pattern Reference</summary>

| Pattern | Where it is used | Why |
|---|---|---|
| **Builder Pattern** | `SecurityPolicy`<br/>`SupervisedCode`<br/>All `*Permission` records | Ares security policies involve many optional fields (file permissions, network permissions, thread permissions, etc.). The Builder pattern lets instructors configure only the permissions they need, in any order, while guaranteeing that the resulting objects are immutable and fully validated, preventing misconfigured policies from reaching the test-generation stage. |
| **Immutable Value Objects (Java Records)** | All classes in `policySubComponents` package<br/>Key data containers like `ResourceAccesses` | Security policies must not be accidentally modified after parsing, a mutated permission list could silently weaken security enforcement. Java Records guarantee immutability, provide automatic `equals()`, `hashCode()`, and `toString()`, and make the policy data model inherently thread-safe and self-documenting. |
| **Strategy Pattern** | `SecurityPolicyReader` → `SecurityPolicyYAMLReader`<br/>`SecurityPolicyDirector` → `SecurityPolicyJavaDirector` | Ares must support different policy file formats, currently YAML and potentially JavaScript Object Notation (JSON) or TOML in the future, and different target programming languages (currently Java, potentially Python or other languages). The Strategy pattern allows each combination to be implemented as an independent, swappable subclass without modifying the core orchestration logic, adhering to the Open/Closed Principle. |
| **Factory Method** | `createRestrictive()` on permission records | Ares needs to provide sensible default instances for permission records. These factory methods return maximally restrictive (all-denied) default instances so that callers can start from a secure baseline. |

</details>

> For detailed information on the internal processing pipeline (readers, directors, test case generation), see the [Security Policy Reader and Director Manual](reader-and-director.md).

---

## 5. Quick Start

### 5.1 Step 1: Create a Policy File

Create a file named `SecurityPolicy.yaml` in your project root:

```yaml
thisPolicyFileCompliesToThePolicyVersion: 1
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION
  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.aet"
  theMainClassInsideThisPackageIs: "Main"
  theFollowingClassesAreTestClasses: []
  theFollowingResourceAccessesArePermitted:
    regardingFileSystemInteractions: []
    regardingNetworkConnections: []
    regardingCommandExecutions: []
    regardingThreadCreations: []
    regardingPackageImports: []
    regardingTimeouts: []
```

This policy forbids all file, network, command and thread operations.

> **`thisPolicyFileCompliesToThePolicyVersion` is required.** Ares 2.2.2 accepts only `1`; Ares 2.3.0 accepts `1` and `2`, and needs `2` as soon as the policy sets a category under `theFollowingTestBehaviorIsConfigured` (7.7). Ares refuses a policy file that omits it or declares another value when it loads the file.

> **On timeouts:** `regardingTimeouts` is parsed and validated into the policy model, but timeouts belong to the Phobos test-case family, whose in-process execution has not been migrated across yet, so a value there does not bound test execution in Ares 2.2.2. Use [`regardingTheStrictTimeoutForTheTestCases`](#77-test-behaviour-configuration) or [`@StrictTimeout`](#12-glossary) where a test needs a deadline. The policy setting needs Ares 2.3.0; on Ares 2.2.2, use `@StrictTimeout`. The list must still be present, because all six lists are structurally required. See [Section 8.6](#86-timeout-permissions).

### 5.2 Step 2: Apply the Policy to Your Test

```java
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import org.junit.jupiter.api.Test;

public class ExerciseTest {

    @Public
    @Policy(value = "SecurityPolicy.yaml", withinPath = "classes/java/main/com/student")
    @Test
    void testStudentSolution() {
        // Your test code here
        // Student code will be restricted by the policy
    }
}
```

The `@Policy` annotation has three parameters:

| Parameter | Type | Default | Description |
|-----------|------|---------|-------------|
| `value` | `String` | `""` | The path to the security policy YAML file, **relative to the project root**. For example, `"SecurityPolicy.yaml"` refers to a file at the top level of your project. You can place policies in subdirectories, e.g., `"policies/FileIOPolicy.yaml"`. Ares 2 reads this file at test startup and configures all security restrictions accordingly. |
| `withinPath` | `String` | `""` | The path to the **compiled** student bytecode, **relative to the build output directory**. This tells Ares 2 which `.class` files to monitor and restrict. The path must match the package structure of the supervised student code. See the mapping table below. |
| `activated` | `boolean` | `true` | Whether the policy is active. Set to `false` to run in **unprotected mode** (AOP settings are reset and policy enforcement is skipped). |

> **Note:** `JupiterSecurityExtension` evaluates `activated`. Setting `@Policy(activated = false)` is the only way to disable enforcement for a supervised test.

<!-- -->
> **Important:** The `@Policy` annotation can be placed on the **test method** or on the **test class**. A class-level annotation applies to all test methods in that class and its nested test classes. Resolution proceeds from the method through the innermost test class to its enclosing classes, so the nearest annotation takes precedence (policies are not merged).

**`withinPath` mapping, project structure to bytecode path:**

| Build Tool | Student package | Source files location | `withinPath` value |
|---|---|---|---|
| Gradle | `com.student` | `src/main/java/com/student/` | `classes/java/main/com/student` |
| Gradle | `de.tum.cit.aet` | `src/main/java/de/tum/cit/aet/` | `classes/java/main/de/tum/cit/aet` |
| Maven | `com.student` | `src/main/java/com/student/` | `classes/com/student` |
| Maven | `de.tum.cit.aet` | `src/main/java/de/tum/cit/aet/` | `classes/de/tum/cit/aet` |

> **Rule of thumb:** Take the package name, replace dots with `/`, and prepend `classes/java/main/` (Gradle) or `classes/` (Maven).

#### Supervision and Policy Interaction

The interaction between test annotations (`@Public`, `@Hidden`, `@Test`, `@PublicTest`, `@HiddenTest`) and the `@Policy` annotation determines how strictly student code is restricted:

| Scenario | Annotations | Resource Access |
|----------|-------------|-----------------|
| **No Supervision** | No Ares test annotation (a plain JUnit `@Test` alone counts as none), with or without `@Policy` | No Ares security code is activated at all, student code runs with no restrictions |
| **Supervision Without Policy** | `@PublicTest`/`@HiddenTest`, or `@Public`/`@Hidden` alongside a JUnit `@Test`, but **no** `@Policy` | Ares enforces a **restrictive default configuration**: file, network, command and thread access is denied. Package imports are restricted to every `java.*` package, the essential packages and each package of the supervised code with the packages below it. No execution timeout applies yet, see [Section 8.6](#86-timeout-permissions) |
| **Supervision With Policy** | `@PublicTest`/`@HiddenTest`, or `@Public`/`@Hidden` alongside a JUnit `@Test`, **and** `@Policy` | Student code can access **only allowed** supervised resources (explicit allowlist via policy) |

> **Opting out:** Once an Ares test annotation has registered the extension, the only way to disable enforcement is an explicit `@Policy(activated = false)`.

<!-- -->
> **Note:** `@PublicTest` and `@HiddenTest` are themselves executable test annotations and need no separate `@Test`. `@Public` and `@Hidden` only mark the test type, so they must accompany a JUnit test annotation.

### 5.3 Step 3: Run the Tests

When you run the tests, Ares 2 will automatically enforce the security policy. If student code tries to do something not explicitly permitted, the test fails with a clear error message.

> **What is next:** The Quick Start above covers the minimum to get up and running. The sections below explain the security model in detail and describe every permission type you can configure.

---

## 6. Understanding Security Policies

### 6.1 The Default-Deny Approach

Ares 2's behaviour depends on whether test supervision is active and whether a `@Policy` annotation is present. Supervision is activated by an **Ares** test annotation (`@Public`, `@Hidden`, `@PublicTest`, `@HiddenTest`), which carries the `@JupiterAresTest` meta-annotation that registers the extension. A plain JUnit `@Test` does **not** activate Ares, and neither does `@Policy`, which carries no `@ExtendWith` and registers nothing:

- **Without supervision** (no Ares test annotation present): Student code runs freely with no restrictions, whether or not a `@Policy` is present.
- **With supervision but no policy** (test annotation present, no policy annotation present): Ares 2 enforces a **restrictive default configuration**. It detects Maven or Gradle from the project root, uses ArchUnit and AspectJ as the analysis and enforcement modes, derives the supervised scope by scanning the project, and applies `ResourceAccesses.createRestrictiveWithoutPolicy()`, which denies file, network, command and thread access outright. Package imports are **restricted rather than eliminated**: Ares permits every `java.*` package, the essential packages it ships and the supervised code's packages, each with the packages below it. The recognised test classes open no package. The fallback constructs a 3,000 ms limit, but that becomes a Phobos test case, and the Phobos stage is not yet dispatched in-process, so no execution timeout applies today; use `@StrictTimeout` where a deadline is needed. Static ArchUnit rules are executed immediately; runtime interception in this mode relies on AspectJ weaving, so Ares refuses the run if a supervised class is not AspectJ-woven. The only opt-out is an explicit `@Policy(activated = false)`.
- **With supervision and a policy** (test annotation present, policy annotation present): Ares 2 enforces only the permissions explicitly listed in the policy file. Everything else is forbidden.

When you define a security policy file, you start with maximum security (everything forbidden) and selectively allow only what the exercise absolutely requires. Specifying an explicit `@Policy` annotation with a restrictive policy object (for example, `theFollowingResourceAccessesArePermitted` containing six empty lists) enforces default-deny for policy-controlled resources. This is stricter than supervision without a policy, which permits every `java.*` package. An explicit `@Policy` further lets you choose the configuration (build tool, analysis framework, enforcement mechanism) and selectively grant permissions.

### 6.2 What Can Be Controlled?

| Resource Type | What It Controls | Example |
|---------------|------------------|---------|
| File System | Reading, writing, creating, executing, and deleting files | Allow reading `input.txt` |
| Network | Opening connections, sending data, receiving data, and waiting for connections | Allow connecting to `api.example.com:443` |
| Commands | Executing system commands with specific arguments | Allow running `python --version` |
| Threads | Which thread classes can be created and how many of each | Allow up to 10 `java.lang.Thread` instances |
| Packages | Importing Java packages | Allow `java.util` (including subpackages via prefix match) |
| Timeouts | Declared maximum execution time. **Not enforced by the JUnit extension path in Ares 2.2.2**; use `@StrictTimeout` for an actual deadline | Record an intended limit of 10 seconds |

### 6.3 What Cannot Be Controlled?

The security policy does not cover the following resource types. They are enforced by static analysis only (no runtime enforcement) or not covered at all:

| Resource Type | What It Controls | Example |
|---------------|------------------|---------|
| Class Loading | Dynamic loading of classes via `java.lang.ClassLoader` and subclasses | Block `URLClassLoader.loadClass()` |
| Environment | Reading/writing environment variables (`System.getenv`), system properties (`System.getProperty`/`setProperty`), `ProcessHandle` metadata, and `java.lang.management` | Block `System.getenv("SECRET")` |
| Exhaustion | Denial-of-service attacks through resource exhaustion: memory, CPU, file handles, threads, disk space, infinite loops, stack overflow, fork bombs, log flooding | Block `new byte[Integer.MAX_VALUE]` |
| JNDI | JNDI lookup access via `InitialContext` and `InitialDirContext`, which are the LDAP, RMI and Domain Name System (DNS) injection paths | Block `new InitialContext().lookup("ldap://...")` |
| Java Virtual Machine (JVM) Termination | Terminating the JVM via `System.exit()`, `Runtime.exit()`, `Runtime.halt()`, and Java Development Kit (JDK) tool `main()` methods | Block `System.exit(0)` |
| Module System | JPMS module boundary crossings: internal application programming interface (API) access, `setAccessible` bypass, `Module.implAddOpens`/`implAddExports`, `MethodHandles.privateLookupIn` | Block `field.setAccessible(true)` on module-internal fields |
| Native Code | Loading native libraries (`System.loadLibrary`, `System.load`, `Runtime.loadLibrary`, `Runtime.load`) and `sun.misc.Unsafe` operations (memory allocation, CAS, direct byte buffers) | Block `System.loadLibrary("native")` |
| Reflection | Roughly 190 methods in `java.lang.reflect.*`, `java.lang.invoke.*`, `Class.forName()`, `Method.invoke()`, `Field.set()`, `Proxy.newProxyInstance()`, `sun.misc.Unsafe`, `java.lang.foreign.*` (FFI/Panama) | Block `Method.invoke(obj, args)` |
| Serialisation | Java object serialisation via `ObjectInputStream` and `ObjectOutputStream` | Block `new ObjectInputStream(stream).readObject()` |
| Test Utilities | Ares 2 test infrastructure classes that are listed in the policy as `theFollowingClassesAreTestClasses` to exempt them from security restrictions | Exempt `com.instructor.ExerciseTest` |
| Agent | JVM agent attach and instrumentation APIs: `Instrumentation` access, class redefinition/retransformation, `VirtualMachine.attach`, `loadAgent` | Block `VirtualMachine.attach(pid)` |

---

## 7. The Security Policy File

### 7.1 File Format

Security policies are written in YAML format. YAML uses indentation (spaces, not tabs) to show structure. Ares refuses a YAML alias, such as `*home`, and names its line and column. Write the value out each time. Put a text that starts with an asterisk in quotation marks.

### 7.2 Complete Structure

```yaml
# REQUIRED: The policy format version, 1 or 2. Version 2 is needed as soon as
# any category under theFollowingTestBehaviorIsConfigured is set, and for
# regardingNetworkListeners; any other value, or omitting the key, causes the
# policy to be rejected on load.
thisPolicyFileCompliesToThePolicyVersion: 2

regardingTheSupervisedCode:
  # REQUIRED: Which configuration to use
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION

  # REQUIRED in practice: the package containing student code. The schema tolerates
  # its absence, but a policy that is present must name it, or the run fails closed.
  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.aet"

  # OPTIONAL: The main class (if applicable)
  theMainClassInsideThisPackageIs: "Main"

  # REQUIRED: Your test classes (can be empty array if no test classes apply)
  theFollowingClassesAreTestClasses: []

  # REQUIRED: The permissions section (all sub-lists are required but can be empty)
  theFollowingResourceAccessesArePermitted:
    # REQUIRED list: File system permissions (can be empty array)
    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "data"           # REQUIRED
        readAllFiles: true                            # REQUIRED
        overwriteAllFiles: false                      # REQUIRED
        createAllFiles: false                         # REQUIRED
        executeAllFiles: false                        # REQUIRED
        deleteAllFiles: false                         # REQUIRED
    
    # REQUIRED list: Network connections (can be empty array). A version 1 file
    # also needs openConnections, sendData and receiveData here, see 8.2.
    regardingNetworkConnections:
      - onTheHost: "api.example.com"                  # REQUIRED
        onThePort: 443                                # REQUIRED

    # OPTIONAL list, version 2 only: Ports to wait on for connections
    regardingNetworkListeners:
      - listenOnThePort: 8080                         # REQUIRED
        exposeOnThePort: 18080                        # OPTIONAL, with the next field
        acceptConnectionsFrom:                        # OPTIONAL, with the field above
          - "192.0.2.0/24"
    
    # REQUIRED list: Command executions (can be empty array)
    regardingCommandExecutions:
      - executeTheCommand: "echo"                     # REQUIRED
        withTheseArguments:                           # REQUIRED (can be empty list)
          - "hello"
    
    # REQUIRED list: Thread creations (can be empty array)
    regardingThreadCreations:
      - createTheFollowingNumberOfThreads: 5         # REQUIRED
        ofThisClass: "java.lang.Thread"              # REQUIRED
    
    # REQUIRED list: Package imports (can be empty array)
    regardingPackageImports:
      - importTheFollowingPackage: "java.util"       # REQUIRED
    
    # REQUIRED list: Timeouts (can be empty array)
    regardingTimeouts:
      - timeout: 10000                               # REQUIRED (milliseconds)

  # OPTIONAL: Behaviour of the tests, see 7.7. Every category inside is optional.
  theFollowingTestBehaviorIsConfigured:
    regardingTheStrictTimeoutForTheTestCases:
      theStrictTimeoutIs: "2 SECONDS"                # REQUIRED within this category
      theGracePeriodIs: "200 MILLISECONDS"           # OPTIONAL

    regardingTheOutputOfTheTestCases:
      theOutputIsMirrored: false                     # OPTIONAL, defaults as shown
      theMaximumNumberOfOutputCharactersIs: 5000000  # OPTIONAL, defaults as shown
      theInputAndOutputAreManagedBy: IO_TESTER       # OPTIONAL: IO_TESTER, NONE or CUSTOM

    regardingTheFailureFeedbackForTheTestCases:
      onlyPrivilegedExceptionsAreReported: false     # OPTIONAL, defaults as shown
      theFailureMessageForOtherExceptionsIs: "Test failed."  # OPTIONAL, defaults as shown
      theSecurityViolationFeedbackLevelIs: HIGH      # OPTIONAL: DEBUG, HIGH, MEDIUM or LOW

    regardingTheVisibilityAndScheduleOfTheTestCases:
      theDeadlineIs: "2026-12-24 23:59 Europe/Berlin"               # REQUIRED in this category
      theDeadlineIsExtendedBy: "36 HOURS"                           # OPTIONAL
      theHiddenTestsAreRunBefore: "2026-11-01 00:00 Europe/Berlin"  # OPTIONAL
      testsNotListedHereAreHidden: false                            # REQUIRED in this category
      theFollowingTestsAreHidden: [ "org.example.PenguinTest#name" ] # OPTIONAL
      theFollowingTestsArePublic: [ "org.example.ParrotTest" ]       # OPTIONAL
```

### 7.3 Configuration Options

Choose the configuration that matches your project setup:

| Configuration | Build Tool | Architecture Analysis | Runtime Enforcement |
|---------------|------------|----------------------|---------------------|
| `JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ` | Maven | ArchUnit | AspectJ |
| `JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION` | Maven | ArchUnit | Java Agent |
| `JAVA_USING_MAVEN_WALA_AND_ASPECTJ` | Maven | WALA | AspectJ |
| `JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION` | Maven | WALA | Java Agent |
| `JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ` | Gradle | ArchUnit | AspectJ |
| `JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION` | Gradle | ArchUnit | Java Agent |
| `JAVA_USING_GRADLE_WALA_AND_ASPECTJ` | Gradle | WALA | AspectJ |
| `JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION` | Gradle | WALA | Java Agent |

### 7.4 Supervised Code Package

The `theSupervisedCodeUsesTheFollowingPackage` field specifies the root package name where the student code is located. This field helps Ares 2 identify which classes are part of the student code and should be subject to security restrictions.

**Field Properties:**
- **Type:** String
- **Required:** In practice yes. The YAML schema and the Java record both tolerate its absence, but once a policy is present the factory rejects a missing or blank package with a `SecurityException` rather than guessing the scope, because an undetermined scope would silently disable enforcement for the dynamic domains. Omit it only on the no-policy path, where the package is derived by scanning instead.
- **Description:** The fully qualified base package name of the student submission

**Examples:**

Using a shallow package prefix:

```yaml
theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.aet"
```

This matches all classes under `de.tum.cit.aet` (including `de.tum.cit.aet.solution`, `de.tum.cit.aet.util`, etc.).

Using a deep package path:

```yaml
theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.aet.solution"
```

This matches only classes under `de.tum.cit.aet.solution` and its subpackages, excluding `de.tum.cit.aet.util`.

**Subpackages:** Matching uses a **prefix match** (`startsWith`). A value like `"de.tum.cit.aet"` matches all classes in that package and all subpackages. Choose the package depth based on your exercise structure.

### 7.5 Main Class

The `theMainClassInsideThisPackageIs` field names the main class of the supervised student code. Ares 2 checks its shape and hands it on, but no check reads it. `JavaAOPTestCaseSettings.mainClass` stores it and no aspect-oriented programming (AOP) advice consults that field. No copied template has a placeholder for it, and the WALA call graph starts from every method of the analysed classes. A name that matches no class therefore changes nothing, and Ares 2 does not refuse it.

**Field Properties:**
- **Type:** String
- **Required:** No (if omitted, Ares 2 auto-detects by scanning all `.java` files for `public static void main(String[] args)`, preferring classes named `Main` or `Application`, and defaulting to `"Main"` if none is found)
- **Description:** The simple class name (without package prefix) of the main class

**Example:**

```yaml
theMainClassInsideThisPackageIs: "Main"
```

**Subpackages:** Not applicable, this is a simple class name (e.g., `"Main"`), not a package path. It is used alongside the supervised package name but not combined into a fully qualified name for matching purposes.

### 7.6 Test Classes

The `theFollowingClassesAreTestClasses` field lists the fully qualified names of test classes that belong to the instructor and should be treated as test code. These classes are exempt from security restrictions so they can freely access resources, invoke student code, and verify results. Without this exemption, test setup and assertions would themselves be blocked by the security policy.

**Field Properties:**
- **Type:** Array of strings
- **Required:** Yes (the field must be present, `SupervisedCode` rejects a `null` array, but it can be an empty array `[]` if all test code is external to the supervised package. With a policy present, the exempt test classes come **only** from this list, Ares is fail-closed here and never derives the exemption set by scanning the student-controlled project. Auto-detection by scanning happens only on the no-policy fallback path.)
- **Description:** List of fully qualified test class names that are trusted and not subject to security restrictions

**Examples:**

List every test class by its fully qualified name:

```yaml
theFollowingClassesAreTestClasses:
  - "com.instructor.ExerciseTest"
  - "com.instructor.AdvancedTest"
  - "com.instructor.utils.HelperTest"
```

**Matching:** an entry matches a class name **exactly** and covers the classes declared inside that class, as the class's own compiled file lists them in its `NestMembers` attribute. So `"com.instructor.ExerciseTest"` covers `com.instructor.ExerciseTest$Inner` and its anonymous and local classes. A separate class that a student names `com.instructor.ExerciseTest$Evil` gains nothing, and neither does `com.instructor.ExerciseTestOther`. In Postcompile, Ares refuses to run when the compiled supervised code contains a class carrying one of the covered names; Precompile has no such check. In Postcompile, the static architecture rules and the runtime advice compare the same names, so both layers behave alike; the architecture rules that Precompile generates do not receive this list. A nested entry such as `com.instructor.Outer$ExerciseTest` covers only that class, not the classes declared inside it.

**Verification:** in both modes, Ares looks up every entry in the compiled test output before it creates any security test. It stops with an error unless it finds a class file there that its reader accepts and that declares that exact name. An entry for a class nobody compiled therefore never becomes an exemption a student class of that name could take over. Compile the tests before generating or running, and in Precompile regenerate after changing them.

> **Package names and package prefixes do not work here.** An entry such as `"com.instructor"` does **not** trust the classes beneath that package. Ares finds no compiled class of that name and stops with an error. Ares derives no package permission from an entry either, so `"com.instructor"` does not let the supervised code import that package. List each test class by its exact fully qualified name.

---

### 7.7 Test Behaviour Configuration

The `theFollowingTestBehaviorIsConfigured` field says how Ares runs and reports the tests, as opposed to which resources code can access. It holds the categories below, each optional. A policy without the field, or with it empty, behaves exactly as before. A policy that sets any category must declare `thisPolicyFileCompliesToThePolicyVersion: 2`; Ares refuses a version 1 policy that sets one, and its message names the category and the version it needs.

The category and field names follow the proposal in issue #386, section C. They are not final until the advisor accepts them; [Policy Compatibility](./policy-compatibility.md) lists which release accepts which key.

Ares reads these settings once per policy file and test run, when the first test class that uses the file starts and before it supervises any of that class's test code. Every later test class of the run keeps that reading, so changing the file afterwards changes none of these settings. A build that starts a new Java Virtual Machine for each test class starts a new run each time, and each run reads the file again. Ares refuses each call it checks that changes a policy file of the test run, whatever the policy grants. That includes a file that only a later test class uses, as long as Ares knows that class, see [What no entry permits](/instructor/policy-reference/file-system-access#what-no-entry-permits). Any malformed value, unknown key or explicit `null` fails every test. A public test names the field in its failure. A test that `@Hidden` or `@HiddenTest` marks as hidden shows only `Hidden test failed.` To see which field it is, run a public test under the same policy file.

In a precompile exercise the generator reads these settings when it writes the exercise. Any malformed value, unknown key or explicit `null` stops the generator and names the field.

**Durations** such as `theStrictTimeoutIs`, `theGracePeriodIs` and `theDeadlineIsExtendedBy` are one text each. The text is a whole number, one space and the name of a Java `TimeUnit` in capitals: `NANOSECONDS`, `MICROSECONDS`, `MILLISECONDS`, `SECONDS`, `MINUTES`, `HOURS` or `DAYS`. `"2 SECONDS"`, `"500 MILLISECONDS"` and `"36 HOURS"` are durations; `"2s"`, `"2 seconds"`, `"2 SECOND"`, `"1 DAYS 12 HOURS"` and `"2"` are not. Ares refuses a YAML number such as `2` too, and its message names the field and lists the seven units.

#### 7.7.1 Strict timeout

`regardingTheStrictTimeoutForTheTestCases` gives every supervised test a time limit, as `@StrictTimeout` does per test. Ares stops a test that runs longer.

- `theStrictTimeoutIs` (duration, **required** once the category is present): the time limit, above zero.
- `theGracePeriodIs` (duration, optional): the time a stopped test gets to finish. At most one day; zero means at once. Without it, a test gets 50 ms. In Postcompile, code still running after that ends the run. The test fails with its timeout, and every later test fails with a message that names it. The code left loses every permission. Ares asks the test process to end with exit code 124 after ten more seconds, so the results so far reach the report. In Precompile, Ares halts the test process at once. The halted test has no result of its own there, so Gradle's report lists it as skipped while the build fails.

```yaml
theFollowingTestBehaviorIsConfigured:
  regardingTheStrictTimeoutForTheTestCases:
    theStrictTimeoutIs: "2 SECONDS"
    theGracePeriodIs: "200 MILLISECONDS"
```

In a postcompile exercise, a public test reports "execution timed out after …", even when privileged-only reporting is on.

**Instrumentation:** the Ares agent prepares each student class when Java loads it. In Postcompile, Ares loads all student classes once, before the time limit of the first test starts. If a student class needs a class that is missing or unreadable, Ares loads none of them early. The same holds if more than 32 classes extend each other in a row. Loading runs no student code, because the static initialisers still wait for the first use. In Precompile, the test that uses a class first pays for its preparation. With many classes this can take several seconds, so choose a generous limit there.

**Not `regardingTimeouts`:** the resource-access list `regardingTimeouts` (8.6) is a separate Phobos limit. This category is the one that bounds tests.

**Precompile:** the generator writes the limit, in nanoseconds, as constants of the class `GeneratedTestBehaviorSettings` in `de.tum.cit.ase.ares.generated`. Beside them it writes a JUnit extension that times every test, setup and teardown method, the test class's constructor and each dynamic test. Callbacks of other extensions, such as an instructor's `BeforeEachCallback`, run outside that time, so student code they call is not bounded by it. The extension times each step of reading a test factory's tests as well, so a step that does not return within the limit times out. Each step gets the limit afresh, so the time to read all of a factory's tests is not bounded as a whole. It reads them one after the other as JUnit does, so each dynamic test runs before the factory produces the next one. Each of those methods runs on a worker thread of its own, as with `@StrictTimeout`, so a `ThreadLocal` value set in a setup method is not visible in the test. The copied thread checks let these workers start only for the generated hook itself, which registers its class loader when JUnit loads it, before any test runs. When a second, different class loader registers a hook, the copied checks trust no hook at all and refuse their workers. One limit remains when the copied checks sit on the boot class path and no generated hook registers. There, a class loader that student code makes, holding its own copy of the hook and of `Messages`, passes that check. Every generated architecture test refuses making a class loader, and no policy can allow it. When a failure's class comes from student code and replaces one of the methods Java declares for failures, such as `getMessage` or `FileSystemException.getReason`, the report names only that class. None of the student's code runs while Ares builds the report. A test that runs past the limit fails with a `SecurityException` carrying the run-time text, `Ares Security Error (Reason: Student-Code; Stage: Execution): The execution timed out after`, followed by the limit, such as `100 ms`. The text names a limit below one millisecond in microseconds and nanoseconds, such as `500 µs`. Two cases show other text. A hidden test admitted to run that times out shows `Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.`, as any failed hidden test does (7.7.4). With privileged-only reporting on (7.7.3), a test that times out shows `Ares Security Error (Reason: Student-Code; Stage: Execution): The test timed out.`, without the limit.

#### 7.7.2 Output and I/O manager

`regardingTheOutputOfTheTestCases` chooses the I/O manager, as `@WithIOManager` does, and the output settings that apply to it, as `@MirrorOutput` does. Every field is optional.

- `theOutputIsMirrored` (boolean): `true` echoes what a test writes to `System.out` and `System.err` to the real console as well. A custom manager receives this setting but has to echo the output itself. Defaults to `false`.
- `theMaximumNumberOfOutputCharactersIs` (whole number): the limit on what a test writes to each stream. Ares counts it in characters, as Java counts the length of a text. An umlaut such as `ä` counts one, and so does a byte that is not valid UTF-8. A character beyond the basic range, as many emoji are, counts two. With `IO_TESTER`, a test that writes more fails, and the message names the stream: `Too much standard output` or `Too much standard error output`. A custom manager receives the limit but has to enforce it itself. Above zero; defaults to 5000000, so that recording short lines fits into the memory of a small JVM. A test that has to print more needs a higher limit of its own.
- `theInputAndOutputAreManagedBy` (`IO_TESTER`, `NONE` or `CUSTOM`): the manager. `IO_TESTER`, the default, records output and enforces the limit. `NONE` leaves output unrecorded, so the two output settings above do nothing, and Ares refuses them beside it. `CUSTOM` uses your own manager.
- `theCustomInputAndOutputManagerIs` (class name): the custom manager, required with `CUSTOM` and refused otherwise.

A custom manager must be one of your test classes, listed in `theFollowingClassesAreTestClasses` or nested in a listed class. Ares must load it from somewhere other than the student code, and it must be a concrete class implementing `IOManager` with a public constructor without parameters. Ares reads from the main class where the student code is. If the policy names none, or the student has not written it yet, Ares reads it from the other classes of the supervised package instead. It then takes an unlisted helper class of that package in the test folder for student code and refuses the manager. List such a class as a test class too. Ares checks this when it reads the policy and fails every test otherwise, naming the reason.

```yaml
theFollowingTestBehaviorIsConfigured:
  regardingTheOutputOfTheTestCases:
    theOutputIsMirrored: true
    theMaximumNumberOfOutputCharactersIs: 10000
```

**Precompile:** with `IO_TESTER`, the generator writes the two output settings as constants and a JUnit extension that applies the limit and echoes public output when asked. The extension shows nothing of a hidden test's output, but that output still counts toward the limit. With `NONE` it writes no output extension. `CUSTOM` stops the generator, because a precompile exercise has no Ares dependency to run the manager with.

#### 7.7.3 Failure feedback

`regardingTheFailureFeedbackForTheTestCases` says what a student sees when a public test fails. Every field is optional; the defaults are the behaviour without this category. There is no annotation for this any more: Ares 2.3.0 removed `@PrivilegedExceptionsOnly`.

- `onlyPrivilegedExceptionsAreReported` (boolean): `true` replaces the text of every failure except a blocked action and a privileged one with a fixed message. This includes a failing constructor, setup or teardown method; a test skipped by an assumption stays skipped, but shows the fixed message instead of its own reason, and none of the failures the skip carries. A failed `assumeThat` of AssertJ or `Assume` of JUnit 4 counts as such a skip. A skip of a class the student wrote fails with the fixed message. A privileged failure there keeps its own text, as in the test. A privileged failure keeps its text only while Ares can read it completely. When it carries more than 255 other failures, or a failure whose methods student code changed, the student sees only that the failure could not be read. A blocked action then shows only the kind of action, as at `MEDIUM`, even when another failure wraps, carries or collects it. At `LOW` it shows the `LOW` text. The student sees neither the text of the failures around it nor its target, hint or stack. Defaults to `false`.
- `theFailureMessageForOtherExceptionsIs` (text): the fixed message. Defaults to `"Test failed."` when omitted or blank. Students see it as a plain assertion failure without the Ares prefix, `java.lang.AssertionError: Test failed.`, so a wrong answer is not presented as a security violation.
- `theSecurityViolationFeedbackLevelIs` (`DEBUG`, `HIGH`, `MEDIUM` or `LOW`): how much a blocked action reveals. Defaults to `HIGH`. There the message names a file inside the project folder relative to that folder, and any other file by its full path. The hint at `DEBUG` still shows the full path. Choose `MEDIUM` to hide the names of files from students.

The feedback level governs what a report shows. It does not hide the text from the student's own code: code that catches the refusal can read the full message, which names only what that code tried itself, and can print it.

The feedback level decides every action Ares blocks at run time. In a precompile exercise it decides every action the copied checks block, and the failures of the generated ArchUnit and WALA tests:

| Level | What the student sees, for a blocked read of `/etc/passwd` |
|---|---|
| `DEBUG` | The `HIGH` message and a hint. For a blocked read, the hint reads `Allow it by granting the read permission on /etc/passwd in the security policy SecurityPolicy1.yml as:`. The entry to paste follows on the next lines.<br/>`- onThisPathAndAllPathsBelow: "/etc/passwd"`<br/>`  readAllFiles: true`<br/>`  overwriteAllFiles: false`<br/>`  createAllFiles: false`<br/>`  executeAllFiles: false`<br/>`  deleteAllFiles: false`<br/>The policy reader accepts the entry as written, and it grants only that action, with the scope below. Network, command and package-import entries look the same way. Under policy version 2, a network hint shows the host and port to connect to, or the port to wait on, without flags. For a blocked import in a postcompile exercise the hint holds one entry per blocked class. Each allows only that class and the classes nested in it. There a blocked use of a test class gets no hint, because no entry can allow it. In a precompile exercise the hint for a blocked import names only the category. For an action the architecture analysis blocks, whose exact target is not known, the hint names only the category. More cases get only the category: a command run with arguments, a target that is the wildcard `*`, and a file path holding a `${...}` placeholder. In a postcompile exercise, so does a command holding one. So do port zero and a value the policy reader refuses, such as a path holding a `*`. The reader rewrites a placeholder, and a policy reads port zero as every port. A file entry names `onThisPathAndAllPathsBelow`, so for a blocked directory the pasted entry allows the same action on every path below it as well. A blocked thread gets only the category as well. When no more of its limit is left, the hint says `Raise the number of the entry` instead, since one more entry changes nothing. A fixed architecture rule, such as using reflection, gets no hint, and so does an executable that does not resolve or a command Ares could not read: no entry lets such a call run. A network entry for a host name allows the same action on every subdomain as well, such as `api.example.org` for `example.org`; in a postcompile exercise the hint says so. Review a pasted entry's scope before you apply it. A policy built in code has no file name, so the hint says only "the security policy". |
| `HIGH` (default) | The full message: `Ares Security Error (Reason: Student-Code; Stage: Execution): com.student.Main.run tried to illegally read the file /etc/passwd via java.io.FileInputStream.<init> (called by com.student.MainTest.runTest), but was blocked by Ares, because no rule in the policy allows this file.` |
| `MEDIUM` | `Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally read a File, but was blocked by Ares.` Only the kind of action: reading, overwriting, creating, executing or deleting a file, opening a network connection, sending or receiving data over it, executing a command or creating a thread. A precompile exercise names manipulating a thread as well. No target or caller, and no stack. An action the architecture analysis blocks shows the `LOW` text. |
| `LOW` | `Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally violate a policy, but was blocked by Ares.` No action, target or caller, and no stack. |

Every text exists in English and German.

At `HIGH`, a blocked action inside another failure shows its full message first, and the failure around it follows as a suppressed one. This covers a blocked action in a static initialiser, which Java wraps in an `ExceptionInInitializerError`. A failure whose own text already holds the message keeps its report, except an abort: a test whose abort carries a blocked action fails. Java answers every later use of a class whose initialiser failed with a `NoClassDefFoundError`. That error only quotes the blocked action. At `HIGH` it is reported as it is, and at `DEBUG` the quoted text shows without a hint. At `MEDIUM`, at `LOW` and with `onlyPrivilegedExceptionsAreReported` it shows the `LOW` text, since the quote does not say which kind of action was blocked.

Errors in Ares itself (`Reason: Ares-Code`) are never shortened and never get a hint. A student who creates an exception that looks like a blocked action gets no special treatment: only the exceptions Ares's own checks create follow the level.

**Caught refusals:** a blocked action fails a test only if its `SecurityException` reaches Ares. If the tested code or the test catches it, or it ends only a thread that the test started, the result of the test stays as it is. In a postcompile exercise Ares then writes one line to the standard error output once the test is over, even if the test failed for another reason:

```text
Ares note on PenguinTest.readsTheFile: this action was refused, but the refusal is not the reported failure of the test: ...
```

The rest of the line follows the feedback level, as the table shows. A line break in it appears as `\n`. Ares shows equal lines once per test, keeps at most 20 different refusals and leaves out the refusal it reports as the failure. If a failure groups several refusals, as with `assertAll`, only the first is left out. The line goes to the error output Ares found before any student code ran, so it does not count towards the output limit of the test.

Ares writes no such line for a hidden test. It writes none for a public test either if the same top-level class or a class nested in it holds a hidden test. A static class inside another class counts as a class of its own here, as it does for JUnit. Put public tests in a class of their own to see the lines. Some refusals never get a line:

- one on a thread that an earlier test started, or that does not inherit thread-local values, such as some threads of the common pool
- one in `@BeforeAll`, `@AfterAll` or an argument source, which belongs to no single test
- one that Ares throws as a plain `SecurityException`, such as a missing setting
- any refusal in a precompile exercise

A refusal because the project does not fit the policy, such as a class outside the supervised package, always shows its full message, even at `LOW` or with `onlyPrivilegedExceptionsAreReported`. It names what has to be corrected before any test can run.

A precompile exercise runs its generated architecture checks once before the first test. If one of them finds a blocked action, no test runs, and the message follows the level too: at `MEDIUM` and `LOW` it is the `LOW` text, without the name of the check.

Ares spends at most two seconds searching a failure for a blocked action, and at most two more preparing its report. When student code inside the failure takes longer, for example a message that never returns, the student sees only the blocked action Ares found, or else that the failure could not be read. If that code ignores Ares's request to stop, Ares ends the test run, as it does for a test that ignores its strict timeout. At `MEDIUM` and `LOW`, Ares shows that a failure could not be read when student code changes any method of the failure, such as `getMessage`, `toString` or the reason of a file-system failure. The same holds when a group of AssertJ failures holds a list or a member written by the student. JUnit's and AssertJ's own assertion failures keep their text, JUnit 4's `assertEquals` included. AssertJ's `assumeThat` and JUnit 4's `Assume` build their text from the tested value, so at `MEDIUM` and `LOW` a failed one skips its test with the same fixed text.

The block below is an excerpt. Paste it under `regardingTheSupervisedCode`, indented two spaces, beside `theFollowingResourceAccessesArePermitted`, in a policy that declares `thisPolicyFileCompliesToThePolicyVersion: 2`, as the complete structure in 7.2 shows. At the root of the file, Ares refuses it as an unknown key.

```yaml
theFollowingTestBehaviorIsConfigured:
  regardingTheFailureFeedbackForTheTestCases:
    onlyPrivilegedExceptionsAreReported: true
    theFailureMessageForOtherExceptionsIs: "Something went wrong."
    theSecurityViolationFeedbackLevelIs: LOW
```

**Precompile:** the generator writes the three values as constants and a JUnit extension, but only when privileged-only reporting is on or the level is not `HIGH`. Otherwise JUnit shows each failure as it is, so a blocked action inside another failure appears only in its cause chain, after `Caused by:`. At `MEDIUM` and `LOW`, the extension shows a recognised blocked action only as the fixed texts above, the `MEDIUM` phrase chosen from the blocked action's kind, and never with the exception's own text. Without privileged-only reporting, a failure that holds no recognised blocked action keeps its own message there too. Below `HIGH` without privileged-only reporting, the search for a blocked action does not always reach the end of a failure. It stops at 256 attached failures, and it skips the cause of a failure whose class declares its own `getCause`, and the members of an `assertAll` group that do not come from opentest4j's own method. Such a `getCause` could run student code, so the search does not call it. It still reads the cause of an `InvocationTargetException`, an `UndeclaredThrowableException`, and a `NamingException` that keeps its own `getRootCause`. When the search still finds a recognised blocked action elsewhere, such as in a suppressed failure, that action shows as above. Otherwise the failure shows its type alone, even when it holds no blocked action. An aborted test, such as one whose assumption failed, stays aborted instead and shows none of its own reason, at most its type. Without privileged-only reporting, the extension copies a failure without a blocked action before JUnit reads it, so the copy decides what the student sees. The copy shows a failure's type alone, without its text, when reading that text could run student code. That is the case when a class of the failure from outside the Java runtime and opentest4j replaces a method one of their classes above it declares. Examples are `getMessage`, `toString` and `FileSystemException.getReason`. The same holds when the failure's class builds its own text and its cause is such a failure, and for an `assertAll` group with such a member. It holds too for causes and groups nested deeper than eight levels. A replaced `getStackTrace` drops the stack as well. The copy applies this to every failure it holds as well, and it takes over at most 256 of them; beyond that, the whole failure shows its type alone. With privileged-only reporting on, a blocked action anywhere in a failure shows only the `MEDIUM` text, or the `LOW` text at `LOW`. That holds as well for one held as a cause, a suppressed failure or an `assertAll` member, as far as the search for it reaches. The search visits at most 256 attached failures and skips a part it cannot read. A blocked action it misses there is not shown: the failure shows the message of `theFailureMessageForOtherExceptionsIs` instead, and none of its own text. Its own message names a target the student chose, so the student sees neither it nor the failure around it. This privileged-only rule covers only the actions the copied checks block. A failing generated architecture test follows the level alone, whether privileged-only reporting is on or not, and the extension searches no failure it holds. At `HIGH` it keeps its full report, at `DEBUG` its report with the category hint, and at `MEDIUM` and `LOW` it shows the `LOW` text. A fixed rule, such as using reflection, gets no hint. Without privileged-only reporting, `DEBUG` shows a recognised blocked action's own message and stack. It adds the hint built from the action's parts, each cut to 200 characters; a target that reaches that length gets only the category. The generated hint names the policy file the generator read, such as `the security policy SecurityPolicy.yaml`. A failure that only wraps one shows the blocked action alone. In a generated exercise the copied checks sit in the exercise's own package, so a student class placed there could create such an exception. At `MEDIUM` and `LOW`, and with privileged-only reporting on, the most it can show is its kind of action; at `HIGH` and `DEBUG` without privileged-only reporting, its own message. A generated architecture test keeps the text of an error in Ares itself that the copied Ares classes raise, a plain `SecurityException` naming the reason `Ares-Code`, at every level. A refusal they raise because of student code, such as a compiled class declaring an invalid package, names the reason `Student-Code` and follows the level like a blocked access. The extension shortens a report that only quotes `Reason: Ares-Code`, such as one naming a source file a student chose, like any other. One failure keeps its own message: one thrown by another extension's callback, such as an instructor's `BeforeEachCallback`, because JUnit hands it to no extension that could replace it. Keep student code out of such callbacks. With privileged-only reporting on, a replaced failure is an `AssertionError` showing only the fixed message, such as `Something went wrong.`, as Ares reports it outside Precompile, and a test that ran out of time shows `Ares Security Error (Reason: Student-Code; Stage: Execution): The test timed out.`

#### 7.7.4 Visibility and schedule

`regardingTheVisibilityAndScheduleOfTheTestCases` sets, for the whole exercise, what `@Deadline`, `@ExtendedDeadline` and `@ActivateHiddenBefore` set per class or method, and what `@Hidden` and `@Public` say about a test.

- `theDeadlineIs` (text, **required**): the deadline, in the `@Deadline` format, ending in a time zone such as `Europe/Berlin` or `UTC`. Hidden tests run once it has passed.
- `theDeadlineIsExtendedBy` (duration, optional): added to the deadline, such as `"36 HOURS"`. It must be more than zero; leave the field out when the deadline needs no extension. The `@ExtendedDeadline` annotation keeps its own format, such as `1d 12h`; only this policy field uses the `TimeUnit` form.
- `theHiddenTestsAreRunBefore` (text, optional): a date in the same format, before which hidden tests run, as `@ActivateHiddenBefore` does. It must come before `theDeadlineIs` itself, without the extension. Ares refuses the policy when it is equal to or later than that date, because hidden tests then run at nearly every moment.
- `testsNotListedHereAreHidden` (boolean, **required**): whether a test no entry names is hidden (`true`) or left to its annotations (`false`). In a postcompile exercise it reaches only tests under Ares. A plain JUnit `@Test` in a class without `@PublicTest`, `@HiddenTest`, `@Public` or `@Hidden` still runs before the deadline and shows its result. So give every test class one of these annotations.
- `theFollowingTestsAreHidden` (list of text, optional): the hidden tests. A fully qualified class name (`org.example.PenguinTest`) covers every test in that class and in its nested classes. A class name followed by `#` and a method name (`org.example.PenguinTest#name`) covers every method of that name the class declares or inherits, but not one of a nested class. Write a nested class with dots (`org.example.PenguinTest.Inner`).
- `theFollowingTestsArePublic` (list of text, optional): the public tests, written the same way.

The nearest entry wins: a method entry on the test's own class, then one on each of its supertypes, then its class, then each class it is nested in. The method entries stop at the first class that declares a method of that name which is neither private nor static. Only when no entry names a test does `testsNotListedHereAreHidden` decide. In a postcompile exercise, an entry that matches no test class or method, that is on both lists, or that contradicts a test's own annotation fails every test with a `SecurityException` naming it. After the deadline, a hidden test shows only `Hidden test failed.` in its place. In a class marked `@Public` or `@Hidden`, Ares reports it once, for the class, before any of its tests runs. A class whose tests carry the annotations themselves reports it for every test.

```yaml
theFollowingTestBehaviorIsConfigured:
  regardingTheVisibilityAndScheduleOfTheTestCases:
    theDeadlineIs: "2026-12-24 23:59 Europe/Berlin"
    theDeadlineIsExtendedBy: "1 DAYS"
    testsNotListedHereAreHidden: true
    theFollowingTestsAreHidden:
      - "org.example.PenguinTest#secret"
    theFollowingTestsArePublic:
      - "org.example.PenguinTest#name"
      - "org.example.PenguinTest#swim"
```

These lists make hidden the default for every test, and make the `name` and `swim` tests of `PenguinTest` public. A test's own annotation decides first (7.7.5): `@PublicTest` and `@Public` keep a test public, and `@HiddenTest` and `@Hidden` keep it hidden. Ares accepts an entry that repeats what an annotation says and refuses one that contradicts it, so the example needs `secret` to carry `@HiddenTest` and `name` and `swim` `@PublicTest`. A class entry `org.example.PenguinTest` on the public list covers `secret` too and contradicts its annotation, so the example lists the public tests one by one. Ares supervises a test only when the test, its class or a class it is nested in carries one of these annotations, and `@Public` and `@Hidden` on a class count for its subclasses as well. A plain JUnit test with none of them is not under Ares and always shows its result. In postcompile, every test under Ares carries one of these annotations. For now, Ares checks the lists, but they change no test's type.

Before the deadline a hidden test does not run, unless its early-run date has not passed yet. That date is the method's `@ActivateHiddenBefore`, else the nearest class's, else `theHiddenTestsAreRunBefore` (7.7.5), so a method date that has passed holds the test back even while a later policy date has not. Otherwise it fails with a message naming the deadline, such as `Hidden tests will be executed after 2026-12-25 23:59:00 Europe/Berlin (UTC+01:00).` After the deadline, or before its early-run date, it runs. Until then its own constructor, `@BeforeEach` and `@AfterEach` do not run either and fail with the same message. A shared `@BeforeAll`, `@AfterAll` or constructor runs as soon as one test of its class, `@Nested` classes included, can run: a public test, or a hidden test whose own schedule allows it. Ares does not count a test or `@Nested` class marked `@Disabled`. A hidden class whose tests are all disabled is therefore held back before its deadline too, and under `@TestInstance(PER_CLASS)` it fails with the scheduling message. It cannot see which tests JUnit selected or switches off by another condition, so such a public test still lets the shared phases run. While none can, Ares skips the class's `@BeforeAll` and `@AfterAll` methods, so each test fails with its own message, and a shared constructor under `@TestInstance(PER_CLASS)` fails the whole class with that message. Ares reads the time once per top-level test class, at the first step of it that Ares sees, and decides everything in that class and its `@Nested` classes by that time. A class let in during its early-run window therefore runs to its end, `@AfterAll` included, and a class held back before its deadline stays held back even if the deadline passes while it runs. A class that mixes public and hidden tests therefore runs its shared setup and teardown before the deadline too, for its public tests, so keep what only the hidden tests need out of them. Ares holds back only these methods: the class's static initialiser and the callbacks of an instructor's own JUnit extension still run. A failed hidden test then shows only `Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.`, with no cause, stack or console output, at any feedback level and whatever the output settings say. Ares withholds the console output by replacing `System.out` and `System.err` with a stream that discards everything while each hidden phase runs. Code can keep a stream from earlier, such as in a `static PrintStream` field set during a public test or a static initialiser. Output through such a stream, or from a thread that outlives the phase, bypasses that replacement and still reaches the build log. This holds for every failure that reaches Ares: a failure in a callback of an instructor's own JUnit extension goes to JUnit directly and keeps its text, in the console and in the reports. An aborted hidden test, such as one whose assumption fails, shows the same fixed failure, because student code could otherwise abort a failing hidden test to have it skipped. A shared `@BeforeAll`, `@AfterAll` or constructor counts as hidden when any test below it, `@Nested` classes included, is hidden. Ares sees these class-level phases only when the class itself carries `@Public` or `@Hidden`. JUnit applies an extension declared on a method to that method alone. Ares refuses to run while JUnit's parallel execution is on, because two hidden classes running at once could restore each other's console.

**Precompile:** a precompile exercise has no `@HiddenTest` or `@PublicTest`, so the policy is the only way to mark a test hidden or public. The generator writes the values as constants and a JUnit extension. Until the deadline, that extension holds back each hidden test method and a test factory and its dynamic tests. Each fails with the scheduling message `Ares Security Error (Reason: Ares-Code; Stage: Execution): Hidden tests will be executed after`, followed by the deadline with its extension, such as `2026-12-25 23:59:00 Europe/Berlin (UTC+01:00).`, as in postcompile. It skips a hidden parameterised or repeated test as a whole, with the scheduling message, so the methods that supply its arguments do not run either. It does the same with a parameterised class whose tests are all hidden. A parameterised class that mixes hidden and public tests reads its arguments before the deadline, and what they print stays visible. A hidden test runs after the deadline, and before the date in `theHiddenTestsAreRunBefore`. Then the extension hides what those methods print, but not the text of their failure, and the generated timeout does not cover them. Before the deadline it builds no instance for a hidden test and runs none of its `@BeforeEach` or `@AfterEach` methods. When every test of a class is hidden, it builds no shared instance and skips the class's `@BeforeAll` and `@AfterAll` methods as well. That count includes the nested classes JUnit runs for the class, inherited ones too, and leaves out a test or nested class marked `@Disabled`; other conditions JUnit checks while running still count as running. A method marked only `@Testable` does not count either, since JUnit Jupiter never runs it. A hidden class without such a test is held back too. JUnit builds a test's instance before it reads `@Disabled`, so the extension builds none for a disabled test that is held back, or whose class or enclosing class had its setup held back. That test reports as aborted with its `@Disabled` reason. Output of a constructor stays hidden whenever the class it builds has a hidden test, even when it builds the outer instance of a public nested test. Each test then reports the scheduling message, or the class itself when it has one instance per class. A class with a public test still runs its shared setup, since the public test needs it. The extension decides once per test class, at the class's first step, and every later step and test of that class follows that decision. A nested class whose enclosing class holds back its hidden tests holds them back too, even when the deadline passes before its first step. Otherwise the nested class decides at its own first step. A class held back stays held back when the deadline passes meanwhile, and a class admitted runs to its end, `@AfterAll` included, when the early run ends meanwhile. After the deadline, a failed hidden test shows `Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.`, without a stack; the scheduling message is only for a test held back. A hidden test that aborts shows the same, since student code can abort a test itself to turn a failure into a skip. Some exercises declare their own annotation named `HiddenTest`, `Hidden`, `PublicTest` or `Public`. For a test carrying one, an entry on the other list fails the test before it runs, naming the entry and the annotation. A test marked `@Disabled` is not refused, since JUnit never runs it. The extension never hides the tests Ares generates beside it. The generator stops when an entry names no class in the test sources. It stops as well when an entry names a method that is not a test of that class, declared or inherited. Only a class in the test sources counts for that, so a test inherited from a dependency cannot be named. A test carries `@Test`, `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory`, `@TestTemplate`, `@PublicTest` or `@HiddenTest`, or an annotation of the test sources marked with one of them. The extension uses records and pattern matching, so the exercise must compile its tests for Java 16 or newer. The generator reads that version from the build file and stops, naming it, when it is older, before it writes anything. A build file that names no version counts as Java 25.

#### 7.7.5 Precedence

For the strict timeout, output mirroring, the output limit and the I/O manager, the nearer setting wins, whether it comes from an annotation or from the policy. A setting on the test method beats one on its class, and one on a class beats one on an enclosing class. The policy counts at the level of the `@Policy` that applies. A policy that does not write a field leaves that field to the annotation.

| Setting | Decided by |
|---|---|
| Strict timeout | The nearer of the nearest `@StrictTimeout` and the policy. At the same level, the annotation. Without either, no timeout. |
| Termination grace | The policy, then the default of 50 ms; `@StrictTimeout` has no grace setting. |
| Output mirroring | The nearer of the nearest `@MirrorOutput` and the policy. At the same level, the annotation. Without either, off. |
| Output limit | The nearer of the nearest `@MirrorOutput`'s limit and the policy's. At the same level, the lower of the two. Without either, the default. A nearer `@MirrorOutput` brings its own limit, even its default of 5000000, over a lower one in the policy. |
| I/O manager | The nearer of the nearest `@WithIOManager` and the policy. At the same level, the annotation. Without either, `IO_TESTER`. |
| Failure feedback | The policy only. |
| Deadline, extension, early run | The nearest `@Deadline` decides: the method's, else the class's, else the policy's own, its extension included. A method `@ExtendedDeadline` always adds to it; a class `@ExtendedDeadline` adds only when the method has no `@Deadline`. The early-run date follows the same order. |
| Hidden or public | `@HiddenTest`, `@Hidden`, `@PublicTest` and `@Public`, then the policy's lists, then `testsNotListedHereAreHidden`. In postcompile those same annotations put a test under Ares, so the lists do not change a supervised test's type yet; they are still checked, and Ares refuses an entry contradicting an annotation. |
| Policy deactivated, or no policy | No test behaviour from the policy; annotations still apply. |

A policy read on a method-level `@Policy` gives that method its own file's settings. An active `@Policy` that names no file brings no settings. From Ares 2.3.0, Ares refuses it when it hides a farther active `@Policy` that names a file, so it never silently drops that file's timeout, output or I/O settings. A farther `@Policy` with `activated = false` causes no refusal.

#### 7.7.6 Generated precompile output

A precompile exercise has no Ares dependency at run time. For every category the policy sets, the generator writes its own code into the exercise's test sources, in `de.tum.cit.ase.ares.generated`. It writes the settings as constants of `GeneratedTestBehaviorSettings`, one JUnit extension per category, and one sentinel test per extension that fails when its extension did not run. Three extensions use records and pattern matching: those for the strict timeout, the failure feedback and the visibility and schedule. For these categories, the exercise must compile its tests for Java 16 or newer. The generator reads that version from the build file, taking Maven's test release over its release, and stops, naming the category and the version, when it is older, before it writes anything. A build file that names no version counts as Java 25. JUnit loads all extensions through one marked block in `junit-platform.properties` and the service file, so no test needs an annotation. That block limits which extensions JUnit loads, and JUnit reads this limit from 5.12 on. The generator therefore stops when the build file names an older JUnit Jupiter or JUnit BOM version, or one that is not a number, such as `latest.release`. It stops too when a build file is there but cannot be read. It looks up and checks a version the exercise sets in its own `pom.xml` properties, Gradle variables, `gradle.properties` or `gradle/libs.versions.toml`. It accepts a version it cannot look up there, such as one from a parent. For a Maven version range it checks the lowest version the range allows, or the highest when the range has no lowest, so `[5.11.4]`, `[5.11,6)` or `(,5.11.4]` stops it too. The build file does not show every version, so each generated extension further reads the version of the JUnit engine running the tests when JUnit loads it. Below 5.12, or when the engine's JAR names no version, the whole test run fails with a message naming the version, so no test runs. A service file listed before the generated one on the class path is still loaded first; the test resources come first on Maven's and Gradle's test class path. Regenerating without a category deletes its files again. Keep generated precompile output and the Ares dependency out of the same exercise, since both handle the same test.

---

### 7.8 Presets and Parent Policy Files

A policy file can build on two kinds of layer. `basedOnTheFollowingPresets` lists presets bundled with Ares, each a constant of `SecurityPolicyPreset` with a YAML file under `policy/presets/`. `extendsThePolicyFile` names one parent policy file, relative to the folder of the file naming it. `@Policy(presets = ...)` adds presets in postcompile. Precompile and plugin runs without `@Policy` use only what the file names.

`SecurityPolicyYAMLReader` reads the file, and `SecurityPolicyComposer` follows the parent chain. A parent must resolve, links followed, to a regular file in the naming file's folder or below. It must not be a hard link. `SecurityPolicyComposer.hasSeveralNames` reads the link count from the `unix` attribute view. Windows has none, so there it reports one name. Grading runs on Linux, so Ares accepts that limit. A file reached twice is a cycle. Every failure stops the run. The composer then reads each preset through `SecurityPolicyPresetResolver`, which opens only the copy inside the Ares artefact. It rejects a preset that names the supervised code, test classes, presets or a parent, or that sets test behaviour other than the strict timeout, its grace period or the output character limit. The policy file must declare at least the highest version of any layer.

`SecurityPolicyMerger` merges the layers bottom to top: presets, parents (farthest first), the file. Lists combine without repeats. Thread entries for the same class from different layers become one entry with the largest count, since Ares uses only the first matching entry. Within one layer only the first entry for a class counts, as in a single file. A class entry or the `Lambda-Expression` entry then rises to the `*` count of each layer that does not name it. The merger refuses two layers that name different thread classes, since one could extend the other and the wrong count could then apply. `*`, `Lambda-Expression` and hidden thread starts are no classes and never clash. Hidden test entries combine. The merger refuses a public test entry of one layer when another layer hides tests, through its lists or `testsNotListedHereAreHidden`, and does not list that entry as public itself. It cannot see which classes a test inherits from, so any hidden entry could cover the test. Each layer's timeouts reduce to their smallest, then the largest layer value wins, and so do the strict timeout, grace period and output limit. Confidentiality takes the most protective value. The deadline is the latest of all layers, the extension the longest and the early-run date the earliest. If they no longer fit together, the extension shrinks to end at the latest extended deadline of any layer. A layer setting the schedule without an early-run date runs no hidden test early, so the result has none either. The most hidden feedback level wins, and a layer setting the feedback without a level counts as `HIGH`. Other single values come from the nearest layer, and the two I/O-manager fields always come from one layer together. When that layer chooses `NONE`, the merger drops the output settings of the layers below it. It refuses those of the layers above it, since they have no effect. The record fills in `Test failed.` for a missing failure message, so the merger counts that text as unset: a layer writing it does not replace a parent's message. The composer returns a file with no preset and no parent unchanged.

In postcompile the director protects every file of the chain from change, as it protects the policy file. Precompile generates its settings without that list, since it reads no policy file while the tests run. `ConfigurationUtils` caches test behaviour per policy file and annotation presets, so two test classes sharing a file but naming different presets each get their own merged policy. The instructor page is [Building on presets and a parent policy](/instructor/policy-cookbook/building-on-presets).

---

## 8. Permission Types Explained

### 8.1 File System Permissions

Controls what files student code can access.

```yaml
regardingFileSystemInteractions:
  - onThisPathAndAllPathsBelow: "data/input.txt"
    readAllFiles: true
    overwriteAllFiles: false
    createAllFiles: false
    executeAllFiles: false
    deleteAllFiles: false
```

| Property | Type | Description |
|----------|------|-------------|
| `onThisPathAndAllPathsBelow` | text | The path where permissions apply (file or folder), or `*` for every path. Must not be blank, contain a `..` segment, a `*` inside a path, a line break or other control character, or a `${...}` placeholder other than `${PROJECT_ROOT}`, `${java.home}`, `${user.home}` and `${java.io.tmpdir}`. In Precompile, a placeholder stands for its value on the machine that generated the files, so prefer a relative path there |
| `readAllFiles` | true/false | Allow reading files |
| `overwriteAllFiles` | true/false | Allow modifying existing files |
| `createAllFiles` | true/false | Allow creating new files |
| `executeAllFiles` | true/false | Allow executing files, such as loading a native library. A command needs a command entry instead. Once any path allows executing, the program of an allowed command must lie below such a path |
| `deleteAllFiles` | true/false | Allow deleting files |

A policy file of the test run is any file a `@Policy` annotation of the run names. No entry lets student code change such a file through a call Ares checks, or move or delete a folder above it or a link on the way to it. No entry lets it link to such a file or folder either. Ares reads each policy file before every test that uses it. Ares refuses a secure directory stream that names a file relative to the folder it opened. The instructor reference on [file system access](/instructor/policy-reference/file-system-access#what-no-entry-permits) explains the protection and its limits.

**Links.** A path means the real place it named when Ares first switched the policy on in this test run. A symbolic link made there later does not move the permission, so Ares refuses a write through that link unless another permission covers the place the link points to. A real folder made there later keeps the permission. A path whose real place Ares cannot find, such as a symbolic link whose target is missing, gets no permission. Ares checks a write or a read through a symbolic link whose target is missing at the place where the operating system makes that target. Ares refuses such a write or read when a `..` comes on the way, because Windows applies `..` before the links in front of it and other systems apply it after them. Ares refuses an action on a place it cannot find, such as a name below such a link, unless the policy allows that action on every path. Deleting, moving or renaming a symbolic link acts on the link itself, so Ares checks the link's own place, even when its target is missing. A permission to overwrite, create or delete that names a symbolic link itself allows that action on the link while a symbolic link stands there, and on nothing below it. Like the operating system, Ares follows the links in a path, and in a link's target, before it applies `..`, and reads a relative target from the link's folder. Ares refuses a path or a target it cannot follow. Examples are a loop of links, a name inside a folder without search permission, and a `..` after a name that does not exist yet. Making a symbolic link with `Files.createSymbolicLink` needs `createAllFiles` on the link and on the place it points to, which cannot be a policy file or a folder above one. Making a hard link with `Files.createLink` needs `createAllFiles` on the new name and `overwriteAllFiles` on the original, because a write through the new name changes the original. When the policy lets the new name be read or run, it has to let the original be read or run too, so these two permissions alone can still be refused. Moving or renaming a file follows the same rule for the destination name itself, not for where a link there points. For a moved symbolic link, that original is the place it points to, and for one whose target is missing, the link's own old place. Moving a folder needs each file inside it to be readable or runnable already wherever the policy lets its new place be read or run.

**Example: Allow reading from a data folder**

```yaml
regardingFileSystemInteractions:
  - onThisPathAndAllPathsBelow: "src/main/resources/data"
    readAllFiles: true
    overwriteAllFiles: false
    createAllFiles: false
    executeAllFiles: false
    deleteAllFiles: false
```

**Example: Allow reading and writing to a temp folder**

```yaml
regardingFileSystemInteractions:
  - onThisPathAndAllPathsBelow: "temp"
    readAllFiles: true
    overwriteAllFiles: true
    createAllFiles: true
    executeAllFiles: false
    deleteAllFiles: true
```

### 8.2 Network Permissions

Controls network connections. This section shows version 1, whose entries have three flags. In a
version 2 file an entry has only `onTheHost` and `onThePort` and allows all three actions, and waiting
for connections has a list of its own, `regardingNetworkListeners`. The
[network reference](/instructor/policy-reference/network-system-access) describes both.

```yaml
regardingNetworkConnections:
  - onTheHost: "api.example.com"
    onThePort: 443
    openConnections: true
    sendData: true
    receiveData: true
```

| Property | Type | Description |
|----------|------|-------------|
| `onTheHost` | text | A DNS name, an IPv4 or IPv6 address, `localhost`, or `*` for every host. A DNS name permits its subdomains as well: `example.com` covers `api.example.com` |
| `onThePort` | number (0–65535) | Port number between 0 and 65535; `0` permits every port |
| `openConnections` | true/false | Allow opening connections |
| `sendData` | true/false | Allow sending data |
| `receiveData` | true/false | Allow receiving data |

**Example 1: Allow HTTP requests to a specific API**

```yaml
regardingNetworkConnections:
  - onTheHost: "api.openweathermap.org"
    onThePort: 443
    openConnections: true
    sendData: true
    receiveData: true
```

**Example 2: Allow localhost connections for testing**

```yaml
regardingNetworkConnections:
  - onTheHost: "localhost"
    onThePort: 8080
    openConnections: true
    sendData: true
    receiveData: true
```

### 8.3 Command Permissions

Controls execution of system commands.

```yaml
regardingCommandExecutions:
  - executeTheCommand: "echo"
    withTheseArguments:
      - "hello"
```

| Property | Type | Description |
|----------|------|-------------|
| `executeTheCommand` | text | The command name (must not be blank) |
| `withTheseArguments` | list | Allowed arguments (must match exactly, where a path relative to the start folder and its absolute form count as the same; can be empty list) |

> **Note:** Ares accepts a single-string command instead of the structured mapping. The whole string then becomes the command name and permits no arguments. `"echo"` permits `echo` on its own. `"echo hello"` permits a program whose name is literally `echo hello`. That is one name containing a space, never `echo` with the argument `hello`. Use the structured `executeTheCommand` and `withTheseArguments` form above whenever a command needs arguments.

**Example 1: Allow running a specific Python script**

```yaml
regardingCommandExecutions:
  - executeTheCommand: "python"
    withTheseArguments:
      - "helper.py"
      - "--safe-mode"
```

**Example 2: Allow running a Maven build**

```yaml
regardingCommandExecutions:
  - executeTheCommand: "mvn"
    withTheseArguments:
      - "compile"
      - "-f"
      - "student-project/pom.xml"
```

**Example 3: Allow running a shell script without arguments**

```yaml
regardingCommandExecutions:
  - executeTheCommand: "./run_tests.sh"
    withTheseArguments: []
```

### 8.4 Thread Permissions

Controls thread creation to prevent denial-of-service attacks.

```yaml
regardingThreadCreations:
  - createTheFollowingNumberOfThreads: 5
    ofThisClass: "java.lang.Thread"
```

| Property | Type | Description |
|----------|------|-------------|
| `createTheFollowingNumberOfThreads` | number | Maximum number of threads (validated: must be ≥ 0) |
| `ofThisClass` | text | Fully qualified class name (must not be blank) |

> **Note:** `ofThisClass` must name the class that Ares records for the thread. That class is not always `java.lang.Thread`. Ares records a lambda handed to a thread or an executor as `Lambda-Expression`, and a thread drawn from a pool under its worker class, for example `java.util.concurrent.ThreadPoolExecutor$Worker`. Allowing only `java.lang.Thread` therefore misses those cases. See [Block thread system access](../aop/block-thread-system-access.md) for the recognised class names and the `*` wildcard.

**Example 1: Allow basic threads**

```yaml
regardingThreadCreations:
  - createTheFollowingNumberOfThreads: 10
    ofThisClass: "java.lang.Thread"
```

**Example 2: Allow multiple thread types**

```yaml
regardingThreadCreations:
  - createTheFollowingNumberOfThreads: 10
    ofThisClass: "java.lang.Thread"
  - createTheFollowingNumberOfThreads: 10
    ofThisClass: "java.util.concurrent.ThreadPoolExecutor$Worker"
  - createTheFollowingNumberOfThreads: 10
    ofThisClass: "java.util.concurrent.CompletableFuture$AsyncRun"
```

### 8.5 Package Permissions

Controls which Java packages can be imported.

```yaml
regardingPackageImports:
  - importTheFollowingPackage: "java.util"
  - importTheFollowingPackage: "java.io"
```

| Property | Type | Description |
|----------|------|-------------|
| `importTheFollowingPackage` | text | Full name of a package, or of a single class such as `java.util.List`, to allow importing |

> **Matching semantics:** An entry covers its package and the packages beneath it, compared at package boundaries, but never a reserved namespace beneath it that the entry does not name. Listing `"java.util"` thus permits all subpackages such as `java.util.concurrent`, `java.util.stream`, `java.util.function`, etc. You do **not** need to list subpackages separately. Be careful with short prefixes, e.g., `"java"` would permit all standard library packages.

**Example 1: Allow common standard library packages**

```yaml
regardingPackageImports:
  - importTheFollowingPackage: "java.util"
  - importTheFollowingPackage: "java.io"
  - importTheFollowingPackage: "java.nio"
```

**Example 2: Allow collections and concurrency packages**

```yaml
regardingPackageImports:
  - importTheFollowingPackage: "java.util"
  - importTheFollowingPackage: "java.util.concurrent"
  - importTheFollowingPackage: "java.util.stream"
```

### 8.6 Timeout Permissions

Declares an intended maximum execution time in milliseconds. **In Ares 2.2.2 this declaration does not yet take effect**; see the note below.

```yaml
regardingTimeouts:
  - timeout: 10000
```

| Property | Type | Description |
|----------|------|-------------|
| `timeout` | number | Intended maximum execution time in milliseconds. Must be **strictly positive**; `0` is rejected. Does not yet take effect at run time, see the note below |

**Example 1: Short timeout for simple computations**

```yaml
regardingTimeouts:
  - timeout: 5000
```

**Example 2: Extended timeout for file processing**

```yaml
regardingTimeouts:
  - timeout: 60000
```

> **Not in effect yet.** `regardingTimeouts` is parsed and validated into the policy model, but the resulting limit becomes a **Phobos** test case. Phobos is the test-case family covering the file-system, network and timeout domains, and in Ares 2.2.2 it is a generation-only stage: Ares writes those cases out, but the in-process execution path used by the JUnit extension does not dispatch them yet. That migration is still in progress. A timeout expressed here therefore does not bound test execution today, whether the list is populated or empty. Use [`regardingTheStrictTimeoutForTheTestCases`](#77-test-behaviour-configuration) in the policy, or `@StrictTimeout` on the test class or method, wherever a deadline is required. The policy setting needs Ares 2.3.0; on Ares 2.2.2, use `@StrictTimeout`. The list must still be present in the file, because all six resource-access lists are structurally required; `regardingTimeouts: []` is the clearest form unless you want to record an intended value for a later release.

### 8.7 Internal Record: `ClassPermission`

The `ClassPermission` record specifies a class that receives **elevated privileges**, i.e., a class that is exempt from Ares security restrictions. This is used internally by Ares to whitelist framework classes and is not typically written in YAML policy files by instructors.

| Property | Type | Description |
|----------|------|-------------|
| `className` | text | Fully qualified class name (must not be blank) |

This record exists in the `policySubComponents` package alongside the other permission types but is not exposed through the YAML configuration surface.

---

## 9. Best Practices

### 9.1 Security Guidelines

When designing security policies, consider these security design principles that depend on your decisions:

1. **Least Privilege:** Grant only the minimum permissions required for the exercise to function. Do not add permissions "just in case", each permission expands the attack surface.

2. **Defence in Depth:** Use multiple layers of restriction by limiting file paths, network hosts, command arguments, thread counts, and execution time simultaneously. No single control should be your only defence.

3. **Least Common Mechanism:** Isolate each exercise's policy configuration. Do not reuse overly permissive policies across multiple exercises, each exercise should have its own tailored policy.

4. **Psychological Acceptability:** Policies should align with how students naturally write code. If permissions are too restrictive, students struggle with legitimate operations; too permissive, security is ineffective. Balance is key.

5. **Weakest Link:** Security is only as strong as the weakest policy entry. Review all permissions critically, one overly broad network host or file path can undermine the entire policy's intent.

### 9.2 Documentation Guidelines

1. **Comment your policies:** Add comments to explain why each permission is needed.

```yaml
regardingFileSystemInteractions:
  # Students need to read the CSV data file for the exercise
  - onThisPathAndAllPathsBelow: "data/students.csv"
    readAllFiles: true
    overwriteAllFiles: false
    createAllFiles: false
    executeAllFiles: false
    deleteAllFiles: false
```

2. **Use meaningful file names:** Name your policy files descriptively.
   - `SecurityPolicy-FileIOExercise.yaml`
   - `SecurityPolicy-NetworkExercise.yaml`
   - `SecurityPolicy-RestrictiveDefault.yaml`

3. **Version control:** Keep policies in version control alongside your exercises.

### 9.3 Testing Your Policies

Before releasing an exercise:

1. **Test with a correct solution:** Ensure your reference solution works with the policy.

2. **Test common mistakes:** Try variations of incorrect solutions to ensure they are properly restricted.

3. **Test malicious scenarios:** Attempt to read unauthorised files, make network connections, etc. to verify the policy blocks them.

---

## 10. Programmatic API (Java Builder)

Besides YAML, policies can be constructed programmatically in Java using the Builder pattern. This is useful for dynamic test generation or when policies need to be computed at runtime.

```java
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.*;

SecurityPolicy policy = SecurityPolicy.builder()
    .regardingTheSupervisedCode(
        SupervisedCode.builder()
            .theFollowingProgrammingLanguageConfigurationIsUsed(
                ProgrammingLanguageConfiguration.JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION)
            .theSupervisedCodeUsesTheFollowingPackage("de.tum.cit.aet")
            .theMainClassInsideThisPackageIs("Main")
            .theFollowingClassesAreTestClasses(List.of())
            .theFollowingResourceAccessesArePermitted(
                ResourceAccesses.builder()
                    .regardingFileSystemInteractions(List.of(
                        FilePermission.builder()
                            .onThisPathAndAllPathsBelow("src/main/resources/data")
                            .readAllFiles(true)
                            .overwriteAllFiles(false)
                            .createAllFiles(false)
                            .executeAllFiles(false)
                            .deleteAllFiles(false)
                            .build()
                    ))
                    .regardingNetworkConnections(List.of())
                    .regardingCommandExecutions(List.of())
                    .regardingThreadCreations(List.of())
                    .regardingPackageImports(List.of())
                    .regardingTimeouts(List.of(
                        ResourceLimitsPermission.builder()
                            .withTimeout(5000)
                            .build()
                    ))
                    .build()
            )
            .build()
    )
    .build();
```

Every record in the `policySubComponents` package provides a `builder()` method and (where applicable) a `createRestrictive()` factory method that returns a maximally restrictive default instance.

---

## 11. Troubleshooting

### Validation Rules and Error Messages

Ares 2 validates all policy fields when the YAML file is parsed. If validation fails, the test will not run and an error message is displayed.

| Field | Validation Rule | Error on Violation |
|-------|----------------|--------------------|
| `onThisPathAndAllPathsBelow` | `*`, or a path without a `..` segment, an embedded `*`, control characters or unknown `${...}` placeholders | See below |
| `onTheHost` | A DNS name, an IPv4 or IPv6 address, `localhost` or `*` | See below |
| `onThePort` | Must be between 0 and 65535 | See below |
| `executeTheCommand` | `*`, or a command without control characters and without leading or trailing whitespace | See below |
| `createTheFollowingNumberOfThreads` | Must be ≥ 0 | See below |
| `ofThisClass` | A Java class name, optionally preceded by its package, `*`, `Lambda-Expression`, or an `<implicit-thread-op:...>` token | See below |
| `importTheFollowingPackage` | A Java package name, a full Java class name or `*` | See below |
| `timeout` | Must be **> 0** (the restrictive default is 3000 ms). Validated on load; does not yet take effect at run time, see [Section 8.6](#86-timeout-permissions) | See below |

The reader refuses a policy file that breaks one of these rules with a `SecurityException` naming the file. A file, network or command permission built directly in Java, without a policy file, refuses the value with an `IllegalArgumentException` carrying a localised message, as does a negative thread count. For a thread class or package name built that way, the record checks only for `null`, because it does not know the language. A `SupervisedCode` that holds package permissions checks their names against the rules above; Ares checks a thread class name only on the policy-file path.

When a student's code violates a policy at runtime, Ares throws a `SecurityException` with a descriptive single-line message such as:

```text
Ares Security Error (Reason: Student-Code; Stage: Execution): com.student.Main.readSecrets tried to illegally read the file /etc/passwd via java.nio.file.Files.readString(java.nio.file.Path) (called by com.student.MainTest.testMain), but was blocked by Ares, because the policy has no rule for files.
```

### Common Mistakes

| Mistake | Symptom | Fix |
|---------|---------|-----|
| Using **tabs** instead of spaces in YAML | YAML parse error | Use spaces only (2-space indentation recommended) |
| Wrong `withinPath` for Gradle vs. Maven | Ares analyses or instruments the wrong bytecode path, which can produce missing-class/import errors, fail-closed WALA entry-point errors, or missing runtime coverage for the intended classes | Gradle: `classes/java/main/...`, Maven: `classes/...` |
| Empty lists `[]` vs. missing field | Varying behaviour | Always include all six `regarding*` lists explicitly, even if empty |
| Agent not loaded (`-javaagent` missing) | Static analysis works but runtime enforcement does not | See the [Maven](/instructor/protect-a-java-project/postcompile/maven) or [Gradle](/instructor/protect-a-java-project/postcompile/gradle) walkthrough |
| Expecting method-level and class-level `@Policy` to combine | Only the method-level policy applies | A class-level `@Policy` applies to all test methods in the class; a method-level `@Policy` takes precedence over (does not merge with) the class-level one |

### Runtime Violations

**Example: What a violation looks like in practice**

Given this policy:

```yaml
regardingFileSystemInteractions:
  - onThisPathAndAllPathsBelow: "data"
    readAllFiles: true
    overwriteAllFiles: false
    createAllFiles: false
    executeAllFiles: false
    deleteAllFiles: false
```

If a student's code calls `Files.writeString(Path.of("data/output.txt"), "text")`, the test fails because `overwriteAllFiles` is `false` (the message is a single line):

```text
java.lang.SecurityException: Ares Security Error (Reason: Student-Code; Stage: Execution): com.student.Main.writeOutput tried to illegally overwrite the file data/output.txt via java.nio.file.Files.writeString(java.nio.file.Path, java.lang.CharSequence, java.nio.file.OpenOption[]) (called by com.student.MainTest.testMain), but was blocked by Ares, because the policy has no rule that allows the code to overwrite any file.
```

If the student's code calls `Files.readString(Path.of("/etc/shadow"))`, the test fails because `/etc/shadow` is not under the allowed path `data` (the message is a single line):

```text
java.lang.SecurityException: Ares Security Error (Reason: Student-Code; Stage: Execution): com.student.Main.readSecrets tried to illegally read the file /etc/shadow via java.nio.file.Files.readString(java.nio.file.Path) (called by com.student.MainTest.testMain), but was blocked by Ares, because no rule in the policy allows this file.
```

### Diagnosis Guide

| Problem | Possible Cause | Solution |
|---------|---------------|----------|
| YAML parse error on startup | Using **tabs** instead of spaces | Use spaces only (2-space indentation recommended) |
| Ares analyses or instruments the wrong bytecode path | Wrong `withinPath` for Gradle vs. Maven | Gradle: `classes/java/main/...`, Maven: `classes/...` |
| Varying behaviour with empty vs. missing fields | Some `regarding*` lists omitted instead of set to `[]` | Always include all six `regarding*` lists explicitly, even if empty |
| Static analysis works but runtime enforcement does not | Agent not loaded (`-javaagent` missing) | See the [Maven](/instructor/protect-a-java-project/postcompile/maven) or [Gradle](/instructor/protect-a-java-project/postcompile/gradle) walkthrough |
| A different policy applies than expected | Both a method-level and a class-level `@Policy` are present; the method-level one takes precedence (no merging) | Check both annotation levels; class-level `@Policy` applies to all test methods unless a method-level `@Policy` overrides it |
| `IllegalArgumentException` when loading the policy | A required field is `null`, blank, or out of range | Check validation rules above |
| `SecurityException` at runtime in student code | Student code accesses a resource not listed in the policy | Either the policy is working as intended, or add the missing permission |

---

## 12. Glossary

| Term | Meaning |
|------|----------|
| **Security Policy** | A YAML configuration file that declares which operations student code is allowed to perform. Everything not explicitly listed is forbidden (default-deny). |
| **`@Policy` Annotation** | A JUnit annotation (`@Target({TYPE, METHOD, ANNOTATION_TYPE})`) that links a test method to a security policy YAML file and bytecode scope. Has three parameters: `value` (policy file path), `withinPath` (bytecode path), and `activated` (enable/disable; default `true`). |
| **Default-Deny** | The security model where all operations are forbidden unless explicitly permitted by the policy. |
| **`withinPath`** | The path to the compiled student bytecode, relative to the build output directory. Tells Ares which `.class` files to monitor. |
| **`ProgrammingLanguageConfiguration`** | An enum encoding the combination of build tool (Maven/Gradle), static analysis framework (ArchUnit/WALA), and runtime enforcement mechanism (AspectJ/Instrumentation). |
| **`SupervisedCode`** | The top-level record in the policy YAML that groups the language configuration, package name, main class, test classes, and permitted resource accesses. |
| **`ResourceAccesses`** | The record listing all six permission categories: file system, network, commands, threads, package imports, and timeouts. |
| **`createRestrictive()`** | A factory method available on most permission records that returns a maximally restrictive (all-denied) default instance. |
| **Java Agent** | A JVM mechanism (`-javaagent`) that allows Ares to modify class bytecode at load time for runtime enforcement. |
| **ArchUnit** | A Java library for checking architecture rules on compiled bytecode (e.g., "no class in package X may call class Y"). |
| **WALA** | A static analysis framework that builds inter-procedural call graphs to detect forbidden API usage through chains of method calls. |
| **AspectJ** | A compile-time AOP framework that weaves interception code directly into bytecode. |
| **Instrumentation (ByteBuddy)** | A runtime AOP approach using the `java.lang.instrument` API and ByteBuddy to modify class bytecode at load time. |
| **Prefix Match** | The matching strategy used by `PackagePermission`. A permitted package `"java.util"` matches itself and the packages beneath it (e.g., `java.util.concurrent`, `java.util.stream`), and never an unnamed reserved namespace. |

## Further reading

This page describes the policy file as an instructor writes it. For how Ares 2 reads that
file and turns it into the tests that enforce it, see the developer guide:

- [Policy Reader and Director](reader-and-director.md) — parsing the policy
  and directing test-case creation
- [Enforcement Model](enforcement-model.md) — the split between static and
  runtime responsibility, and what the boundary does not defend against
- [Test Case Factory and Builder](../securitytest/test-case-factory-and-builder.md) —
  how a policy becomes generated security tests

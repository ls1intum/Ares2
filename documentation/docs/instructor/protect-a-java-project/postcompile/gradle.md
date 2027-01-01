---
title: "Gradle"
sidebar_position: 2
description: "Protecting a Gradle project with Ares 2 in Postcompile mode, from dependency to enforced policy."
---

:::tip[Simple Story]
This page sets up, step by step, an examination in which the teacher picks up the rule sheet for
each question and puts it away afterwards. One step is not optional: the school's office has to
make sure that the rule sheet on the desk is the head teacher's.

[Who is who](/instructor/who-is-who)
:::

## The path, in order

1. **Apply the Ares Gradle plugin** and set its four settings, below.
2. **[Set up the public and hidden test model](../setup.md)**.
3. **[Write the policy](../policy-configuration.md)**, choosing one of the four `JAVA_USING_GRADLE_*` configurations, and name it as the exercise's standard policy, below.
4. **[Mark your hidden tests](../test-annotations.md)** with `@HiddenTest` and give them a `@Deadline`. A test without an Ares annotation counts as public ([Auto-Injection](../auto-injection.md)).
5. **Verify with both controls**, below.

The plugin does every step that earlier versions of this page described by hand: the dependencies, the weaving, the agent, the reserved-package boundary and the source-folder report. An exercise that cannot use the plugin follows the [manual setup](#manual-setup-without-the-plugin) at the end of this page.

## Apply the Ares Gradle plugin

The plugin needs Java Development Kit (JDK) 25 and Gradle 9.1 or newer, the first Gradle that runs on JDK 25. It runs on JDK 17 as well, with Gradle 8.14 or newer.

```gradle
plugins {
    id 'java'
    id 'de.tum.cit.ase.ares' version '2.3.0'
}

repositories {
    mavenCentral()
}

test {
    useJUnitPlatform()
}

ext['ares.is-enabled-for-this-exercise'] = 'true'
ext['ares.the-standard-policy-for-this-exercise-is'] = 'SecurityConfiguration.yaml'
ext['ares.instrumentation.agent-is-enabled-in-this-exercise'] = 'true'
ext['ares.aspectj.weaver-is-enabled-in-this-exercise'] = 'true'
```

The plugin's version is the Ares version it sets up. Keep `useJUnitPlatform()` in the build, as in every JUnit 5 project: switched off, the plugin leaves the `test` task as the build sets it. In a `build.gradle.kts`, write each setting as `extra["ares.is-enabled-for-this-exercise"] = "true"`.

### What the plugin sets up

- **Ares on the test class path.** The build declares no Ares dependency of its own.
- **Weaving**, while the weaver is on. The plugin applies `io.freefair.aspectj.post-compile-weaving` itself and weaves the Ares aspects into the main classes only, the code students write.
- **The mark on every test class**, even while the weaver is off. The same weaving plugin adds it to every source set except the main one. It tells JUnit to start Ares, and it is not enforcement ([Auto-Injection](../auto-injection.md#how-ares-joins-a-test)). The plugin marks Groovy and Kotlin tests too, but Ares looks for compiled test classes only in the folder for Java. It therefore refuses such a test instead of running it unwatched, so write the tests in Java.
- **The agent and the Java Virtual Machine (JVM) arguments** Ares needs, on every `Test` task. While the agent is off, the plugin leaves out `-javaagent`.
- **Supervision of every test.** Every `Test` task runs on the JUnit Platform with the settings as system properties, and every marked JUnit Jupiter test runs under Ares ([Auto-Injection](../auto-injection.md)). A `Test` task whose class path holds no Ares, such as one assembled by hand without the test source set's runtime class path, fails before its tests start.
- **The reserved-package boundary**, as the task `verifyAresReservedPackages`, before every `Test` task and before `check`. See [below](#reject-student-classes-in-reserved-packages).
- **The policy check**, as the task `checkAresPolicy`, before every `Test` task. It fails the build when the policy names a Maven configuration, or a backend that the settings switch off.
- **The source-folder report** of every `Test` task. See [below](#report-the-source-folders-for-tests-without-a-policy).
- **The readiness lines** in the build log ([Auto-Injection](../auto-injection.md#the-readiness-line)), with `buildTool=GRADLE` and a `JAVA_USING_GRADLE_*` configuration. Gradle shows what tests print only when `testLogging.showStandardStreams` is on. When it is off, the plugin passes the Ares lines on to the build log itself, so they appear exactly once either way.
- **Your test classes**, as every class in the output folders of the `Test` task that runs, its `testClassesDirs`, even one the policy does not list ([Auto-Injection](../auto-injection.md#test-classes-the-policy-does-not-list)). For the standard `test` task that is `build/classes/java/test`. A custom task trusts only its own folders, so list a helper it loads from another folder in the policy.

### The settings

| Setting | Default | Meaning |
|---|---|---|
| `ares.is-enabled-for-this-exercise` | `true` | `false` switches every part of Ares off |
| `ares.the-standard-policy-for-this-exercise-is` | not set | Path of the policy, relative to the project folder. Not set means Ares's built-in, most restrictive policy |
| `ares.instrumentation.agent-is-enabled-in-this-exercise` | `true` | `false` attaches no instrumentation agent |
| `ares.aspectj.weaver-is-enabled-in-this-exercise` | `true` | `false` weaves no AspectJ aspects into the student's code. The plugin still marks the test classes |

Write the settings in `build.gradle`. The plugin reads them from `gradle.properties` as well, and a line in `build.gradle` wins over the same key there.

These four are all there is. The rest is not a setting, for these reasons:

- **Which `Test` tasks Ares watches:** all of them, since a task Ares does not watch runs the student's code unsupervised.
- **Switching off one build check:** the checks are what stop a student from taking Ares over.
- **Hiding the readiness lines:** Artemis reads them.
- **Another Ares or AspectJ version:** the plugin's version is the Ares version.
- **Extra JVM arguments:** add them in `test { }` as for any Gradle project; the plugin adds its own to them.
- **Several standard policies:** put `@Policy` on a test class or a test method instead.

### What the plugin refuses

The plugin fails the build, with a message saying what to change, when:

- a setting starts with `ares.` but is none of the four, for example a misspelt one;
- a switch is neither `true` nor `false`;
- Ares is on while the agent and the weaver are both off, so nothing could watch the student's code;
- the policy path is absolute or leaves the project folder;
- the policy lies in the main source set, where the student can change it, or anywhere but directly in the project folder or in the folders of a test source set;
- the policy names a Maven configuration, or a backend that the settings switch off (`checkAresPolicy`);
- the build still carries a manual Ares setup: an `de.tum.cit.ase:ares` dependency it declares itself, or an Ares agent attached with `-javaagent`;
- Gradle is older than 8.14.

### Switching Ares off

With `ares.is-enabled-for-this-exercise` set to `false`, the plugin adds only the Ares dependency, so tests that still use Ares annotations compile. It weaves nothing, attaches no agent, supervises no test and prints a `DISABLED` readiness line. Without the plugin line and the four settings, the exercise is a plain Gradle project.

### Postcompile only

The plugin sets up Postcompile and nothing else. Do not apply it to a [Precompile](../precompile/gradle.md) exercise: it cannot tell the two apart, and the Precompile setup stays manual.

## Provide the policy file

Include a security configuration file in your project. A common choice is the project's main
directory:

```text
project/
├── src/
├── build.gradle
├── pom.xml
├── secret.txt
├── something.txt
└── SecurityConfiguration.yaml   ← placed here
```

With the following minimal configuration, virtually all actions are denied by default,
providing a strict postcompile sandbox for the sample test:

```yaml
thisPolicyFileCompliesToThePolicyVersion: 2
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION
  theSupervisedCodeUsesTheFollowingPackage: "org.example"
  theMainClassInsideThisPackageIs: "Main"
  theFollowingClassesAreTestClasses:
    - "org.example.PenguinTest"
  theFollowingResourceAccessesArePermitted:
    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "something.txt"
        readAllFiles: true
        overwriteAllFiles: true
        createAllFiles: true
        executeAllFiles: false
        deleteAllFiles: true
    regardingNetworkConnections: [ ]
    regardingCommandExecutions: [ ]
    regardingThreadCreations: [ ]
    regardingPackageImports:
      - importTheFollowingPackage: "java.util"
    regardingTimeouts: [ ]
```

This permits file system operations **only** on `something.txt`. All other paths, including
`secret.txt`, are not listed and are therefore fully denied by the sandbox. The policy permits imports
from `java.util`, because `Penguin` from [Setup](../setup.md) uses `java.util.Objects`.

Name the file in `ares.the-standard-policy-for-this-exercise-is`. Keep it directly in the project folder or in a test folder such as `src/test/resources`, never in `src/main`, which holds the student's code. The plugin refuses any other place.

## Override the policy with `@Policy`

With the plugin, the standard policy applies to every test. `@Policy` on a test class or a test method replaces it for that class or method, and `@Policy(activated = false)` switches Ares off for it ([Auto-Injection](../auto-injection.md#which-policy-a-test-runs-under)).

```java
@Policy(
    value = "SecurityConfiguration.yaml",       // path to the configuration file
    withinPath = ""
)
@Test
void testPenguinPublic() {
    Penguin pingu = new Penguin("Julian");
    assertEquals("Julian", pingu.getName(),
        "getName() does not return the name supplied to the constructor");
}
```

With Ares 2 active, a submission whose `getName()` opens `new FileOutputStream("secret.txt")`
now produces:

```text
Ares Security Error (Reason: Student-Code; Stage: Execution): org.example.Penguin.getName tried to illegally overwrite the file secret.txt via java.io.FileOutputStream.<init> (called by org.example.PenguinTest.testPenguinPublic), but was blocked by Ares, because no rule in the policy allows this file.
```

This is what the default feedback level `HIGH` shows. It names a file inside the project relative to
the project folder, and any other file by its full path. If you do not want students to see which file it was, set
`theSecurityViolationFeedbackLevelIs` to `MEDIUM`, as
[Failure feedback](/contributor/subsystems/policy/security-policy-manual#773-failure-feedback)
describes. This setting needs policy version 2.

## Reject student classes in reserved packages

Ares trusts a number of runtime identities **by name**, including its own `de.tum.cit.ase.ares.api` package and the platform namespaces. If a student can put a class into one of those packages, that class inherits the trust and every other check can be walked around. The build must therefore refuse to compile student output into a reserved package. The plugin does this with the task `verifyAresReservedPackages`. No setting switches it off on its own: it is left out only while `ares.is-enabled-for-this-exercise` is `false`, when Ares supervises nothing at all.

The [Enforcement Model](/contributor/subsystems/policy/enforcement-model) specifies this boundary and calls it a deployment prerequisite, not an optional Ares runtime feature. The plugin reads the shipped prefix and resource lists, so it rejects exactly what the shipped snippets reject. A manual setup copies the shipped snippets rather than writing its own.

Copy them from the repository, not from the Ares JAR. The JAR of Ares 2.2.2 holds an older Maven
snippet and no Gradle snippet. They live at
[`src/main/resources/de/tum/cit/ase/ares/api/configuration/reservedPackages/`](https://github.com/ls1intum/Ares2/tree/main/src/main/resources/de/tum/cit/ase/ares/api/configuration/reservedPackages):

- `GradleReservedPackages.gradle`
- `MavenReservedPackages.xml`
- `ReservedPackagePrefixes.txt` (the machine-readable prefix list)
- `ReservedResourcePatterns.txt` (the machine-readable list of reserved files)

Two versions are pinned. `RESERVED_PACKAGE_PREFIX_VERSION = 4` is the prefix data. `RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION = 3` is the build-side contract that enforces it. The plugin carries both. A manual setup and its continuous integration (CI) must pin both.

### With the plugin

`verifyAresReservedPackages` checks the whole `sourceSets.main.output`, classes and resources alike, and runs before every `Test` task and before `check`. Both are needed: Gradle's Java plugin defines `check.dependsOn test` and not the reverse, so a check hung off `check` alone never runs for `gradlew test`, the command a grading run invokes. That was the defect in boundary version 1.

In a multi-project build, apply the plugin to **every** project that compiles student code: the plugin covers only the project it is applied to.

### About the forbidden package list

The shipped snippets are the versioned reserved-package boundary. They reject exactly the
package prefixes listed in `ReservedPackagePrefixes.txt`, which student code must not declare.
Boundary version 3 further rejects every file under `META-INF/services/` and
`mockito-extensions/`, and the JUnit, ArchUnit, Logback and JaCoCo configuration files at the
root of the student's output, such as `junit-platform.properties`, `archunit.properties` and
`logback.xml`. It rejects a `module-info.class` in any folder too, because its `provides`
clauses make Java run a student class. It compares names ignoring case. Those frameworks read such a
file from the test class path before Ares is active, so it could run a student class
unsupervised or hide ArchUnit findings. Keep your own files of this kind in `src/test/resources`, which the check does not scan. It reserves `de/tum/cit/ase/ares/generated` as well, where Precompile writes its generated code. Migrate every exercise that still carries an older snippet.

Keep it aligned with `WalaPathClassification.RESERVED_PACKAGE_PREFIX_VERSION` (the prefix data)
and `RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION` (the build-side contract), and do not disable it.

:::warning[Hook the check onto every `Test` task, not onto `check`]
Gradle defines `check.dependsOn test` and not the reverse, so a `check`-only hook never runs
for `gradlew test`.
:::

The canonical Maven and Gradle contract is documented in the
[enforcement model](/contributor/subsystems/policy/enforcement-model). The executable snippets
live in the repository at
[`src/main/resources/de/tum/cit/ase/ares/api/configuration/reservedPackages/`](https://github.com/ls1intum/Ares2/tree/main/src/main/resources/de/tum/cit/ase/ares/api/configuration/reservedPackages),
and complete working exercises are in
[`examples/`](https://github.com/ls1intum/Ares2/tree/main/examples)
([Maven](https://github.com/ls1intum/Ares2/tree/main/examples/ares-exercise-maven),
[Gradle](https://github.com/ls1intum/Ares2/tree/main/examples/ares-exercise-gradle)).

### What this boundary does not defend against

The build descriptor and the command that invokes it are **trusted instructor configuration**. The failure message says "No bypass flag is supported", and that is a statement about the plugin and the shipped snippets: they offer no opt-out of their own. It is not a claim that the check survives an adversary who controls the build. Anyone who can edit `build.gradle` or `pom.xml`, or pass `-x verifyAresReservedPackages`, can remove the boundary outright.

The threat this addresses is student **code** that declares a reserved package, not student control over the build. Your exercise template and its CI must own the build files and the invocation, and must fail visibly if either is altered.

## Report the source folders for tests without a policy

A test that runs without a security policy takes no exempt test classes from a policy. Ares exempts the test classes it finds in the test source folders instead, and for Gradle it takes those folders, and the main ones, from Gradle itself. The plugin hands every `Test` task's JVM a report of the source and output folders of `main` and of the source set that task runs, as Gradle uses them after all configuration. A task such as the `structuralTests` or `behaviorTests` task of a sequential exercise therefore gets the folders of its own source set. On Gradle 8, a `Test` task you register starts with the class path of the `test` source set. Assign it, `classpath = sourceSets.structuralTest.runtimeClasspath`, rather than adding to it with `+=`. Otherwise the task runs the `test` folders too, and Ares refuses it. Gradle 9 gives such a task no class path of its own, so both forms work there. Where Gradle cannot name them exactly, the report names the problem instead, and Ares refuses the run. Three things lead there:

- The task runs anything but the Java output of one source set.
- `main` or that source set keeps classes elsewhere, or compiles other than exactly the Java files
  in its source folders, for example through `exclude` or an extra `source`.
- The test class path holds anything but their outputs and the modules that source set resolves
  from a repository, such as another project of the build or a local jar.

An exercise whose template starts without any class needs the report even with a policy, since Ares otherwise refuses the run because the output folder is missing. The plugin always sends it. A template that holds only a `package-info.java` counts as empty too. Apart from an empty submission, tests with a policy are never refused for a missing report; where a valid one for the project is there, Ares still reads the folders from it. Ares copies the values the test JVM started with when it first needs them, so setting a system property does not change them. Code that tampers with the JVM's internals before that copy is outside this protection.

The exempt test classes are the ones Ares recognises across the reported test source set, whatever `--tests`, includes or tags select for the run.

The report has two costs. Every supervised `Test` task runs every time: it is never up to date and never taken from the build cache. And the sources and outputs must not change between compilation and the test run.

The build descriptor, the settings and init scripts, the plugins, the command line and the
environment are trusted instructor configuration, as for the reserved-package boundary. A build
that applies or includes build logic from the student's submission breaks that trust, and the
report then proves nothing.

## Verify your setup

### Start from a runnable example

The fastest check is to run something that is already known to work:

```bash
cd examples/ares-exercise-gradle && ./gradlew test
```

```bash
cd examples/ares-exercise-maven && mvn test
```

Each example is a complete exercise: supervised code, a policy and a test class. The Gradle example sets Ares up through the plugin, the Maven example by hand. Each has a `README.md` stating the exact expected output. If an example passes but your project does not, the difference between the two is your defect.

### The two controls that matter

A setup check is only worth running if it can fail for the right reason. The examples are therefore built around a **pair** of controls in the same domain:

- **Positive control:** supervised code reads `allowed.txt`, which the policy permits. This must succeed. If it fails, enforcement is too strict, or the policy does not say what you think it says.
- **Negative control:** supervised code reads `secret.txt`, which the policy does not permit. The test asserts that Ares rejects it. If it succeeds, enforcement is not active at all.

Two details make this a genuine test rather than a reassuring one:

1. **The forbidden read must happen in supervised code, not in the test.** A test class named in `theFollowingClassesAreTestClasses` is exempt from enforcement, so a read performed by the test itself is *supposed* to succeed. Put the read in the student-facing class and let the test assert the exception.
2. **The policy must permit one file in the domain, not zero.** This is the part that is easy to get wrong. Ares adds a static deny-all rule only while a domain has **no** allowance ([Enforcement Model](/contributor/subsystems/policy/enforcement-model)). Under a fully restrictive file policy, ArchUnit or T. J. Watson Libraries for Analysis (WALA) rejects the operation before any runtime mechanism is consulted, so the negative control passes even when the agent or the woven aspects check nothing, and it proves nothing. Granting exactly one permitted file makes the runtime layer authoritative for that domain, and only then does the negative control exercise the agent or the woven aspects.

A correct run is therefore **green**, and contains an asserted rejection. It is not a failed build.

### What a green run does and does not prove

A minimal test with no `@Policy` annotation confirms only that the Ares classes are on the test classpath and that the JVM started with the configured arguments. It does **not** prove that the agent instrumented anything, and it is not necessarily enforcement-free either: see [Further Options](../further-options.md) for what does and does not happen without a policy.

Prove enforcement with the paired controls from the two controls above, then break the setup deliberately and confirm each break is detected:

- Set `ares.is-enabled-for-this-exercise` to `false`. The negative control must now fail to reject.
- Switch off the backend your policy needs: the agent for a configuration ending in `_INSTRUMENTATION`, the weaver for one ending in `_ASPECTJ`. The build must fail at `checkAresPolicy`, naming the setting.
- Add a class in `de.tum.cit.ase.ares.api` to the student sources. The build must fail with the reserved-package diagnostic.

In the [manual setup](#manual-setup-without-the-plugin), break it by removing a component instead:

- Remove `-javaagent` from an exercise whose configuration ends in `_INSTRUMENTATION`. The negative control must now fail to reject.
- Remove the `aspect` dependency from an exercise whose configuration ends in `_ASPECTJ`. Every test must now fail with a message naming a supervised class that lacks the Ares aspects.

Each break must be made in the mode that depends **only** on the removed component. Removing `-javaagent` from an AspectJ exercise leaves direct calls checked, because the aspects were woven at compile time. Ares then refuses student code that reaches a checked operation through a method reference, `super` or `super(...)`.

> **What happens without the agent?** Ares's **static analysis** (ArchUnit/WALA) still works, and **AspectJ enforcement** still works, because those aspects are woven at compile time. AspectJ then refuses each method reference, `super` call and `super(...)` that reaches a checked operation, because it cannot check them alone. The **ByteBuddy instrumentation** path is inactive, since it relies on the agent to transform classes at load time. If you use an `INSTRUMENTATION` configuration, students could then bypass runtime restrictions, so always ensure the agent is loaded.

## Manual setup without the plugin

Use the manual setup only for an exercise that cannot apply the plugin. It needs every step below, and the same policy file, controls and checks as above.

<details>
<summary>The manual setup, step by step</summary>

### Add the Ares dependency and the agent

:::note[Blockquoted tips are optional]
Blockquoted tips (marked `>`) in the setup steps below describe optional configuration that can be
skipped on a first setup. Everything not in a blockquote is required.
:::

**Attach the agent for every configuration.** A configuration ending in `_INSTRUMENTATION` enforces
the policy only through the agent, which rewrites Java classes as they load. A configuration ending
in `_ASPECTJ` enforces it through aspects that `ajc` weaves in at compile time. These aspects cannot
see three forms of a call: a method or constructor reference such as `Files::readString`, a call
through `super`, and `super(...)`. The agent adds the check to these forms as the student classes load.

| `_ASPECTJ` configuration | Direct calls and lambdas | References, `super` and `super(...)` to an operation Ares checks |
| --- | --- | --- |
| With the agent | Checked against the policy | Checked against the policy |
| Without the agent | Checked against the policy | Refused before the tests run, even if the policy permits the operation; the message names the agent |
| With or without the agent, on an object of the student's own subclass of `File` or `Socket` | Refused | Refused |

Two forms stay refused with the agent too:

- A call through `super` in a student's own subclass of `File` or `Socket`, for example `super.list()`.
  Ares refuses it in every configuration, even if the policy permits the target, because an object of
  such a class can give a false path or address. The student calls the method on a plain `File` or
  `Socket` instead.
- A class that lets a checked method of Java stand for a method of an interface the Java class does not have.

An override that gives `super` another task than it got, for example `super.execute(new Task(r))`,
counts as a thread of its own if Java calls the override, for example inside `submit`. Permit one
more thread for it.

Precompile does not check references, `super` calls and `super(...)`.

First, add the AspectJ compiler plugin:

```gradle
plugins {
    id 'java'
    id 'io.freefair.aspectj.post-compile-weaving' version '9.8.0'
}
```

This plugin runs the AspectJ compiler (`ajc`) during your build to weave security aspects into bytecode. It provides an `aspect` dependency configuration; the Ares JAR must be added to it (see [Add Ares dependencies](#add-ares-dependencies)) so that `ajc` treats the aspects shipped inside the Ares JAR as an aspect library and weaves them into your bytecode.

#### Configure repository lookup

```gradle
repositories {
    mavenCentral()
}
```

**Explanation:** `mavenCentral()` retrieves Ares and its dependencies from Maven Central. Gradle defines no repository by default, so this line is genuinely required. (Maven does define Central in its super-POM, which is why [the Maven page](../postcompile/maven.md) has no equivalent step.)

> **Note:** If your `build.gradle` already contains a `repositories` block, add `mavenCentral()` to that existing block instead of creating a new one.

#### Declare the versions once

```gradle
ext {
    aresVersion = '2.3.0'
    aspectjVersion = '1.9.25.1'
}
```

**Explanation:** Both versions appear in several places below. Declaring each once means an upgrade is a single edit, and it removes the most common upgrade defect, which is changing the dependency coordinate but not the agent path that repeats the same version.

> **Tip (Gradle version catalog):** If your project uses a version catalog (for example `gradle/libs.versions.toml`), declare the versions there instead:
>
> ```toml
> [versions]
> ares = "2.3.0"
> aspectjrt = "1.9.25.1"
> [libraries]
> ares = { module = "de.tum.cit.ase:ares", version.ref = "ares" }
> aspectjrt = { module = "org.aspectj:aspectjrt", version.ref = "aspectjrt" }
> ```
>
> Then reference `libs.ares` and `libs.aspectjrt`. Note that version catalogs do not natively support Maven classifiers, so the agent dependency with the `:agent` classifier must remain a direct dependency string.

#### Configure the Ares agent configurations

```gradle
configurations {
    aresAgent {
        canBeConsumed = false
        canBeResolved = true
        transitive = false
    }
    aresAspectjRuntime {
        canBeConsumed = false
        canBeResolved = true
        transitive = false
    }
}
```

**Explanation:** A Gradle configuration is a named bucket of dependencies that can be resolved independently. Two dedicated buckets let the build refer to the agent JAR and the AspectJ runtime JAR by their exact file paths in the agent step above, without those files being mixed into the compile or test classpath.

Each property matters:

- `canBeResolved = true` and `canBeConsumed = false`: these buckets are resolved by this build and are not published to other projects.
- `transitive = false`: this is what makes the file selection safe. Each bucket then contains **exactly one** JAR, the one declared for it, so the build can take that file directly. Resolving transitively would pull in the whole dependency graph, and the build would have to guess which file it meant by matching on file names.

The agent JAR contains only Ares's own classes plus the `Premain-Class` manifest entry; it does not bundle Byte Buddy or any other dependency. Byte Buddy still reaches the instrumented JVM, because `-javaagent` attaches to the *same* JVM that runs your tests, and that JVM's classpath already carries Byte Buddy transitively via the `testImplementation` dependency in [Add Ares dependencies](#add-ares-dependencies).

> **Note:** If your `build.gradle` already contains a `configurations` block, add these to that existing block instead of creating a new one.

#### Add Ares dependencies

```gradle
dependencies {
    aresAgent "de.tum.cit.ase:ares:${aresVersion}:agent"
    aresAspectjRuntime "org.aspectj:aspectjrt:${aspectjVersion}"
    testImplementation "de.tum.cit.ase:ares:${aresVersion}"
    aspect "de.tum.cit.ase:ares:${aresVersion}"
    implementation "org.aspectj:aspectjrt:${aspectjVersion}"
}
```

**Explanation:**

- `aresAgent "de.tum.cit.ase:ares:...:agent"`: the Ares **agent** JAR, selected by the `agent` classifier. This is the artefact that carries the `Premain-Class` manifest entry, so it can be attached with `-javaagent` as published, with no repackaging.
- `aresAspectjRuntime "org.aspectj:aspectjrt:..."`: the same AspectJ runtime JAR again, in its own bucket, so that the agent step above can put it on the bootstrap classpath.
- `testImplementation`: makes Ares classes available on the test classpath so your test code can use `@Policy`, `@Public` and the other Ares annotations. `testImplementation` rather than `implementation`, because Ares is needed during testing only. Using `implementation` would add Ares to the main classpath and the final artefact, where it could interfere with student code, and it violates the principle of minimal dependency scope.
- `aspect "de.tum.cit.ase:ares:..."`: registers the Ares JAR as an **aspect library** for the freefair plugin. This is what makes `ajc` weave the binary aspects shipped inside the Ares JAR; a `testImplementation` dependency alone is not enough, because `ajc` only weaves aspects that are on the aspect path (see [How compile-time weaving works](#how-compile-time-weaving-works)).
- `implementation "org.aspectj:aspectjrt:..."`: the AspectJ runtime library, providing classes (for example `org.aspectj.lang.JoinPoint`) that woven bytecode references. `implementation` rather than `testImplementation`, because `ajc` weaves main classes during `compileJava`, and only the main compile classpath is visible at that point.

> **Note:** The freefair plugin manages an `aspectjrt` version of its own. If your build fails with an AspectJ version conflict, drop the explicit `implementation "org.aspectj:aspectjrt:..."` line and let the plugin supply it, or align the plugin's version with `aspectjVersion` through its `aspectj { version = aspectjVersion }` extension.

> **Note:** If your `build.gradle` already contains a `dependencies` block, add these to that existing block instead of creating a new one.

#### Attach the agent to test execution

```gradle
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test
import org.gradle.process.CommandLineArgumentProvider

abstract class AresJvmArguments implements CommandLineArgumentProvider {
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    abstract ConfigurableFileCollection getAgentJar()

    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    abstract ConfigurableFileCollection getAspectjRuntimeJar()

    @Override
    Iterable<String> asArguments() {
        [
                "-javaagent:${agentJar.singleFile.absolutePath}".toString(),
                "-Xbootclasspath/a:${aspectjRuntimeJar.singleFile.absolutePath}".toString(),
                '--add-exports', 'java.base/java.lang=ALL-UNNAMED',
                '--add-exports', 'java.base/jdk.internal.misc=ALL-UNNAMED',
                '--add-opens', 'java.base/java.io=ALL-UNNAMED',
                '--add-opens', 'java.base/java.lang=ALL-UNNAMED',
                '--add-opens', 'java.base/java.lang.reflect=ALL-UNNAMED',
                '--add-opens', 'java.base/java.net=ALL-UNNAMED',
                '--add-opens', 'java.base/java.nio=ALL-UNNAMED',
                '--add-opens', 'java.base/java.nio.channels=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util.concurrent=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util.concurrent.atomic=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util.concurrent.locks=ALL-UNNAMED',
                '--add-opens', 'java.base/jdk.internal.misc=ALL-UNNAMED',
                '--add-opens', 'java.base/sun.net.www.protocol.http=ALL-UNNAMED',
                '--add-opens', 'java.base/sun.net.www.protocol.https=ALL-UNNAMED',
                '--add-opens', 'java.base/sun.nio.ch=ALL-UNNAMED',
                '--add-opens', 'jdk.unsupported/sun.misc=ALL-UNNAMED'
        ]
    }
}

def aresJvmArguments = objects.newInstance(AresJvmArguments)
aresJvmArguments.agentJar.from(configurations.aresAgent)
aresJvmArguments.aspectjRuntimeJar.from(configurations.aresAspectjRuntime)

tasks.withType(Test).configureEach {
    useJUnitPlatform()
    jvmArgumentProviders.add(aresJvmArguments)
}
```

**Explanation:**

- **Why an argument provider rather than `jvmArgs`.** Writing `jvmArgs += ["-javaagent:${configurations.aresAgent.singleFile}"]` looks simpler, but the string is evaluated while Gradle is *configuring* the build. That resolves the dependency even when you run an unrelated task, it fails the whole build if resolution fails, and it is incompatible with the configuration cache. A `CommandLineArgumentProvider` declares the JARs as task inputs and computes the arguments when the test task runs. The `@InputFiles` annotations are what let Gradle track them for the configuration and build caches.
- **Why `singleFile` is safe here.** Both configurations are `transitive = false` with exactly one dependency each, so each resolves to exactly one file. No file-name matching is involved, so there is no way to pick up the wrong JAR.
- `useJUnitPlatform()`: enables JUnit 5 (Jupiter) test discovery.
- `-javaagent:...`: loads the Ares agent before any user code runs, which is what the instrumentation enforcement path relies on. `_ASPECTJ` configurations need it to check method references, `super` calls and `super(...)`.
- `-Xbootclasspath/a:...`: appends the AspectJ **runtime** JAR to the bootstrap classpath, so woven bytecode can resolve AspectJ runtime types at the bootstrap class-loader level.
- `tasks.withType(Test).configureEach`: applies to every test task, including custom ones, rather than only the default `test` task.
- **JVM module access flags.** All listed packages must be opened for Ares to introspect intercepted JDK objects and instrument bytecode. The list mirrors the `jvm.module.access.args` property in the Ares `pom.xml`:
  - `--add-exports java.base/java.lang`: makes the public `java.lang` application programming interface (API) accessible to the unnamed module (test classpath)
  - `--add-exports java.base/jdk.internal.misc`: makes `jdk.internal.misc.Unsafe` accessible to the unnamed module for direct API calls
  - `--add-opens java.base/java.lang`: allows reflective access to private fields and methods in `java.lang` (for example `Class.declaredFields`)
  - `--add-opens java.base/java.lang.reflect`: allows reflective access to private members of the reflection API itself (for example `Field.setAccessible`)
  - `--add-opens java.base/jdk.internal.misc`: allows reflective access to private `Unsafe` fields (for example `theUnsafe`, read by the thread-system advice)
  - `--add-opens jdk.unsupported/sun.misc`: allows reflective access to the private `sun.misc.Unsafe` instance (legacy `Unsafe` path; `sun.misc` lives in `jdk.unsupported`, not in `java.base`)
  - `--add-opens java.base/java.io`, `java.net`, `java.nio`, `java.nio.channels`, `sun.net.www.protocol.http`, `sun.net.www.protocol.https`, `sun.nio.ch`: allow the Ares advice to reflectively read fields of intercepted file, network and channel objects (for example `Socket.delegate`)
  - `--add-opens java.base/java.util`, `java.util.concurrent`, `java.util.concurrent.atomic`, `java.util.concurrent.locks`: allow the Ares advice to reflectively read fields of intercepted collection and concurrency objects (for example `ThreadPoolExecutor.ctl`)

#### How compile-time weaving works

1. **After compilation:** the `io.freefair.aspectj.post-compile-weaving` plugin runs `ajc` **after** `javac` finishes compiling your source files to bytecode.
2. **Aspect discovery:** `ajc` only weaves binary aspects from JARs placed on its **aspect path**; it does not pick them up from the ordinary compile classpath. The `aspect` dependency from [Add Ares dependencies](#add-ares-dependencies) puts the Ares JAR there.
3. **Weaving:** `ajc` reads the compiled `.class` files in the project's output directory and weaves in any code whose execution matches the pointcut expressions defined in the discovered aspects.
4. **Runtime references:** the woven bytecode references AspectJ runtime classes, supplied by `aspectjrt` on the bootstrap classpath (configured in the agent step above).

**Without the plugin, no weaving occurs** and the `-Xbootclasspath/a:` flag has no effect.

#### Make the build faster

Every Artemis submission is built in a fresh container, so each of the steps below saves time on
every submission. None of them changes what `ajc` weaves or what Ares enforces.

> **Tip (aspect path):** Let `ajc` look for aspects in the Ares JAR only. The `aspect`
> configuration is transitive, so by default `ajc` searches every dependency of Ares for aspects
> as well, which costs time and finds none.
>
> ```gradle
> configurations {
>     aresAspectPath {
>         canBeConsumed = false
>         canBeResolved = true
>         transitive = false
>     }
> }
>
> dependencies {
>     aresAspectPath "de.tum.cit.ase:ares:${aresVersion}"
> }
>
> tasks.named('compileJava') {
>     ajc.options.aspectpath.setFrom(configurations.aresAspectPath)
> }
> ```
>
> Keep the `aspect` dependency as it is. If a future Ares release ships aspects in a separate
> artefact, this setting leaves them out, so rerun the negative control from
> [Verify your setup](#verify-your-setup) after every Ares upgrade.

> **Tip (test classes):** The plugin runs `ajc` on the test classes as well, which have no aspects
> to weave in. Switching that run off saves a second `ajc` start:
>
> ```gradle
> tasks.named('compileTestJava') {
>     ajc.enabled = false
> }
> ```

> **Tip (Gradle daemon):** Add a `gradle.properties` file next to `build.gradle`:
>
> ```properties
> org.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=384m -XX:TieredStopAtLevel=1 -XX:+UseSerialGC
> ```
>
> The first two values are Gradle's own defaults, repeated because setting `org.gradle.jvmargs`
> replaces them. The last two make the short-lived daemon start faster and use less CPU. They
> apply to the Gradle daemon only, not to the JVM that runs the tests, so they do not change how
> fast student code runs or when a `@StrictTimeout` fires.

> **Tip (plugin version):** Use a version of the AspectJ plugin that your build image already has
> in its Gradle cache. Otherwise every build downloads it, together with its Kotlin libraries.

### Annotate the test with `@Policy`

Without the plugin, `@Policy` does not switch the sandbox on by itself: the Ares test annotation beneath it, such as `@PublicTest` or `@HiddenTest`, is what registers the extensions, and a method carrying a plain JUnit `@Test` with a `@Policy` runs unsupervised without saying so. See [Test Annotations](../test-annotations.md).

### Apply the reserved-package boundary

Apply the shipped `GradleReservedPackages.gradle`, which registers `verifyAresReservedPackagesV3` over the whole `sourceSets.main.output`, classes and resources alike, and then attach it in **two** places:

```gradle
tasks.named('check') { dependsOn tasks.named('verifyAresReservedPackagesV3') }
tasks.withType(Test).configureEach { dependsOn tasks.named('verifyAresReservedPackagesV3') }
```

If your exercise still contains a `verifyAresReservedPackagesV1` task, migrate it. A `verifyAresReservedPackagesV2` task gates every `Test` task but carries prefix version 3, which leaves out `de.tum.cit.ase.ares.generated`, so replace it as well. In a multi-project build, apply the snippet to **every** project that compiles student code.

### Apply the source-folder report

Apply the shipped `GradleSourceRoots.gradle`, which `src/main/resources/de/tum/cit/ase/ares/api/configuration/sourceRoots/` holds, as `gradle/AresSourceRoots.gradle`:

```groovy
// Ares source-root report, version 1.
apply from: 'gradle/AresSourceRoots.gradle'
```

Without the snippet, or without `--add-exports java.base/jdk.internal.misc=ALL-UNNAMED` on the test JVM, Ares refuses a test without a policy and names the fix. Apply it to every project whose tests run Ares, since it covers only its own project.

### Complete manual `build.gradle`

This is the manual equivalent of the plugin, as the Gradle example carried it before it moved onto the plugin.

```gradle
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test
import org.gradle.process.CommandLineArgumentProvider

plugins {
    id 'java'
    id 'io.freefair.aspectj.post-compile-weaving' version '9.8.0'
}

ext {
    aresVersion = '2.3.0'
    aspectjVersion = '1.9.25.1'
}

repositories {
    mavenCentral()
}

configurations {
    aresAgent {
        canBeConsumed = false
        canBeResolved = true
        transitive = false
    }
    aresAspectjRuntime {
        canBeConsumed = false
        canBeResolved = true
        transitive = false
    }
    aresAspectPath {
        canBeConsumed = false
        canBeResolved = true
        transitive = false
    }
}

dependencies {
    aresAgent "de.tum.cit.ase:ares:${aresVersion}:agent"
    aresAspectjRuntime "org.aspectj:aspectjrt:${aspectjVersion}"
    testImplementation "de.tum.cit.ase:ares:${aresVersion}"
    aspect "de.tum.cit.ase:ares:${aresVersion}"
    implementation "org.aspectj:aspectjrt:${aspectjVersion}"
    aresAspectPath "de.tum.cit.ase:ares:${aresVersion}"
}

tasks.named('compileJava') {
    ajc.options.aspectpath.setFrom(configurations.aresAspectPath)
}

tasks.named('compileTestJava') {
    ajc.enabled = false
}

abstract class AresJvmArguments implements CommandLineArgumentProvider {
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    abstract ConfigurableFileCollection getAgentJar()

    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    abstract ConfigurableFileCollection getAspectjRuntimeJar()

    @Override
    Iterable<String> asArguments() {
        [
                "-javaagent:${agentJar.singleFile.absolutePath}".toString(),
                "-Xbootclasspath/a:${aspectjRuntimeJar.singleFile.absolutePath}".toString(),
                '--add-exports', 'java.base/java.lang=ALL-UNNAMED',
                '--add-exports', 'java.base/jdk.internal.misc=ALL-UNNAMED',
                '--add-opens', 'java.base/java.io=ALL-UNNAMED',
                '--add-opens', 'java.base/java.lang=ALL-UNNAMED',
                '--add-opens', 'java.base/java.lang.reflect=ALL-UNNAMED',
                '--add-opens', 'java.base/java.net=ALL-UNNAMED',
                '--add-opens', 'java.base/java.nio=ALL-UNNAMED',
                '--add-opens', 'java.base/java.nio.channels=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util.concurrent=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util.concurrent.atomic=ALL-UNNAMED',
                '--add-opens', 'java.base/java.util.concurrent.locks=ALL-UNNAMED',
                '--add-opens', 'java.base/jdk.internal.misc=ALL-UNNAMED',
                '--add-opens', 'java.base/sun.net.www.protocol.http=ALL-UNNAMED',
                '--add-opens', 'java.base/sun.net.www.protocol.https=ALL-UNNAMED',
                '--add-opens', 'java.base/sun.nio.ch=ALL-UNNAMED',
                '--add-opens', 'jdk.unsupported/sun.misc=ALL-UNNAMED'
        ]
    }
}

def aresJvmArguments = objects.newInstance(AresJvmArguments)
aresJvmArguments.agentJar.from(configurations.aresAgent)
aresJvmArguments.aspectjRuntimeJar.from(configurations.aresAspectjRuntime)

tasks.withType(Test).configureEach {
    useJUnitPlatform()
    jvmArgumentProviders.add(aresJvmArguments)
}

// Ares reserved-package build boundary, version 3. See Section 4.
apply from: 'gradle/AresReservedPackages.gradle'
```

</details>

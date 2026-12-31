---
title: "Maven"
sidebar_position: 1
description: "Protecting a Maven project with Ares 2 in Postcompile mode, from dependency to enforced policy."
---

:::tip[Simple Story]
This page sets up, step by step, an examination in which the teacher picks up the rule sheet for
each question and puts it away afterwards. One step is not optional: the school's office has to
make sure that the rule sheet on the desk is the head teacher's.

[Who is who](/instructor/who-is-who)
:::

## The path, in order

1. **Declare the Ares Maven plugin** and set its four settings, below.
2. **[Set up the public and hidden test model](../setup.md)**.
3. **[Write the policy](../policy-configuration.md)**, choosing one of the four `JAVA_USING_MAVEN_*` configurations, and name it as the exercise's standard policy, below.
4. **[Mark your hidden tests](../test-annotations.md)** with `@HiddenTest` and give them a `@Deadline`. A test without an Ares annotation counts as public ([Auto-Injection](../auto-injection.md)).
5. **Verify with both controls**, below.

The plugin does every step that earlier versions of this page described by hand: the dependencies, the weaving, the agent and the reserved-package boundary. An exercise that cannot use the plugin follows the [manual setup](#manual-setup-without-the-plugin) at the end of this page.

## Declare the Ares Maven plugin

The plugin needs Java Development Kit (JDK) 25 and Maven 3.9. It runs on JDK 17 as well. The plugin refuses any Maven other than a 3.9 release, Maven 4 included.

```xml
<properties>
    <ares.is-enabled-for-this-exercise>true</ares.is-enabled-for-this-exercise>
    <ares.the-standard-policy-for-this-exercise-is>SecurityConfiguration.yaml</ares.the-standard-policy-for-this-exercise-is>
    <ares.instrumentation.agent-is-enabled-in-this-exercise>true</ares.instrumentation.agent-is-enabled-in-this-exercise>
    <ares.aspectj.weaver-is-enabled-in-this-exercise>true</ares.aspectj.weaver-is-enabled-in-this-exercise>
</properties>

<build>
    <plugins>
        <plugin>
            <groupId>de.tum.cit.ase</groupId>
            <artifactId>ares-maven-plugin</artifactId>
            <version>2.2.2</version>
            <extensions>true</extensions>
        </plugin>
    </plugins>
</build>
```

The plugin's version is the Ares version it sets up. `<extensions>true</extensions>` is required: it lets the plugin set up the build before Maven plans it. Without it, Maven runs none of the plugin, and no readiness line appears.

### What the plugin sets up

The plugin changes the build in memory while Maven reads it, never the `pom.xml` on disk.

- **Ares on the class path**, in `provided` scope. The build declares no Ares dependency of its own.
- **Weaving**, while the weaver is on. The plugin adds the `aspectj-maven-plugin`, which weaves the Ares aspects into the main classes, the code students write, once the Java compiler has compiled them. The plugin sets `maven.main.skip` to `false`, so a value left over from a manual setup does not stop the compiler.
- **The mark on every test class**, even while the weaver is off. The `aspectj-maven-plugin` adds it to the compiled test classes before the tests run. It tells JUnit to start Ares, and it is not enforcement ([Auto-Injection](../auto-injection.md#how-ares-joins-a-test)). An aspect in the student's code never reaches your tests this way.
- **The agent and the Java Virtual Machine (JVM) arguments** Ares needs, added to the `argLine` of `maven-surefire-plugin` after the arguments the build sets itself, so a JaCoCo agent keeps working. While the agent is off, the plugin leaves out `-javaagent`.
- **Supervision of every test.** Surefire hands JUnit the settings, and every marked JUnit Jupiter test runs under Ares ([Auto-Injection](../auto-injection.md)).
- **The policy check**, as the goal `check-policy`, before Maven compiles anything. It fails the build when the policy names a Gradle configuration, or a backend that the settings switch off.
- **The reserved-package boundary**, as the goal `verify-reserved-packages`, once Maven has copied the resources and again before the tests run. See [below](#reject-student-classes-in-reserved-packages).
- **The readiness lines** in the build log, the first one from the goal `readiness` once both checks passed ([Auto-Injection](../auto-injection.md#the-readiness-line)), with `buildTool=MAVEN` and a `JAVA_USING_MAVEN_*` configuration.
- **Your test classes**, as every class compiled into the test output folder, `target/test-classes` unless `<testOutputDirectory>` names another, even one the policy does not list ([Auto-Injection](../auto-injection.md#test-classes-the-policy-does-not-list)).
- **A run with only Jupiter tests.** Ares stops a run in which another engine found a test. A JUnit 4 vintage engine that Surefire adds by itself finds none and does not stop it ([Auto-Injection](../auto-injection.md#what-ares-supervises)).

Each goal runs on its own as well, for example `mvn ares:check-policy`.

### The settings

| Setting | Default | Meaning |
|---|---|---|
| `ares.is-enabled-for-this-exercise` | `true` | `false` switches every part of Ares off |
| `ares.the-standard-policy-for-this-exercise-is` | not set | Path of the policy, relative to the project folder. Not set means Ares's built-in, most restrictive policy |
| `ares.instrumentation.agent-is-enabled-in-this-exercise` | `true` | `false` attaches no instrumentation agent |
| `ares.aspectj.weaver-is-enabled-in-this-exercise` | `true` | `false` weaves no AspectJ aspects into the student's code. The plugin still marks the test classes |

Write the settings as properties in `pom.xml`. The plugin reads them only there: `-D` on the command line does not change them.

These four are all there is. The rest is not a setting, for these reasons:

- **Which test runs Ares watches:** all of them, since a run Ares does not watch runs the student's code unsupervised.
- **Switching off one build check:** the checks are what stop a student from taking Ares over.
- **Hiding the readiness lines:** Artemis reads them.
- **Another Ares or AspectJ version:** the plugin's version is the Ares version.
- **Extra JVM arguments:** set the `argLine` of `maven-surefire-plugin` as for any Maven project; the plugin adds its own after them.
- **Several standard policies:** put `@Policy` on a test class or a test method instead.

### What the plugin refuses

The plugin fails the build, with a message saying what to change, when:

- a property starts with `ares.` but is none of the four settings, for example a misspelt one. `ares.version`, where Maven projects keep the Ares version, is the one exception;
- a switch is neither `true` nor `false`;
- Ares is on while the agent and the weaver are both off, so nothing could watch the student's code;
- the policy path is absolute or leaves the project folder;
- the policy lies in the student's source or resource folders, where the student can change it, or anywhere but directly in the project folder or in a test source or test resource folder. For a symbolic link, the plugin checks where it leads;
- the test output folder (`<testOutputDirectory>`) is, lies in or holds the student's output folder or one of the student's source or resource folders. Ares trusts every class in the test output folder, so a student class there runs unchecked;
- the policy names a Gradle configuration, or a backend that the settings switch off (`check-policy`);
- the build still carries a manual Ares setup: an `aspectj-maven-plugin`, an Ares agent attached in an `argLine`, or Ares declared in another version;
- the build declares `maven-failsafe-plugin`, whose tests the plugin does not supervise;
- Surefire runs the tests in its own JVM, with `forkCount` set to `0`, where the Ares arguments never reach them;
- Surefire's `classpathDependencyScopeExclude` is set, or its `classpathDependencyExcludes` (or `maven.test.dependency.excludes`) holds an entry that could match Ares, so the tests could run without Ares;
- the build uses `maven-surefire-plugin` older than 3, or already hands JUnit a setting whose name starts with `ares.`;
- Maven is not a 3.9 release.

Ares reads the class folders from `pom.xml`. If the POM moves them with `<directory>`, `<outputDirectory>` or `<testOutputDirectory>`, write each as a path, using no Maven property except `${project.basedir}` and `${project.build.directory}`. Ares refuses any other property, because it cannot tell which folder that property names.

The Java compiler compiles the student's code as it does without Ares, so code that needs a newer Java version than your `release` setting allows does not compile. Ares weaves with the Java version your build sets, either in the `maven.compiler.*` properties or directly on the `maven-compiler-plugin`. Without either, it uses Java 17.

### Switching Ares off

With `ares.is-enabled-for-this-exercise` set to `false`, the plugin adds only the Ares dependency, so tests that still use Ares annotations compile. It weaves nothing, attaches no agent, supervises no test and prints a `DISABLED` readiness line. Without the plugin block and the four settings, the exercise is a plain Maven project.

### Postcompile only

The plugin sets up Postcompile and nothing else. Do not declare it in a [Precompile](../precompile/maven.md) exercise: it cannot tell the two apart, and the Precompile setup stays manual.

In a multi-module build, declare the plugin in **every** module that compiles student code: the plugin covers only the module that declares it.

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
thisPolicyFileCompliesToThePolicyVersion: 1
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION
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

Ares trusts a number of runtime identities **by name**, including its own `de.tum.cit.ase.ares.api` package and the platform namespaces. If a student can put a class into one of those packages, that class inherits the trust and every other check can be walked around. The build must therefore refuse to compile student output into a reserved package. The plugin does this with the goal `verify-reserved-packages`. No setting switches it off on its own: it is left out only while `ares.is-enabled-for-this-exercise` is `false`, when Ares supervises nothing at all.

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

`verify-reserved-packages` checks the whole `target/classes`, classes and resources alike, twice: in the phase `process-resources`, after Maven copies the resources and before the compiler runs, and in the phase `process-test-classes`. The first run stops a service file that makes the compiler run an annotation processor from the submission. Both phases precede `test`, so `mvn test` runs the check before Surefire starts the tests.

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

The build descriptor and the command that invokes it are **trusted instructor configuration**. The failure message says "No bypass flag is supported", and that is a statement about the plugin and the shipped snippets: they offer no opt-out of their own. It is not a claim that the check survives an adversary who controls the build. Anyone who can edit `build.gradle` or `pom.xml`, or pass `-Dmaven.antrun.skip` to a manual setup, can remove the boundary outright.

The threat this addresses is student **code** that declares a reserved package, not student control over the build. Your exercise template and its CI must own the build files and the invocation, and must fail visibly if either is altered.

## Keep hidden report details out of build output

After its deadline, Ares replaces a hidden test's own failure message with `Hidden test failed.`, so the build log shows that text and its stack trace, never the student's message. In the `maven-surefire-plugin` configuration, `printSummary` set to `false` keeps the per-class summary lines out of the log, and `useFile` set to `true` writes the reports to `target/surefire-reports`. Neither setting hides the failure itself, and the report files still contain the details of public failures.

## Verify your setup

### Start from a runnable example

The fastest check is to run something that is already known to work:

```bash
cd examples/ares-exercise-gradle && ./gradlew test
```

```bash
cd examples/ares-exercise-maven && mvn test
```

Each example is a complete exercise: supervised code, a policy and a test class. The Maven example sets Ares up through the plugin, the Gradle example by hand. Each has a `README.md` stating the exact expected output. If an example passes but your project does not, the difference between the two is your defect.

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
- Switch off the backend your policy needs: the agent for a configuration ending in `_INSTRUMENTATION`, the weaver for one ending in `_ASPECTJ`. The build must fail at `check-policy`, naming the setting.
- Add a class in `de.tum.cit.ase.ares.api` to the student sources. The build must fail with the reserved-package diagnostic.

In the [manual setup](#manual-setup-without-the-plugin), break it by removing a component instead:

- Remove `-javaagent` from an exercise whose configuration ends in `_INSTRUMENTATION`. The negative control must now fail to reject.
- Remove `<aspectLibraries>` from an exercise whose configuration ends in `_ASPECTJ`. Every test must now fail with a message naming a supervised class that lacks the Ares aspects.

Each break must be made in the mode that depends **only** on the removed component. Removing `-javaagent` from an AspectJ exercise leaves direct calls checked, because the aspects were woven at compile time. Ares then refuses student code that reaches a checked operation through a method reference, `super` or `super(...)`.

> **What happens without the agent?** Ares's **static analysis** (ArchUnit/WALA) still works, and **AspectJ enforcement** still works, because those aspects are woven at compile time. AspectJ then refuses each method reference, `super` call and `super(...)` that reaches a checked operation, because it cannot check them alone. The **ByteBuddy instrumentation** path is inactive, since it relies on the agent to transform classes at load time. If you use an `INSTRUMENTATION` configuration, students could then bypass runtime restrictions, so always ensure the agent is loaded.

## Manual setup without the plugin

Use the manual setup only for an exercise that cannot declare the plugin. It needs every step below, and the same policy file, controls and checks as above.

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

There is no repository step for Maven: the super-POM already defines Central at `https://repo.maven.apache.org/maven2`, so re-declaring it adds nothing and can conflict with an organisational mirror.

#### Declare the versions once

```xml
<properties>
    <maven.compiler.source>17</maven.compiler.source>
    <maven.compiler.target>17</maven.compiler.target>
    <ares.version>2.2.2</ares.version>
    <aspectj.version>1.9.25.1</aspectj.version>
    <!-- ajc alone compiles the main sources, see the AspectJ step. -->
    <maven.main.skip>true</maven.main.skip>
    <!-- Keeps @{argLine} resolvable when JaCoCo is not part of the run. -->
    <argLine></argLine>
</properties>
```

**Explanation:** the two version properties remove repetition, exactly as in [Declare the versions once](#declare-the-versions-once). `maven.main.skip` belongs to the AspectJ step below. The empty `argLine` property matters for a different reason, explained in the agent step above.

#### Add Ares dependencies

```xml
<dependency>
    <groupId>de.tum.cit.ase</groupId>
    <artifactId>ares</artifactId>
    <version>${ares.version}</version>
    <scope>provided</scope>
</dependency>
<dependency>
    <groupId>org.aspectj</groupId>
    <artifactId>aspectjrt</artifactId>
    <version>${aspectj.version}</version>
</dependency>
```

**Explanation:**

- **Ares must be `provided`, not `test`.** This is the single most common way to get a Maven setup that compiles but never enforces anything. The `aspectj-maven-plugin` resolves its `<aspectLibraries>` against the **compile-visible** project dependencies, and it weaves the *main* classes during `compile`, where a test-scoped artefact does not exist. A `<scope>test</scope>` Ares therefore fails the build with `The artifact de.tum.cit.ase:ares referenced in aspectj plugin as an aspect library, is not found the project dependencies`. `provided` scope is visible at compile time **and** at test time, while still being absent from the packaged artefact and from anything that consumes the exercise transitively, which is exactly the scope an exercise wants.
- `aspectjrt` provides the classes woven bytecode references, and for the same reason it too has no `<scope>test</scope>`.

> **Note:** If your `pom.xml` already contains a `<dependencies>` section, add these to it instead of creating a new one.

#### Copy the agent and the AspectJ runtime to a known path

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-dependency-plugin</artifactId>
    <version>3.11.0</version>
    <executions>
        <execution>
            <id>copy-ares-runtime-jars</id>
            <phase>process-test-classes</phase>
            <goals>
                <goal>copy</goal>
            </goals>
            <configuration>
                <artifactItems>
                    <artifactItem>
                        <groupId>de.tum.cit.ase</groupId>
                        <artifactId>ares</artifactId>
                        <version>${ares.version}</version>
                        <classifier>agent</classifier>
                        <overWrite>true</overWrite>
                        <outputDirectory>${project.build.directory}/ares</outputDirectory>
                        <destFileName>ares-agent.jar</destFileName>
                    </artifactItem>
                    <artifactItem>
                        <groupId>org.aspectj</groupId>
                        <artifactId>aspectjrt</artifactId>
                        <version>${aspectj.version}</version>
                        <overWrite>true</overWrite>
                        <outputDirectory>${project.build.directory}/ares</outputDirectory>
                        <destFileName>aspectjrt.jar</destFileName>
                    </artifactItem>
                </artifactItems>
            </configuration>
        </execution>
    </executions>
</plugin>
```

**Explanation:** the agent must be named by an absolute path on the command line, so it has to exist at a path the build knows. Copying both JARs into `${project.build.directory}/ares` under fixed names gives that, and it means the version appears only in the properties.

The alternative some guides use, pointing `-javaagent` at `${settings.localRepository}/de/tum/cit/ase/ares/...`, is worse in three ways: it hard-codes the repository layout, it silently assumes the artefact has already been downloaded, and it repeats the version inside a path where an upgrade is easy to miss. `process-test-classes` runs immediately before `test`, so the JARs are in place when Surefire starts.

#### Attach the agent via maven-surefire-plugin

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-surefire-plugin</artifactId>
    <version>3.6.0</version>
    <configuration>
        <printSummary>false</printSummary>
        <useFile>true</useFile>
        <argLine>
            @{argLine}
            "-javaagent:${project.build.directory}/ares/ares-agent.jar"
            "-Xbootclasspath/a:${project.build.directory}/ares/aspectjrt.jar"
            --add-exports java.base/java.lang=ALL-UNNAMED
            --add-exports java.base/jdk.internal.misc=ALL-UNNAMED
            --add-opens java.base/java.io=ALL-UNNAMED
            --add-opens java.base/java.lang=ALL-UNNAMED
            --add-opens java.base/java.lang.reflect=ALL-UNNAMED
            --add-opens java.base/java.net=ALL-UNNAMED
            --add-opens java.base/java.nio=ALL-UNNAMED
            --add-opens java.base/java.nio.channels=ALL-UNNAMED
            --add-opens java.base/java.util=ALL-UNNAMED
            --add-opens java.base/java.util.concurrent=ALL-UNNAMED
            --add-opens java.base/java.util.concurrent.atomic=ALL-UNNAMED
            --add-opens java.base/java.util.concurrent.locks=ALL-UNNAMED
            --add-opens java.base/jdk.internal.misc=ALL-UNNAMED
            --add-opens java.base/sun.net.www.protocol.http=ALL-UNNAMED
            --add-opens java.base/sun.net.www.protocol.https=ALL-UNNAMED
            --add-opens java.base/sun.nio.ch=ALL-UNNAMED
            --add-opens jdk.unsupported/sun.misc=ALL-UNNAMED
        </argLine>
    </configuration>
</plugin>
```

**Explanation:**

- **Pin the version.** Without `<version>`, the plugin floats with whatever the super-POM binds, and a Maven upgrade silently changes how your tests are launched.
- **`@{argLine}` is not optional if anything else contributes Java Virtual Machine (JVM) arguments.** JaCoCo's `prepare-agent` goal works by *setting* the `argLine` property. A plain `<argLine>` overwrites it, and coverage then silently reports nothing. `@{argLine}` expands the property late, so both survive. That is why [Declare the versions once](#declare-the-versions-once) declares an empty `<argLine></argLine>` property: without it, a run in which JaCoCo does not participate fails with an unresolved `@{argLine}`.
- **Quote the two paths.** `${project.build.directory}` contains a space whenever the project sits under a directory such as `My Projects`. Surefire splits `argLine` on whitespace but honours double quotes, so the quotes are what keep such a path in one piece.
- **Merging with existing arguments.** If your exercise already sets `argLine`, append these entries to it rather than replacing them, keeping `@{argLine}` first. If another Java agent is present, order matters: put the Ares agent **after** a coverage agent such as JaCoCo, so coverage instrumentation is applied to the classes Ares then transforms rather than the reverse.
- The module access flags are identical to the Gradle ones; see the agent step above for the per-flag explanation.

#### Configure AspectJ compile-time weaving

Your build must run the AspectJ compiler to weave the Ares security aspects into student bytecode. Without this step, the `-Xbootclasspath/a:` flag only provides runtime classes and no weaving ever occurs.

```xml
<plugin>
    <groupId>dev.aspectj</groupId>
    <artifactId>aspectj-maven-plugin</artifactId>
    <version>1.14.1</version>
    <dependencies>
        <dependency>
            <groupId>org.aspectj</groupId>
            <artifactId>aspectjtools</artifactId>
            <version>${aspectj.version}</version>
        </dependency>
    </dependencies>
    <configuration>
        <forceAjcCompile>true</forceAjcCompile>
        <complianceLevel>${maven.compiler.source}</complianceLevel>
        <source>${maven.compiler.source}</source>
        <target>${maven.compiler.target}</target>
        <aspectLibraries>
            <aspectLibrary>
                <groupId>de.tum.cit.ase</groupId>
                <artifactId>ares</artifactId>
            </aspectLibrary>
        </aspectLibraries>
    </configuration>
    <executions>
        <execution>
            <id>weave-main-classes</id>
            <phase>compile</phase>
            <goals>
                <goal>compile</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

**Explanation:**

- `aspectjtools` is the AspectJ compiler itself, declared as a plugin dependency so the plugin uses the version from `${aspectj.version}`.
- `forceAjcCompile` forces `ajc` to run even though the student project contains no `.aj` source files. This is essential, because the aspects come from the Ares library rather than from the project. `ajc` still needs at least one source file and otherwise fails with `no sources specified`. If your template starts without a class, keep a `package-info.java` in the supervised package.
- `<aspectLibraries>` puts the Ares JAR on the **aspect path**. Without it the plugin runs but weaves nothing, since `ajc` does not pick up binary aspects from the ordinary compile classpath. The entry references the dependency from the dependency step above, so no version is repeated.
- The execution binds `ajc` to `compile`, so `mvn compile` already builds and weaves the main classes. `ajc` compiles the main sources itself, so `maven.main.skip` in the properties stops `javac` from compiling them first. Otherwise a class only `javac` writes, such as the table behind a `switch` over an enum, stays in `target/classes` without the aspects. Only main classes are woven; test classes are left untouched.

### Annotate the test with `@Policy`

`@Policy` links the test to the configuration file and defines the part of the student project
that should be supervised. It does not switch the sandbox on by itself: the Ares test annotation
beneath it is what registers the extensions, and a method carrying a plain JUnit `@Test` with a
`@Policy` runs unsupervised without saying so. See
[Test Annotations](../test-annotations.md).

```java
@Policy(
    value = "SecurityConfiguration.yaml",       // path to the configuration file
    withinPath = ""
)
@PublicTest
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

### Apply the reserved-package boundary

Apply the shipped `MavenReservedPackages.xml`, a `maven-antrun-plugin` check that scans `${project.build.outputDirectory}`. It runs at `process-resources`, after Maven copies the resources and before the compiler runs, and again at `process-classes`, after compilation. The first run stops a service file that makes the compiler run an annotation processor from the submission. Both phases precede `test`, so `mvn test` runs it. Version 2 changed nothing for Maven. Version 3 adds the framework files described below, the generated package and the run before compilation. If your exercise has an execution of `maven-antrun-plugin` of its own, write `<target combine.self="override">` in it, since Maven otherwise adds the tasks of this check to it.

### Complete manual `pom.xml`

The working version of this file is [`examples/ares-exercise-maven`](https://github.com/ls1intum/Ares2/tree/main/examples/ares-exercise-maven).

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
    <modelVersion>4.0.0</modelVersion>
    <groupId>org.example</groupId>
    <artifactId>ares-exercise</artifactId>
    <version>1.0.0</version>

    <properties>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <maven.compiler.source>17</maven.compiler.source>
        <maven.compiler.target>17</maven.compiler.target>
        <ares.version>2.2.2</ares.version>
        <aspectj.version>1.9.25.1</aspectj.version>
        <!-- ajc alone compiles the main sources, see the AspectJ step. -->
        <maven.main.skip>true</maven.main.skip>
        <!-- Keeps @{argLine} resolvable when JaCoCo is not part of the run. -->
        <argLine></argLine>
    </properties>

    <dependencies>
        <!-- provided, not test: see Section 3.2.2. -->
        <dependency>
            <groupId>de.tum.cit.ase</groupId>
            <artifactId>ares</artifactId>
            <version>${ares.version}</version>
            <scope>provided</scope>
        </dependency>
        <dependency>
            <groupId>org.aspectj</groupId>
            <artifactId>aspectjrt</artifactId>
            <version>${aspectj.version}</version>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <!-- 1. Weave the Ares aspects into the student classes. -->
            <plugin>
                <groupId>dev.aspectj</groupId>
                <artifactId>aspectj-maven-plugin</artifactId>
                <version>1.14.1</version>
                <dependencies>
                    <dependency>
                        <groupId>org.aspectj</groupId>
                        <artifactId>aspectjtools</artifactId>
                        <version>${aspectj.version}</version>
                    </dependency>
                </dependencies>
                <configuration>
                    <forceAjcCompile>true</forceAjcCompile>
                    <complianceLevel>${maven.compiler.source}</complianceLevel>
                    <source>${maven.compiler.source}</source>
                    <target>${maven.compiler.target}</target>
                    <aspectLibraries>
                        <aspectLibrary>
                            <groupId>de.tum.cit.ase</groupId>
                            <artifactId>ares</artifactId>
                        </aspectLibrary>
                    </aspectLibraries>
                </configuration>
                <executions>
                    <execution>
                        <id>weave-main-classes</id>
                        <phase>compile</phase>
                        <goals>
                            <goal>compile</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>

            <!-- 2. Reserved-package build boundary, version 3. See Section 4. -->
            <!--    Copy the body of configuration/reservedPackages/MavenReservedPackages.xml here. -->

            <!-- 3. Put the agent and the AspectJ runtime at a known path. -->
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-dependency-plugin</artifactId>
                <version>3.11.0</version>
                <executions>
                    <execution>
                        <id>copy-ares-runtime-jars</id>
                        <phase>process-test-classes</phase>
                        <goals>
                            <goal>copy</goal>
                        </goals>
                        <configuration>
                            <artifactItems>
                                <artifactItem>
                                    <groupId>de.tum.cit.ase</groupId>
                                    <artifactId>ares</artifactId>
                                    <version>${ares.version}</version>
                                    <classifier>agent</classifier>
                                    <overWrite>true</overWrite>
                                    <outputDirectory>${project.build.directory}/ares</outputDirectory>
                                    <destFileName>ares-agent.jar</destFileName>
                                </artifactItem>
                                <artifactItem>
                                    <groupId>org.aspectj</groupId>
                                    <artifactId>aspectjrt</artifactId>
                                    <version>${aspectj.version}</version>
                                    <overWrite>true</overWrite>
                                    <outputDirectory>${project.build.directory}/ares</outputDirectory>
                                    <destFileName>aspectjrt.jar</destFileName>
                                </artifactItem>
                            </artifactItems>
                        </configuration>
                    </execution>
                </executions>
            </plugin>

            <!-- 4. Attach the agent and open the JDK internals Ares introspects. -->
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>3.6.0</version>
                <configuration>
                    <printSummary>false</printSummary>
                    <useFile>true</useFile>
                    <argLine>
                        @{argLine}
                        "-javaagent:${project.build.directory}/ares/ares-agent.jar"
                        "-Xbootclasspath/a:${project.build.directory}/ares/aspectjrt.jar"
                        --add-exports java.base/java.lang=ALL-UNNAMED
                        --add-exports java.base/jdk.internal.misc=ALL-UNNAMED
                        --add-opens java.base/java.io=ALL-UNNAMED
                        --add-opens java.base/java.lang=ALL-UNNAMED
                        --add-opens java.base/java.lang.reflect=ALL-UNNAMED
                        --add-opens java.base/java.net=ALL-UNNAMED
                        --add-opens java.base/java.nio=ALL-UNNAMED
                        --add-opens java.base/java.nio.channels=ALL-UNNAMED
                        --add-opens java.base/java.util=ALL-UNNAMED
                        --add-opens java.base/java.util.concurrent=ALL-UNNAMED
                        --add-opens java.base/java.util.concurrent.atomic=ALL-UNNAMED
                        --add-opens java.base/java.util.concurrent.locks=ALL-UNNAMED
                        --add-opens java.base/jdk.internal.misc=ALL-UNNAMED
                        --add-opens java.base/sun.net.www.protocol.http=ALL-UNNAMED
                        --add-opens java.base/sun.net.www.protocol.https=ALL-UNNAMED
                        --add-opens java.base/sun.nio.ch=ALL-UNNAMED
                        --add-opens jdk.unsupported/sun.misc=ALL-UNNAMED
                    </argLine>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

</details>

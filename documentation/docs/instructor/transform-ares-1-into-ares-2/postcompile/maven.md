---
title: "Maven"
sidebar_position: 2
description: "Migrating an Ares 1 Maven exercise onto Ares 2 in Postcompile mode: dependency, wiring, guard and verification."
---

:::tip[Simple Story]
This page does the school office's part of the move, for the way where the teacher picks up
the rule sheet for each question. The part that every office shares is on
[the common page](../index.md); do it before or alongside this one.

[Who is who](/instructor/who-is-who)
:::

## Before this page

Read [the common page](../index.md) for why to migrate, what changes, the import rewrite and the
annotation-to-policy translation. This page assumes you have a `security-policy.yaml` in hand.

## Replace the dependency and wire up the build

Remove the Ares 1 dependency:

```xml
<!-- DELETE THIS -->
<dependency>
    <groupId>de.tum.in.ase</groupId>
    <artifactId>artemis-java-test-sandbox</artifactId>
    <version>1.15.0</version>
    <scope>test</scope>
</dependency>
```

```gradle
// DELETE THIS
testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.15.0'
```

> **On the libraries Ares 1 bundled.** Ares 1 shipped JUnit 5, AssertJ and Hamcrest transitively, so exercises often relied on them without declaring them. Ares 2 still exposes JUnit and AssertJ; Hamcrest is the one that disappears. Regardless of what remains transitive, declare the test libraries your tests import. Relying on another library's transitive graph is what makes an upgrade break compilation for reasons unrelated to the upgrade.

Ares 2 needs four things where Ares 1 needed one: the dependency, AspectJ weaving of the student
bytecode, the agent attached to the test Java Virtual Machine (JVM), and a set of JVM module-access flags.

There is no repository step: Maven's super-POM already defines Central.

Declare the versions and an empty `argLine` property:

```xml
<properties>
    <maven.compiler.source>17</maven.compiler.source>
    <maven.compiler.target>17</maven.compiler.target>
    <ares.version>2.3.0</ares.version>
    <aspectj.version>1.9.25.1</aspectj.version>
    <!-- Keeps @{argLine} resolvable when JaCoCo is not part of the run. -->
    <argLine></argLine>
</properties>
```

Add the dependencies. **Note the scope.**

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

Your Ares 1 dependency was `<scope>test</scope>`, and carrying that scope across is the single most common way to produce a Maven build that compiles but enforces nothing. `aspectj-maven-plugin` resolves its `<aspectLibraries>` against the **compile-visible** dependencies and weaves the *main* classes during `process-classes`, where a test-scoped artefact does not exist. It fails with `The artifact de.tum.cit.ase:ares referenced in aspectj plugin as an aspect library, is not found the project dependencies`. `provided` is visible at compile time and at test time while staying out of the packaged artefact, which is what an exercise wants.

Weave the aspects:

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
            <phase>process-classes</phase>
            <goals>
                <goal>compile</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

`forceAjcCompile` is required because your project contains no `.aj` sources: the aspects come from the Ares JAR, and without this flag `ajc` would decline to run.

`ajc` fails with `no sources specified` when `src/main/java` holds no source file. If your template starts without a class, keep a `package-info.java` in the supervised package.

Put the agent and the AspectJ runtime at a path the build knows:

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

Do not point `-javaagent` at `${settings.localRepository}` instead. That hard-codes the repository layout, assumes the artefact has already been downloaded, and repeats the version inside a path where an upgrade is easy to miss.

Attach the agent:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-surefire-plugin</artifactId>
    <version>3.6.0</version>
    <configuration>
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

Three details that bite:

- **Pin the version.** Without `<version>`, Surefire floats with whatever the super-POM binds, and a Maven upgrade silently changes how tests are launched.
- **`@{argLine}` first.** JaCoCo's `prepare-agent` works by *setting* the `argLine` property. A plain `<argLine>` overwrites it and coverage silently reports nothing. This is why the properties block declares an empty `<argLine></argLine>`: without it, a run without JaCoCo fails on an unresolved `@{argLine}`.
- **Quote the two paths.** `${project.build.directory}` contains a space whenever the project sits under a directory such as `My Projects`. Surefire splits on whitespace but honours double quotes.

If another agent is present, put the Ares agent **after** a coverage agent, so coverage instrumentation is applied to the classes Ares then transforms rather than the reverse.

## Point the build at your sources

Which directories Maven compiles depends on your layout (see
[Know your project layout](../index.md#know-your-project-layout)).

- **Standard Maven layout.** `src/main/java`, `src/test/java` and `src/test/resources` are the
  defaults. Add nothing.
- **Standard Artemis layout.** Student code compiles from `assignment/src`, and the test code and
  the structure oracle `test.json` live under `test/`. Redirect the source and test directories, and
  declare `test/` as a test resource as well, so `test.json` reaches the test classpath:

  ```xml
  <build>
      <sourceDirectory>${project.basedir}/assignment/src</sourceDirectory>
      <testSourceDirectory>${project.basedir}/test</testSourceDirectory>
      <testResources>
          <testResource>
              <directory>${project.basedir}/test</directory>
          </testResource>
      </testResources>
      <!-- <plugins> ... </plugins> as below -->
  </build>
  ```

The `<testResources>` block is what puts `test.json` on the test classpath; without it every
structural test fails reporting a missing structure oracle. Ares reads these source roots by parsing
`pom.xml`, so declaring them here is what lets its structural tests find the student classes.

## Apply `@Policy` to the tests

Ares 1 needed no annotation to activate security; the test-type annotation was enough, and the security annotations configured it. Ares 2 keeps the test-type annotation and adds `@Policy`:

```java
package org.example;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;

@Policy("src/test/resources/SecurityPolicy.yaml")
public class PenguinTest {

    @PublicTest
    void name() {
        // ...
    }
}
```

The three parameters:

| Parameter | Meaning |
|---|---|
| `value` | Path to the policy file, relative to the working directory of the test run. Blank means the policy-free configuration of the step named in section 9 of this guide. From Ares 2.3.0, Ares refuses the test when a blank `value` hides an active `@Policy` naming a file on the class, an enclosing class, a superclass or an interface. Ares 2.2.2 does not check this |
| `withinPath` | Optional. Leave it out, and Ares takes the folder of the supervised package. Name a folder only if the project holds further classes on purpose, see below. It must start with `classes` or `test-classes` |
| `activated` | Defaults to `true`. `@Policy(activated = false)` is the explicit opt-out |

Most exercises need no `withinPath`. Setting it switches off the refusal of
[classes outside the supervised package](../../protect-a-java-project/policy-configuration.md#classes-outside-the-supervised-package).
Its value differs by build tool:

- **Gradle:** `classes/java/main/<package/path>`, for example `classes/java/main/org/example`
- **Maven:** `classes/<package/path>`, for example `classes/org/example`

`withinPath` does not change with your project layout. It points at the *compiled* bytecode under
the build output directory, not at your sources. Maven writes the main classes to `target/classes`
whether they came from `src/main/java` or `assignment/src`, so the Maven value stays
`classes/<package/path>` either way.

The `value` path, in contrast, does follow your layout, matching where you created the policy file:
`src/test/resources/SecurityPolicy.yaml` for the standard layout, `test/SecurityPolicy.yaml` (or the
package-mirrored `test/org/example/SecurityPolicy.yaml`) for the Artemis layout.

> **The activation rule that has no Ares 1 counterpart.** `@Policy` is not itself a JUnit extension and registers nothing. What activates Ares is the test-type annotation (`@Public`, `@Hidden`, `@PublicTest`, `@HiddenTest`). A test annotated with a plain JUnit `@Test` and a `@Policy` runs completely unsupervised, silently. If you migrate a test class and drop its `@Public` in the process, you lose all enforcement without any error.

## Replace the class-shadowing guard

Your Ares 1 exercise almost certainly contains a build-side guard preventing student classes from landing in trusted packages, as the Ares 1 documentation required. It must be replaced, not kept: the prefix list it uses names Ares 1's packages and third-party libraries that are no longer the relevant ones.

Ares 2 trusts a different set of identities by name, including its own `de.tum.cit.ase.ares.api` package, Byte Buddy, AspectJ, T. J. Watson Libraries for Analysis (WALA) and ArchUnit. Ares ships the executable snippets, so copy them rather than editing your old list:

- `GradleReservedPackages.gradle`
- `MavenReservedPackages.xml`
- `ReservedPackagePrefixes.txt` (the machine-readable list)

They ship inside the Ares JAR under `de/tum/cit/ase/ares/api/configuration/reservedPackages/`, and live in the Ares repository at `src/main/resources/de/tum/cit/ase/ares/api/configuration/reservedPackages/`. Both are reproduced in full below, so you can complete the migration without extracting them.

Two versions are pinned, and your exercise and its continuous integration (CI) must pin both. `RESERVED_PACKAGE_PREFIX_VERSION = 4` is the prefix data. `RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION = 3` is the build-side contract that enforces it.

Prefix version 3 widened the list to the Ares 1 breadth. A version 1 or 2 snippet now reserves too little rather than too much: it omits the test harness (JUnit, AssertJ) and Ares' other dependencies. A submission that places a class in one of those shadows the code that grades it. Upgrading the Ares dependency does not rewrite a build guard you copied earlier, so refresh any snippet below prefix version 3 from the shipped files. Prefix version 4, which boundary version 3 carries, adds `de.tum.cit.ase.ares.generated`, the package of the test hooks Ares generates in Precompile, so refresh a boundary version 2 snippet as well. Regenerate any previously generated helper sources too, since the upgrade does not replace their embedded reserved-package list either. This is a breaking change for an affected exercise: the build now rejects a submission that compiled before if it takes a reserved package.

Boundary version 3 rejects more than reserved packages. It rejects every file under `META-INF/services/` and `mockito-extensions/`, and the JUnit, ArchUnit, Logback and JaCoCo configuration files at the root of the student's output, such as `junit-platform.properties`, `archunit.properties` and `logback.xml`. It rejects a `module-info.class` in any folder too, because its `provides` clauses make Java run a student class. Those frameworks read such a file from the test class path before Ares is active, so it could run a student class unsupervised or hide ArchUnit findings. Ares matches these names in any letter case, because a file system that ignores letter case finds them under any spelling. Prefix version 4 reserves `de/tum/cit/ase/ares/generated` as well, because Precompile writes its generated code there. Keep your own files of this kind in `src/test/resources`, which the check does not scan. Migrate every exercise that still carries an older snippet.

### Maven

Delete the `maven-enforcer-plugin` execution with the `requireFilesDontExist` rule. Add this to `<build><plugins>`:

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-antrun-plugin</artifactId>
  <version>3.2.0</version>
  <configuration>
    <target>
      <mkdir dir="${project.build.outputDirectory}"/>
      <fileset id="ares.reserved.files" dir="${project.build.outputDirectory}" defaultexcludes="no">
        <or>
          <filename name="java/**" casesensitive="false"/>
          <filename name="javax/**" casesensitive="false"/>
          <filename name="sun/**" casesensitive="false"/>
          <filename name="jdk/**" casesensitive="false"/>
          <filename name="com/sun/**" casesensitive="false"/>
          <filename name="de/tum/cit/ase/ares/api/**" casesensitive="false"/>
          <filename name="de/tum/cit/ase/ares/generated/**" casesensitive="false"/>
          <filename name="net/bytebuddy/**" casesensitive="false"/>
          <filename name="org/aspectj/**" casesensitive="false"/>
          <filename name="com/ibm/wala/**" casesensitive="false"/>
          <filename name="com/tngtech/archunit/**" casesensitive="false"/>
          <filename name="junit/**" casesensitive="false"/>
          <filename name="org/junit/**" casesensitive="false"/>
          <filename name="org/opentest4j/**" casesensitive="false"/>
          <filename name="org/assertj/**" casesensitive="false"/>
          <filename name="org/mockito/**" casesensitive="false"/>
          <filename name="ch/qos/logback/**" casesensitive="false"/>
          <filename name="org/slf4j/**" casesensitive="false"/>
          <filename name="com/github/javaparser/**" casesensitive="false"/>
          <filename name="com/fasterxml/jackson/**" casesensitive="false"/>
          <filename name="org/yaml/**" casesensitive="false"/>
          <filename name="org/json/**" casesensitive="false"/>
          <filename name="com/opencsv/**" casesensitive="false"/>
          <filename name="org/jgrapht/**" casesensitive="false"/>
          <filename name="org/apiguardian/**" casesensitive="false"/>
          <filename name="org/apache/**" casesensitive="false"/>
          <filename name="org/eclipse/**" casesensitive="false"/>
          <filename name="org/gradle/**" casesensitive="false"/>
          <filename name="org/jacoco/**" casesensitive="false"/>
          <filename name="com/intellij/**" casesensitive="false"/>
          <filename name="worker/org/gradle/**" casesensitive="false"/>
          <filename name="de/tum/in/test/api/**" casesensitive="false"/>
          <filename name="META-INF/services/**" casesensitive="false"/>
          <filename name="archunit.properties" casesensitive="false"/>
          <filename name="archunit_ignore_patterns.txt" casesensitive="false"/>
          <filename name="junit-platform.properties" casesensitive="false"/>
          <filename name="logback.xml" casesensitive="false"/>
          <filename name="logback-test.xml" casesensitive="false"/>
          <filename name="logback.groovy" casesensitive="false"/>
          <filename name="logback.scmo" casesensitive="false"/>
          <filename name="logback-test.scmo" casesensitive="false"/>
          <filename name="mockito-extensions/**" casesensitive="false"/>
          <filename name="jacoco-agent.properties" casesensitive="false"/>
          <filename name="**/module-info.class" casesensitive="false"/>
        </or>
      </fileset>
      <resourcecount property="ares.reserved.package.count" refid="ares.reserved.files"/>
      <pathconvert property="ares.reserved.package.files" refid="ares.reserved.files" pathsep=", "/>
      <fail message="Ares reserved-package validation 3 rejected student output: ${ares.reserved.package.files}. No bypass flag is supported.">
        <condition><not><equals arg1="${ares.reserved.package.count}" arg2="0"/></not></condition>
      </fail>
    </target>
  </configuration>
  <executions>
    <execution>
      <id>verify-ares-reserved-resources-v3</id>
      <phase>process-resources</phase>
      <goals><goal>run</goal></goals>
    </execution>
    <execution>
      <id>verify-ares-reserved-packages-v3</id>
      <phase>process-classes</phase>
      <goals><goal>run</goal></goals>
    </execution>
  </executions>
</plugin>
```

The check runs at `process-resources`, after Maven copies the resources and before the compiler runs, and again at `process-classes`, after compilation. The first run stops a service file that makes the compiler run an annotation processor from the submission. Both phases precede `test`, so `mvn test` runs it. Version 2 changed nothing for Maven. Version 3 adds the framework files described above, the generated package and the run before compilation. If your exercise has an execution of `maven-antrun-plugin` of its own, write `<target combine.self="override">` in it, since Maven otherwise adds the tasks of this check to it.

> **What this boundary does not defend against.** The build descriptor and the command that invokes it are **trusted instructor configuration**. "No bypass flag is supported" describes the shipped snippets: they offer no opt-out of their own. It is not a claim that the check survives an adversary who controls the build. Anyone who can edit `build.gradle` or `pom.xml`, or pass `-Dmaven.antrun.skip`, can remove it. The threat addressed is student **code** that declares a reserved package. Your exercise template and its CI must own the build files and the invocation.

:::warning[Ares does not generate this boundary in either mode]
The shipped snippets under
[`configuration/reservedPackages/`](https://github.com/ls1intum/Ares2/tree/main/src/main/resources/de/tum/cit/ase/ares/api/configuration/reservedPackages)
appear in no copy configuration and are emitted by no code path. You install them by hand, in
Postcompile and in Precompile alike.
:::

## The alternative: no policy file at all

If your exercise's supervised code needs no file, network, command or thread access, you can skip Step 3 and Step 4's `value` parameter entirely. With the test-type annotation present and no `@Policy` (or a `@Policy` whose `value` is blank), Ares applies a policy-free configuration that grants none of those things. From Ares 2.3.0, Ares refuses a blank `@Policy` on a test method or a class instead when it hides an active `@Policy` that names a file. That `@Policy` can sit on its class, an enclosing class, a superclass or an interface.

What it restricts:

- **File system, network, command execution and thread creation: denied.** No allowance exists.
- **Package imports: restricted, not eliminated.** Without a policy, Ares permits every `java.*` package, the essential packages it ships, and each package of the supervised code with the packages below it. A recognised test class opens no package.
- **No default execution timeout yet.** A 3,000 ms limit is constructed, but timeouts belong to the Phobos test-case family, which Ares 2.3.0 generates without yet dispatching in-process. Add `@StrictTimeout` where a test needs a deadline.

It fixes the modes: always ArchUnit for static analysis and AspectJ for the runtime layer, with the build tool discovered from the project. So the AspectJ weaving of the step named in section 4 of this guide is what enforces at runtime here, and without the weaving Ares refuses the project. Every test then fails with a message naming a class that lacks the Ares aspects.

That discovery step has to succeed before any of this applies. Without a policy there is no explicitly selected build tool, so a project containing both a `pom.xml` and a `build.gradle` is rejected as ambiguous, and one containing neither is rejected as unsupported. Both fail the build outright rather than falling back to the restrictive configuration.

> **This is not the Ares 1 default.** Do not reach for it because "Ares 1 denied everything until I whitelisted something". Ares 1 denied *file paths* in the absence of `@WhitelistPath`, but the other domains had their own defaults, and package access was mostly permitted: `@BlacklistPackage`'s own documentation states that by default all packages can be used apart from `java.lang.reflect` and Ares internals. Check every domain your exercise touches before concluding that the policy-free configuration matches your old behaviour.

The second reason for caution is that without a policy, Ares derives from the project what a policy would have pinned:

- **The supervised package** is the build file's own group where it contains every declared package. Otherwise it is the topmost package the production sources declare, or the compiled classes where the sources cannot be read. Where the project declares no package and the build file no usable group, a configured default applies. Between unrelated packages the one whose package tree holds the most files wins. A submission with an unexpected file distribution can therefore still shift the enforcement scope. Ares then refuses the run if a class in `target/classes` lies outside the derived scope, so a decoy package cannot move the scope away from an assignment class in that folder. A decoy in a parent package can still widen it. That check reads only that folder, and an empty folder passes with a warning. A wide scope can fail correct tests too, because Ares compares class names with it as a plain prefix.
- **The exempt test classes** are found by scanning the discovered test source roots for annotated test classes. If students can add files beneath a test source root, they can obtain that exemption. The scanner names a nested test class as its class file is named (`Outer$Inner`), and every class it reports has to be compiled in the test output, or Ares stops with an error.

For a graded exercise, prefer a policy with six empty lists over no policy at all. It is equally strict and pins the scope, the exempt set and the mode.

## Verify the migration

A migration is verified when enforcement can be shown to fail for the right reason. Build a **pair** of controls in one domain:

- **Positive control:** supervised code performs an operation the policy permits. It must succeed. If it fails, enforcement is stricter than the policy says, or the policy does not say what you think.
- **Negative control:** supervised code performs an operation the policy does not permit. The test asserts the rejection. If it succeeds, enforcement is not active.

Two details decide whether this proves anything:

1. **The forbidden operation must happen in supervised code, not in the test.** A class named in `theFollowingClassesAreTestClasses` is exempt, so an operation performed by the test itself is *supposed* to succeed. Put it in the student-facing class and let the test assert the exception.
2. **The domain must permit exactly one thing, not nothing.** Ares adds a static deny-all rule only while a domain has **no** allowance. Under a fully restrictive file policy, the static analysis rejects the operation before the runtime layer is consulted, so the negative control passes even when the agent or the woven aspects check nothing, and it proves nothing. One allowance makes the runtime layer authoritative for that domain.

A correct run is therefore **green** and contains an asserted rejection. Then break the setup deliberately and confirm each break is detected:

- Remove the `aspect` dependency (Gradle) or `<aspectLibraries>` (Maven) from an `_ASPECTJ` exercise. Every test must now fail with a message naming a supervised class that lacks the Ares aspects.
- Remove `-javaagent` from an `_INSTRUMENTATION` exercise. Every test must now fail with a message that the Ares instrumentation agent is not attached. Removing it from an `_ASPECTJ` exercise leaves direct calls checked, because the aspects were woven at compile time, and makes Ares refuse method references, `super` calls and `super(...)` to an operation it checks.
- Add a class declaring `package de.tum.cit.ase.ares.api;` to the student sources. The build must fail with the reserved-package diagnostic.

:::note[`adviceDidNotMatch` warnings are expected]
An `_ASPECTJ` build prints one `[Xlint:adviceDidNotMatch]` warning for each Ares advice that found no
matching join point in the woven code. An exercise whose supervised code performs no file, network,
command or thread operation gives those advices nothing to match, so several such warnings are
expected and the build and tests still pass. Their presence shows the weaver processed the Ares
aspects; on its own it does not prove that the advice meant to match your code did, so keep the
positive and negative controls above.
:::

Two complete, runnable exercises are available in [`examples/`](https://github.com/ls1intum/Ares2/tree/main/examples), one per build tool. If an example passes and your migrated project does not, the difference between the two is your defect.

## Appendix: complete `pom.xml`

A working version of this file is [`examples/ares-exercise-maven`](https://github.com/ls1intum/Ares2/tree/main/examples/ares-exercise-maven).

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
        <ares.version>2.3.0</ares.version>
        <aspectj.version>1.9.25.1</aspectj.version>
        <!-- Keeps @{argLine} resolvable when JaCoCo is not part of the run. -->
        <argLine></argLine>
    </properties>

    <dependencies>
        <!-- provided, not test: see Section 4.2. -->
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
                        <phase>process-classes</phase>
                        <goals>
                            <goal>compile</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>

            <!-- 2. Reserved-package build boundary, version 3. Replaces the Ares 1
                    maven-enforcer-plugin rule. See Section 8.2. -->
            <plugin>
              <groupId>org.apache.maven.plugins</groupId>
              <artifactId>maven-antrun-plugin</artifactId>
              <version>3.2.0</version>
              <configuration>
                <target>
                  <mkdir dir="${project.build.outputDirectory}"/>
                  <fileset id="ares.reserved.files" dir="${project.build.outputDirectory}" defaultexcludes="no">
                    <or>
                      <filename name="java/**" casesensitive="false"/>
                      <filename name="javax/**" casesensitive="false"/>
                      <filename name="sun/**" casesensitive="false"/>
                      <filename name="jdk/**" casesensitive="false"/>
                      <filename name="com/sun/**" casesensitive="false"/>
                      <filename name="de/tum/cit/ase/ares/api/**" casesensitive="false"/>
                      <filename name="de/tum/cit/ase/ares/generated/**" casesensitive="false"/>
                      <filename name="net/bytebuddy/**" casesensitive="false"/>
                      <filename name="org/aspectj/**" casesensitive="false"/>
                      <filename name="com/ibm/wala/**" casesensitive="false"/>
                      <filename name="com/tngtech/archunit/**" casesensitive="false"/>
                      <filename name="junit/**" casesensitive="false"/>
                      <filename name="org/junit/**" casesensitive="false"/>
                      <filename name="org/opentest4j/**" casesensitive="false"/>
                      <filename name="org/assertj/**" casesensitive="false"/>
                      <filename name="org/mockito/**" casesensitive="false"/>
                      <filename name="ch/qos/logback/**" casesensitive="false"/>
                      <filename name="org/slf4j/**" casesensitive="false"/>
                      <filename name="com/github/javaparser/**" casesensitive="false"/>
                      <filename name="com/fasterxml/jackson/**" casesensitive="false"/>
                      <filename name="org/yaml/**" casesensitive="false"/>
                      <filename name="org/json/**" casesensitive="false"/>
                      <filename name="com/opencsv/**" casesensitive="false"/>
                      <filename name="org/jgrapht/**" casesensitive="false"/>
                      <filename name="org/apiguardian/**" casesensitive="false"/>
                      <filename name="org/apache/**" casesensitive="false"/>
                      <filename name="org/eclipse/**" casesensitive="false"/>
                      <filename name="org/gradle/**" casesensitive="false"/>
                      <filename name="org/jacoco/**" casesensitive="false"/>
                      <filename name="com/intellij/**" casesensitive="false"/>
                      <filename name="worker/org/gradle/**" casesensitive="false"/>
                      <filename name="de/tum/in/test/api/**" casesensitive="false"/>
                      <filename name="META-INF/services/**" casesensitive="false"/>
                      <filename name="archunit.properties" casesensitive="false"/>
                      <filename name="archunit_ignore_patterns.txt" casesensitive="false"/>
                      <filename name="junit-platform.properties" casesensitive="false"/>
                      <filename name="logback.xml" casesensitive="false"/>
                      <filename name="logback-test.xml" casesensitive="false"/>
                      <filename name="logback.groovy" casesensitive="false"/>
                      <filename name="logback.scmo" casesensitive="false"/>
                      <filename name="logback-test.scmo" casesensitive="false"/>
                      <filename name="mockito-extensions/**" casesensitive="false"/>
                      <filename name="jacoco-agent.properties" casesensitive="false"/>
                      <filename name="**/module-info.class" casesensitive="false"/>
                    </or>
                  </fileset>
                  <resourcecount property="ares.reserved.package.count" refid="ares.reserved.files"/>
                  <pathconvert property="ares.reserved.package.files" refid="ares.reserved.files" pathsep=", "/>
                  <fail message="Ares reserved-package validation 3 rejected student output: ${ares.reserved.package.files}. No bypass flag is supported.">
                    <condition><not><equals arg1="${ares.reserved.package.count}" arg2="0"/></not></condition>
                  </fail>
                </target>
              </configuration>
              <executions>
                <execution>
                  <id>verify-ares-reserved-resources-v3</id>
                  <phase>process-resources</phase>
                  <goals><goal>run</goal></goals>
                </execution>
                <execution>
                  <id>verify-ares-reserved-packages-v3</id>
                  <phase>process-classes</phase>
                  <goals><goal>run</goal></goals>
                </execution>
              </executions>
            </plugin>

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

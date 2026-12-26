# Ares 2 exercise, Gradle

A complete, runnable exercise. The scenario and the reasoning behind it are described once in [`examples/README.md`](../README.md); this file gives the command and the expected output.

## Run it

```bash
./gradlew test
```

Requires JDK 25; the Ares Gradle plugin also runs on JDK 17. The Gradle wrapper is included, so no Gradle installation is needed.

## Expected output

The build succeeds. The task list contains the policy check and the reserved-package validation, in either order, **before** the tests, and the log carries the two readiness lines, one from the plugin and one from Ares:

```
> Task :checkAresPolicy
> Task :verifyAresReservedPackages

> Task :test
[Ares] readiness v1 CONFIGURED buildTool=GRADLE aresVersion=2.2.2
[Ares] readiness v1 INITIALIZED policy=src/test/resources/SecurityPolicy.yaml sha256=… configuration=JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ aresVersion=2.2.2

BUILD SUCCESSFUL
```

All three tests pass: `name()`, `readsThePermittedFile()` and `rejectsTheForbiddenFile()`. Gradle hides test output by default; to see the individual results, open `build/reports/tests/test/index.html` or add `test { testLogging.showStandardStreams = true }`.

The AspectJ compiler prints a number of `[Xlint:adviceDidNotMatch]` warnings during `compileJava`. These are expected: the Ares JAR carries advice for the file, network, command and thread domains, and this exercise only touches files, so most of it matches nothing here.

## What is where

| Path | Purpose |
|---|---|
| `build.gradle` | The whole Ares setup: the Ares Gradle plugin and its four settings |
| `gradle.properties` | Optional: a leaner Gradle daemon JVM for a faster build; it does not affect the test JVM |
| `src/main/java/org/example/Penguin.java` | Supervised code, standing in for a student submission |
| `src/test/java/org/example/PenguinTest.java` | Trusted test class, exempt through the policy |
| `src/test/resources/SecurityPolicy.yaml` | Permits exactly one file, `allowed.txt` |
| `allowed.txt` / `secret.txt` | The permitted and the forbidden file, both created in the project directory so the exercise behaves the same on Windows, Linux and macOS |

`withinPath` is `classes/java/main/org/example` here. Maven uses `classes/org/example`, because the two build tools lay their output directories out differently.

## Configuration cache

The plugin is configuration-cache compatible:

```bash
./gradlew test --configuration-cache
```

Running that twice reports `Configuration cache entry reused`.

# Ares 2 exercise, Maven

A complete, runnable exercise. The scenario and the reasoning behind it are described once in [`examples/README.md`](../README.md); this file gives the command and the expected output.

## Run it

```bash
mvn test
```

Requires JDK 25 and Maven 3.9; the Ares Maven plugin also runs on JDK 17 with Maven 3.9 or newer.

## Expected output

The build succeeds. The policy check runs before anything is compiled, the reserved-package validation after the classes are compiled, and the log carries the two readiness lines, one from the plugin and one from Ares:

```
[INFO] --- ares:2.2.2:check-policy (ares-check-policy) @ ares-exercise-maven ---
...
[INFO] --- ares:2.2.2:verify-reserved-packages (ares-verify-reserved-packages) @ ares-exercise-maven ---
[INFO] --- ares:2.2.2:readiness (ares-readiness) @ ares-exercise-maven ---
[INFO] [Ares] readiness v1 CONFIGURED buildTool=MAVEN aresVersion=2.2.2
...
[Ares] readiness v1 INITIALIZED policy=src/test/resources/SecurityPolicy.yaml sha256=… configuration=JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ aresVersion=2.2.2
...
[INFO] BUILD SUCCESS
```

Surefire keeps per-test results in `target/surefire-reports/TEST-org.example.PenguinTest.xml` rather than printing them to the console. The three tests are `name()`, `readsThePermittedFile()` and `rejectsTheForbiddenFile()`. The last one asserts that Ares blocks the forbidden read, so a green run **is** the demonstration that enforcement works.

The AspectJ compiler prints a number of `[Xlint:adviceDidNotMatch]` warnings during `compile`. These are expected: the Ares JAR carries advice for the file, network, command and thread domains, and this exercise only touches files.

## What is where

| Path | Purpose |
|---|---|
| `pom.xml` | The whole Ares setup: the Ares Maven plugin and its four settings |
| `src/main/java/org/example/Penguin.java` | Supervised code, standing in for a student submission |
| `src/test/java/org/example/PenguinTest.java` | Trusted test class, exempt through the policy |
| `src/test/resources/SecurityPolicy.yaml` | Permits exactly one file, `allowed.txt` |
| `allowed.txt` / `secret.txt` | The permitted and the forbidden file, both created in the project directory so the exercise behaves the same on Windows, Linux and macOS |

`withinPath` is `classes/org/example` here. Gradle uses `classes/java/main/org/example`, because the two build tools lay their output directories out differently.

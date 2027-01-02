---
title: "Troubleshooting"
sidebar_position: 7
description: "The failures instructors hit when protecting or migrating an exercise, and what each one means."
---

:::tip[Simple Story]
When something goes wrong, look first at where it shows. Sometimes the teacher tells a pupil off
and names the rule they broke. Sometimes the school refuses to hold the examination at all. This
page matches each sign with what the head teacher has to change.

One case shows nothing: every answer passes, and nobody notices that the watching never started.

[Who is who](/instructor/who-is-who)
:::

The first section shows how to read an Ares error. The two tables after it are the fastest
route: find the message you saw. The sections after them cover the failures that show up as
wrong behaviour rather than as a message.

## Reading an Ares error message

When Ares stops a test, the message usually opens with a prefix that says who caused the
problem and when. If the tests run in German, the same prefix appears in German:

```text
Ares Security Error (Reason: Student-Code; Stage: Execution): ...
Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausführung): ...
```

- **`Reason: Student-Code`**: Ares blames the student's code. Usually it tried something the
  policy forbids, and the test fails on purpose. Change the policy only if you want to allow
  the operation. Some of these messages instead report something the student has to change,
  such as a class that takes the name of a test class.
- **`Reason: Ares-Code`**: the student is not at fault. Ares itself, the policy or the build
  setup is wrong. Check the policy and the setup against the tables below. If both look right,
  report a bug.
- **`Stage: Creation`** (`Erstellung`): Ares stopped while preparing its checks, for example
  while reading the policy.
- **`Stage: Execution`** (`Ausführung`): Ares stopped while a test was running. No test
  checks that a message's stage matches where Ares raised it, so treat the stage as a hint
  rather than a certainty.

A line on the error output that starts with `Ares note on` is no failure. Ares refused an action, but
the refusal is not the reported failure of the test, for example because the tested code caught it. The
[security policy manual](/contributor/subsystems/policy/security-policy-manual#773-failure-feedback)
says when Ares writes this line.

The [error message template](/contributor/subsystems/package-overview#error-message-template)
lists every part and the rules for writing a new message.

## Symptom table: setting Ares 2 up

| Problem | Possible Cause | Solution |
|---------|---------------|----------|
| `ClassNotFoundException: de.tum.cit.ase.ares.api.Policy` | Ares not on the test classpath | Verify the `testImplementation` dependency is present |
| `The artifact de.tum.cit.ase:ares referenced in aspectj plugin as an aspect library, is not found the project dependencies` | Maven only: Ares is `<scope>test</scope>`, but the aspect library is resolved against the compile-visible dependencies | Change the scope to `provided` (the dependency step above) |
| A test asserting on the violation text fails, although the operation was blocked | Ares localises its violation messages, so "blocked by Ares" reads "von Ares blockiert" on a German Java Virtual Machine (JVM) | Assert on locale-stable content, such as the file name or the offending method, rather than on the prose |
| `Could not find de.tum.cit.ase:ares:<version>` | The version does not exist on Maven Central, or a mirror has not synchronised it | Check the coordinate against Maven Central; only released versions resolve |
| `Failed to find premain agent`, or agent-related errors | Agent JAR not found, or wrong classifier | Ensure the dependency uses the `:agent` classifier (Gradle) or the `<classifier>agent</classifier>` artefact item (Maven) |
| **The build succeeds but nothing is woven** | The Ares JAR is on the compile classpath but not on the **aspect path** | Add `aspect "de.tum.cit.ase:ares:..."` (Gradle) or the `<aspectLibraries>` entry (Maven). `ajc` ignores binary aspects that are not on the aspect path. Ares then refuses every test and names a class that lacks the Ares aspects |
| `Ares can check under AspectJ only if its agent prepares ...` | The student code reaches a checked operation through a method reference, `super` or `super(...)`, and the Ares agent is not attached, started too late or could not change the class | Attach the agent with `-javaagent:` to the test run, as in the agent step above. Without the agent, the student has to call the operation directly or in a lambda |
| `The class '...' was loaded before the policy applied, and Ares could not prepare it` | With instrumentation, the student code reaches the tests as a JAR, for example from another Gradle project, and Java loaded the named class together with the test class. Ares cannot check its calls any more | Give the tests the folder with the class files instead of the JAR. If that is not possible, name the class only inside test methods, not as the type of a field or parameter or as a superclass |
| `InaccessibleObjectException` at runtime | Missing `--add-opens` / `--add-exports` flags | Ensure the complete list from the agent step above / the agent step above is present. A partial list fails only once a policy exercises the corresponding advice |
| Coverage reports nothing after adding Ares | A plain `<argLine>` overwrote the property JaCoCo sets | Prefix the Surefire `<argLine>` with `@{argLine}` and declare an empty `<argLine>` property |
| `Could not resolve all files for configuration ':aresAgent'`, or "expected exactly one file" | The configuration is transitive, so it holds more than the agent JAR | Set `transitive = false` on the dedicated configurations, as in the agent-configuration step above |
| `IllegalStateException` saying the project root holds both a Maven and a Gradle build descriptor | The project has both a `pom.xml` and a `build.gradle`, and the no-policy path has no explicitly selected build tool, so it cannot tell which is authoritative. Discovery fails before any enforcement is configured | Remove the descriptor you do not use, or supply a policy that names the configuration explicitly |
| `IllegalStateException` saying the project root holds no `pom.xml`, `build.gradle` or `build.gradle.kts` | The directory the tests run from carries no supported build descriptor | Run from the project root that holds the build descriptor |
| `Ares refuses to run tests while JUnit parallel execution is enabled` on every test | `junit.jupiter.execution.parallel.enabled=true` is set in `junit-platform.properties`, the build file or a system property. Ares keeps one policy for the whole JVM, so a test that ends in parallel could lift it while another test still runs student code | Remove the setting or set it to `false`. Setting the execution mode to `same_thread` is not enough, because Ares refuses whenever this setting reads `true` |
| `cannot find symbol: class PrivilegedExceptionsOnly` when compiling the tests | Ares 2.3.0 removed the `@PrivilegedExceptionsOnly` annotation; the setting lives in the security policy only | Remove the annotation and its import, and set `onlyPrivilegedExceptionsAreReported` and `theFailureMessageForOtherExceptionsIs` under `theFollowingTestBehaviorIsConfigured.regardingTheFailureFeedbackForTheTestCases` (see the security policy manual, section 7.7.3) |
| A refusal by Ares, for example of a command, with `Could not initialize plugin: interface org.mockito.plugins.MockMaker` listed below it as suppressed | With instrumentation, student code is the first to use Mockito in the test run. Mockito then prepares itself in ways the policy does not allow | Create a first mock in a `@BeforeAll` method of the test class, as in [the notes on the presets](policy-cookbook/building-on-presets.md#the-presets) |
| `no sources specified` from the `aspectj-maven-plugin` | Maven only: `src/main/java` holds no source file, for example in a template that starts empty. `ajc` stops before Ares runs | Keep one source file in the template. A `package-info.java` in the supervised package is enough |
| `logback.xml occurs multiple times on the classpath` | The agent JAR and the ordinary Ares JAR each carry one | A warning only; enforcement is unaffected |
| `[Xlint:adviceDidNotMatch]` warnings during compilation | An `_ASPECTJ` build reports each Ares advice that found no matching join point in the woven code | Expected and non-fatal when the exercise performs none of those operations. Their presence shows the weaver processed the Ares aspects, so do not suppress the category |
| The reserved-package check never runs under `gradlew test` | A boundary version 1 snippet hooked `check` alone | Migrate to boundary version 3, which gates every `Test` task too (the Gradle step above) |
| A Gradle file-system watcher (FSEvents) warning at build start | Gradle's native file watching could not start in this environment | A warning only; it does not affect compilation or tests. Pass `--no-watch-fs` to silence it |
| Policy seems to have no effect | Wrong `withinPath`, or one that leaves the student's class out. Ares accepts classes outside the folder it names | Remove `withinPath`. If you need it, see [Classes outside the supervised package](protect-a-java-project/policy-configuration.md#classes-outside-the-supervised-package) |
| `Ares found no compiled classes in <folder>` | The `withinPath` or the supervised package names a folder without compiled classes, while the project has compiled classes elsewhere. Ares refuses rather than pass every static check unchecked | Gradle: `classes/java/main/<package/path>`, Maven: `classes/<package/path>` |
| `The compiled class <class> of the supervised package <package> lies in the output folder <folder>` | A `.class` file lies among the resources of a Gradle project, without source code in the build. Ares does not analyse it, so it refuses rather than let the class run unchecked | Provide the class as source code, or keep a class of your own with the tests. See [Classes outside the supervised package](protect-a-java-project/policy-configuration.md#classes-outside-the-supervised-package) |
| `The compiled class <class> lies outside the supervised package <package>` | The production output holds a class that the policy does not supervise. Ares refuses rather than let it run unchecked | If the class is yours, move it below the supervised package or choose another way from [Classes outside the supervised package](protect-a-java-project/policy-configuration.md#classes-outside-the-supervised-package) |
| `The tests run compiled classes from the folder <folder>, but Ares reads the production classes from <folder>` | The build writes its classes to another folder than the default one. Ares cannot check the classes that run, so it refuses | Maven: remove the setting that moves the output and run `mvn clean test`. Gradle: apply `GradleSourceRoots.gradle` or keep the default folders. See [Keep the output folders](protect-a-java-project/policy-configuration.md#keep-the-output-folders) |
| A hidden test shows only `Hidden test failed.`, with no Ares message | A hidden test hides every failure detail, an Ares policy or configuration error included, so the real message never reaches the feedback | Run the same policy under a public test (`@Public` or `@PublicTest`): it shows the full Ares message, unless the policy's failure-feedback settings (for example `onlyPrivilegedExceptionsAreReported`) replace it, which you then relax while diagnosing. Fix the configuration, then switch the test back to hidden |
| `Ares could not find every policy file of this test run`, often on every test | Ares cannot read a test class, for example because a library it needs is missing. Or a `@Policy` value is no valid path, or leads into a loop of links. Ares could then not protect that policy file from changes. The message does not name the class or file at fault, because the test it belongs to can be hidden | Run each test class alone. The one that still fails is at fault, or its policy lists the one at fault. Correct its `@Policy` value or its test dependencies |

## Symptom table: migrating from Ares 1

| Problem | Cause | Solution |
|---|---|---|
| `The artifact de.tum.cit.ase:ares referenced in aspectj plugin as an aspect library, is not found the project dependencies` | Maven only: you carried `<scope>test</scope>` across from Ares 1 | Change the scope to `provided` (the step named in section 4.2 of this guide) |
| `package de.tum.in.test.api does not exist` | An Ares 1 import survived the rewrite | Search for `de.tum.in.test` across the test sources. Any remaining hit is either a rename (section 5 of this guide) or a security annotation to translate (section 6 of this guide) |
| `cannot find symbol: class WhitelistPath` (and similar) | These annotations do not exist in Ares 2 | Translate them into the policy file, then delete them |
| The build succeeds but every test is refused as not woven | The Ares JAR is on the compile classpath but not on the **aspect path** | Add `aspect "de.tum.cit.ase:ares:..."` (Gradle) or the `<aspectLibraries>` entry (Maven). `ajc` ignores binary aspects that are not on the aspect path. Ares then refuses every test and names a class that lacks the Ares aspects |
| Tests pass, and nothing is restricted, and no error appears | The test carries a plain `@Test` and `@Policy` but no Ares test annotation, so the extension was never registered | Add `@Public`, `@Hidden`, `@PublicTest` or `@HiddenTest` (the step named in section 7 of this guide) |
| `Ares could not verify the compiled test class` | `theFollowingClassesAreTestClasses` names a package instead of exact class names | List every test class by its fully qualified name (the step named in section 6.4 of this guide) |
| A policy is rejected on load | `thisPolicyFileCompliesToThePolicyVersion` is missing or is neither `1` nor `2`, or one of the six lists is absent | All six lists must be present even when empty (the step named in section 6.1 of this guide) |
| A policy loads but the run fails with a supervised-code error | `theSupervisedCodeUsesTheFollowingPackage` is missing or blank. The schema tolerates that, but a **present** policy must name the package, and Ares fails closed rather than guessing it | Set the supervised package (the step named in section 6.1 of this guide) |
| A `timeout` value of `0` is rejected | `timeout` must be strictly positive | Use a positive value, or leave the list empty |
| Policy seems to have no effect | Wrong `withinPath`, or one that leaves the student's class out. Ares accepts classes outside the folder it names | Remove `withinPath`. If you need it, see [Classes outside the supervised package](protect-a-java-project/policy-configuration.md#classes-outside-the-supervised-package) |
| A `@StrictTimeout` was replaced by `regardingTimeouts` and no longer bounds anything | Timeouts are Phobos cases; Ares 2.3.0 generates the Phobos stage but does not yet dispatch it in-process | Restore `@StrictTimeout` (the step named in section 6.2 of this guide) |
| `InaccessibleObjectException` at runtime | An incomplete list of module-access flags | Use the complete list from the step named in section 4.1 of this guide or the step named in section 4.2 of this guide |
| Coverage reports nothing after the migration | A plain `<argLine>` overwrote the property JaCoCo sets | Prefix Surefire's `<argLine>` with `@{argLine}` and declare an empty `<argLine>` property |
| `[Xlint:adviceDidNotMatch]` warnings during compilation | An `_ASPECTJ` build reports each Ares advice that found no matching join point in the woven code | Expected and non-fatal when the exercise performs none of those operations. Their presence shows the weaver processed the Ares aspects, so do not suppress the category |
| The reserved-package check never runs under `gradlew test` | The snippet hooks `check` alone | Use boundary version 3, which gates every `Test` task too (the step named in section 8.1 of this guide) |
| The project root holds both a Maven and a Gradle build descriptor | The project has both a `pom.xml` and a `build.gradle`, and no policy names the build tool | Remove the descriptor you do not use, or supply a policy that names the configuration explicitly |

## The build succeeds but nothing is enforced

Missing agent attachment, a `@Policy` that never applied, or a reserved-package check that was
never hooked onto the test task.

## A permitted operation is rejected

Path normalisation, an allow-list entry that names a directory where a file was meant, or a call
that reaches the forbidden operation through a library rather than directly.

## A forbidden operation is not rejected

The most serious case. Which of the four analysis and weaving combinations was active,
and whether the supervised package was shadowed.

## The agent does not attach

`--add-opens` requirements, `useSystemClassLoader`, and the Surefire `argLine` trap: a plain
`<argLine>` replaces what other plugins contributed, silently dropping the JaCoCo agent.

## Gradle runs the tests but not the boundary check

`check.dependsOn test` and not the reverse, so a hook on `check` never runs for `gradlew test`.

## The policy file is rejected

Version gate, unknown fields, and values the enforcement layers cannot honour.

## Many tests fail after one test timed out

Java cannot stop code that ignores its interruption, such as an endless loop. This holds in Postcompile, and in Precompile when the policy sets
`regardingTheStrictTimeoutForTheTestCases`. When such code still
runs after its time limit and a grace period of 50 ms, Ares gives up the test run. The same happens
when a thread the test started still works, or waits to run a task later:

- The test itself fails with its timeout.
- Every later test fails with "This test did not run, because the code of the earlier test … did not
  stop after its timeout." The message leaves the name out when the earlier test is hidden, or when
  Ares was only reading a failure.
- The code left behind loses every permission its policy gave. Without an active policy, it keeps
  what it had.
- Ares asks the test JVM to end after ten seconds, with exit code 124.

In Precompile, two things differ. When JUnit runs tests at the same time, Ares looks only at the
thread that ran the test, not at threads it left. And a printing stream the student's code stored in
a variable before the timeout can still write to the build log during these ten seconds.

An open `java.net.http.HttpClient` counts as working, even if the test never used it. With JUnit's
own `@Timeout` on the same test, Ares can end the run although the test stopped.

The common pool, which runs parallel streams and most `CompletableFuture` tasks, counts as long as it
works. Ares cannot tell whose task that is. If an earlier test left a task there, a later test that
stops at its timeout still ends the run. Let each test wait for the tasks it started.

A virtual thread the test started counts too, even while it waits. Ares lists virtual threads with
the help of its agent, so keep the agent in the build, and do not set `jdk.trackAllThreads` to
`false`. Otherwise Ares misses a virtual thread that waits without a time limit, and it can then go
on during later tests. Ares does not notice a virtual thread that waits with only code of Java
itself, such as `Thread.startVirtualThread(latch::await)`. An older virtual thread, from an earlier
test or a `@BeforeAll` method, counts while it works. A later test that stops at its timeout then
still ends the run. Let the code that starts virtual threads wait for them.

If a test leaves many threads that are still ending, 50 ms can be too short. A policy of version 2 can
set a longer time with `theGracePeriodIs`, next to `theStrictTimeoutIs` in
`regardingTheStrictTimeoutForTheTestCases`.

Results from before the timeout stay. Fix the endless code first, or shut down the executor the code
left open. The later tests then run again.

A correct submission can reach a short limit in Precompile with instrumentation. The first test that
uses a student class waits while Ares prepares that class, which can take several seconds for
many classes. Set a longer limit there. In Postcompile, Ares prepares the student classes before the
first test, so this time does not count.

Ares guards `@BeforeAll` methods and the constructors of enclosing classes only when its annotations
are on the class. With the annotations on the methods alone, Ares misses a thread such a constructor
started. A `@BeforeAll` method still runs in a later class, Ares refuses what it does, and that class
shows the message about the refused action instead.

The static initialiser of a test class with an active `@Policy`, the argument source of a
parameterised test and each step of reading a `@TestFactory` get the same limit. JUnit reads an
argument source on its own thread and works itself in between, so Ares allows five seconds more there.
It interrupts a source that takes longer, and only its test fails.
The report can then show the interruption first and the timeout below it, as an added failure.
If the source ignores that, JUnit cannot go on. Ares then ends the test JVM and names the test in the
build log, unless the test is hidden or the source belongs to a class. The build tool can then lack
the results of that test class.

With such a limit, each step of reading a `@TestFactory` runs on a new thread. A plain `ThreadLocal`
does not carry over between two elements of the stream.

A shutdown hook has the same ten seconds in every run, after a normal end too.

Ares sets no limit for an argument converter, a parameter resolver or a callback of another
extension. An argument source that gives one argument after another without end has none either,
since each step of it is quick. A static initialiser has none when only a method carries `@StrictTimeout`,
or when JUnit initialises the class before Ares sees it. JUnit does so for a static
`@RegisterExtension` field, and for a static `@TempDir` field when the Ares annotations are on the
methods only. Put `@StrictTimeout`, `@Policy` and `@Public` on the class and avoid such fields.

A test without `@StrictTimeout` has no time limit. Give the build a limit of its own as well, such
as `forkedProcessTimeoutInSeconds` in Maven Surefire or `timeout` of Gradle's `test` task. It is the
last resort when the whole JVM hangs.

## Every Precompile test fails with the same refusal

A generated architecture check refused the student's code. Ares then runs none of it, and every test
fails with "Ares runs no test of this exercise, because the generated check …" and the reason. A
hidden test shows only that a hidden test failed. A test with `@Disabled` stays skipped, but a test
that another condition skips fails too.

Some tests cannot fail one by one. JUnit then shows one failure for the whole group. This concerns
the tests of a class with one shared instance (`@TestInstance(Lifecycle.PER_CLASS)`), and
the runs of a parameterised or repeated test.

Sometimes Ares cannot stop each test, so the whole run stops with the reason:

- A second test engine is on the test class path.
- The generator did not write `GeneratedTestGate`.
- The build switches off JUnit's automatic loading of extensions.
- JUnit runs code of your tests before Ares can stop a test. One cause is `@ExtendWith` or
  `@RegisterExtension` with an extension that is not part of JUnit, for example the one of Mockito.
  Other causes are `@EnabledIf`, `@DisabledIf`, a static field with `@TempDir` or `@AutoClose`, and a
  display name generator or an order of your own.
- The build runs tests that lie in a library.
- The build file does not name the JUnit version, and the tests run with JUnit 5.13 or newer. Name the
  version there and generate the files again.

## Timeouts do not fire

Policy resource limits are generated but not dispatched in Postcompile. `@StrictTimeout` is the
mechanism that applies there.

## The run stops because the submission contains a settings file

A file in `src/main/resources` can make JUnit, ArchUnit, Logback or Mockito create a class the
student wrote before Ares supervises anything. Ares therefore refuses a compiled submission that
holds a file below `META-INF/services` or `mockito-extensions`, or a root `archunit.properties`,
`archunit_ignore_patterns.txt`, `junit-platform.properties`, Logback file or `jacoco-agent.properties`,
and a `module-info.class`, whose `provides` lines can do the same. The message names the file. An
exercise that needs such a file keeps it in `src/test/resources`, which belongs to the
instructor. The build boundary rejects the same files before the tests start.

In Postcompile, Ares runs this check when JUnit opens the test run. A Precompile exercise has no such
check, so there only version 3 of the build boundary refuses these files. The check at the start of
the run is too late for a JUnit listener named in
a service file, which JUnit creates even earlier, and for an annotation processor, which the
compiler runs. Only the build boundary stops these: under Maven it rejects the files
before the compiler starts, and under both build tools before the first test.

Under both build tools the build stops with
`Ares reserved-package validation 3 rejected student output:`, followed by the files. Gradle
names them relative to the output folder, Maven with their full path. The boundary further refuses any file in the folder of a package
Ares reserves for itself. When an older boundary lets the build pass, Ares refuses a Postcompile run at its
start with a message that names the file and its folder. That check looks only in the default
output folders `target/classes`, `build/classes/java/main` and `build/resources/main`, below the
folder the tests run in, and not in an output folder the build was told to use instead. It refuses
the run as well when one of these folders exists but Ares cannot read it, with a message that names
the folder.

## The build reports a crashed test JVM after a timeout

`@StrictTimeout` first interrupts student code that runs too long. Some code ignores the
interruption, such as a loop that never calls a blocking method. Java offers no safe way to stop
such code, so Ares ends the test JVM, and Maven or Gradle reports a crashed fork. The results come
first, see
[Many tests fail after one test timed out](#many-tests-fail-after-one-test-timed-out).

## Notes

- Before filing a bug, record which of the four combinations you ran. A failure that appears in
  only one of them is a different problem from one that appears in all four.

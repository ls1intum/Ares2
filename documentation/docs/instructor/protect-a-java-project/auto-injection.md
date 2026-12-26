---
title: "Auto-Injection"
sidebar_position: 10
description: "How the Ares build plugins supervise every JUnit Jupiter test without Ares annotations, the settings they read, and the readiness line they print."
---

:::tip[Simple Story]
Before, the head teacher wrote a note beside each question, and the teacher took the rule sheet
only to the questions with such a note. A question without a note had no rule sheet at all.

Now the school's office hands the teacher the rule sheet at the start, and the teacher takes it to
every question, with a note or without. If the office cannot find the rule sheet, the question
fails rather than going ahead without it. When the head teacher says the examination needs no
rule sheet, the school works as if it never had one.

[Who is who](/instructor/who-is-who)
:::

Auto-injection is what the Ares build plugins switch on. Once you apply the plugin, every JUnit
Jupiter test in the exercise runs under Ares, whether or not it carries `@PublicTest`,
`@HiddenTest` or another Ares annotation. This page describes what the plugins pass to the tests
and what Ares does with it. It applies to Gradle and to Maven alike.

## What Ares supervises

Ares supervises every kind of Jupiter test: `@Test`, `@ParameterizedTest`, `@RepeatedTest`,
`@TestTemplate`, `@TestFactory` with the dynamic tests it returns, and the tests in `@Nested`
classes. It supervises the constructor of the test class and its `@BeforeAll`, `@BeforeEach`,
`@AfterEach` and `@AfterAll` methods too.

Ares prepares a test that still carries an Ares annotation once, through its annotation, not twice.
`@StrictTimeout`, `@MirrorOutput` and `@WithIOManager` keep working on a test without any other
Ares annotation. A test without an annotation counts as public.

Ares can supervise only JUnit Jupiter tests. While the plugin is active, Ares stops a run before
any test runs when another test engine, such as the JUnit 4 vintage engine, has found a test. An
engine that found no test is harmless, so a vintage engine that Surefire adds by itself does not
stop the run. The ArchUnit engine, which comes with Ares and only reads compiled classes, is
allowed.

## Settings

The plugin reads four settings from the build file: from `build.gradle` for Gradle, and from
`<properties>` in `pom.xml` for Maven.

| Setting | Default | Meaning |
|---|---|---|
| `ares.is-enabled-for-this-exercise` | `true` | `false` switches every part of Ares off, annotated tests included |
| `ares.the-standard-policy-for-this-exercise-is` | not set | Path of the exercise's policy, relative to the project folder. Not set means Ares's built-in, most restrictive policy |
| `ares.instrumentation.agent-is-enabled-in-this-exercise` | `true` | `false` attaches no instrumentation agent |
| `ares.aspectj.weaver-is-enabled-in-this-exercise` | `true` | `false` weaves no AspectJ aspects |

A value Ares cannot read, such as `flase`, stops the tests with a message naming the setting. A
policy that needs a backend you switched off fails each of its tests and names the setting to
change.

The plugin passes every setting to the tests itself, defaults included. Ares refuses a run in
which a `junit-platform.properties` file on the test class path names any key starting with
`ares.`, because a file shipped with the tested code could otherwise change a setting.

## Which policy a test runs under

Ares takes the first of these that applies:

1. `@Policy` on the test method;
2. `@Policy` on the test class or a class around it;
3. `ares.the-standard-policy-for-this-exercise-is`;
4. Ares's built-in, most restrictive policy.

Relative paths in `@Policy` and in the setting both start from the project folder.
`@Policy(activated = false)` still switches Ares off for that test.

## Test classes the policy does not list

A class compiled into the test output folder (`target/test-classes` for Maven,
`build/classes/java/test` for Gradle) counts as one of your test classes even when
`theFollowingClassesAreTestClasses` does not list it. This rests on the tested code never being
able to add files to the test sources. A class from the main output folder never counts, whatever
its name or package.

## Switching Ares off

When Artemis switches Ares off for an exercise, it removes the plugin and its settings, so the
exercise behaves as if it never had Ares. Tests that still use Ares annotations then no longer
compile, so remove those annotations first.

While the plugin stays, `ares.is-enabled-for-this-exercise = false` has the same effect at run
time: Ares supervises no test, annotated ones included.

## The readiness line

The plugin and Ares each print a line into the build log that says whether Ares started.
Every line starts with `[Ares] readiness v1`, then a status, then fields in a fixed order:

```text
[Ares] readiness v1 CONFIGURED buildTool=GRADLE aresVersion=2.3.0
[Ares] readiness v1 DISABLED buildTool=MAVEN aresVersion=2.3.0
[Ares] readiness v1 INITIALIZED policy=default sha256=- configuration=JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ aresVersion=2.3.0
[Ares] readiness v1 FAILED code=POLICY_UNREADABLE aresVersion=2.3.0 message=The following policy file path does not exist: /exercise/test/Policy.yaml
```

| Status | Printed by | Meaning |
|---|---|---|
| `CONFIGURED` | the plugin, when a test task starts | Ares is set up, but no test has confirmed it yet |
| `DISABLED` | the plugin, when a test task starts | `ares.is-enabled-for-this-exercise` is `false` |
| `INITIALIZED` | Ares, before it arms the checks of a test | Ares read the policy and its checks can start; printed once per policy and test run |
| `FAILED` | Ares, when preparing a test failed | `code` is `POLICY_UNREADABLE` or `BACKEND_UNAVAILABLE`, and `message` is the reason |

`policy` is the policy file relative to the project folder, or `default` for Ares's built-in
policy, which has no `sha256` (`-`). `configuration` names the build tool and the two modes the
policy runs. Ares writes a percent sign in a value as `%25`, a space as `%20`, a tab as `%09`, a
carriage return as `%0D` and a line feed as `%0A`. `message` is the one field that is not
encoded: its line breaks become spaces, and it always comes last.

Read the lines this way: any `FAILED` line means Ares was not ready, and no `INITIALIZED` or
`FAILED` line means it is not confirmed. Each test process prints its own lines, so a build with
several test processes or test tasks prints several.

Gradle shows what tests print only when `testLogging.showStandardStreams` is on. When it is off,
the plugin passes the Ares lines on to the build log itself, so they appear exactly once either
way.

In precompile only the plugin's `CONFIGURED` line appears, because the part of Ares that prints
the other lines does not run there. A precompile build therefore reads as set up, not confirmed.

The tested code can print a line that looks like `INITIALIZED`, but it cannot remove a real
`FAILED` line. The line holds nothing that helps an attack, and students can see it wherever they
can see the build log.

## A side effect to know about

The plugin turns on JUnit's automatic extension registration, which is how Ares joins every test.
JUnit then loads any other library on the test class path that registers a JUnit extension the same
way as well.

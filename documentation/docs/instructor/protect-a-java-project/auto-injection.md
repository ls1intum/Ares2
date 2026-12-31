---
title: "Auto-Injection"
sidebar_position: 10
description: "How the Ares build plugin supervises every JUnit Jupiter test without Ares annotations, the settings they read, and the readiness line they print."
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

Auto-injection is what the Ares build plugin switches on. Once you apply the plugin, every JUnit
Jupiter test in the exercise runs under Ares, whether or not it carries `@PublicTest`,
`@HiddenTest` or another Ares annotation. This page describes what the plugin passes to the tests
and what Ares does with it, whatever build tool it plugs into. The page of your build tool under
[Postcompile](precompile-or-postcompile.md) shows how to apply the plugin and where its settings go.

## How Ares joins a test

The plugin marks every test class while the build compiles it. AspectJ adds a small interface,
`AresInjectedTest`, to the compiled class, and that interface tells JUnit to start Ares for its
tests. Your source files stay as they are. The mark only starts Ares. What Ares then blocks, and
whether AspectJ or the instrumentation agent does the blocking, is still the policy's choice.

The mark stays in a compiled class until the build compiles that class again. When your
integrated development environment (IDE) runs a marked test without the plugin's settings, Ares
supervises it like a test with `@PublicTest`.
After you remove the plugin from the build file, run a clean build once.

## What Ares supervises

Ares supervises every kind of Jupiter test: `@Test`, `@ParameterizedTest`, `@RepeatedTest`,
`@TestTemplate`, `@TestFactory` with the dynamic tests it returns, and the tests in `@Nested`
classes. It supervises the constructor of the test class and its `@BeforeEach` and `@AfterEach`
methods too. Ares supervises its `@BeforeAll` and `@AfterAll` methods when a policy covers the
whole class. That is a `@Policy` on the class or the standard policy. Without either, it is the
built-in policy, as long as one test of the class has no `@Policy` of its own. A class under
`@TestInstance(Lifecycle.PER_CLASS)` builds its one test object along with those methods, so its
constructor follows the same rule. When every test carries its own `@Policy` and there is neither
a class policy nor the standard policy, nothing supervises that constructor or those methods.
Give such a class a `@Policy` of its own when they call the student's code.

Ares prepares a test that still carries an Ares annotation once, through its annotation, not twice.
`@StrictTimeout`, `@MirrorOutput` and `@WithIOManager` keep working on a test without any other
Ares annotation. A test without an annotation counts as public.

Ares can supervise only JUnit Jupiter tests. While the plugin is active, Ares stops a run before
any test runs when another test engine has found a test. Such an engine is the JUnit 4 vintage
engine or the ArchUnit engine, and its tests could call the student's code unsupervised. An engine
that found no test is harmless. A vintage engine that the build tool adds by itself does not stop
the run, and neither does the ArchUnit engine Ares brings along. Write architecture checks as Jupiter tests that
call ArchUnit instead of as `@ArchTest` fields.

Two more things stop the run before any test, each with a message that names the class:

- **A test class without the mark.** The build marks only what it compiles, so a ready-made test
  class from a JAR has no mark. Put its source into the tests of the exercise.
- **A part of Ares that runs twice.** This happens when a test registers an Ares extension in
  a `@RegisterExtension` field, or registers a subclass of one. Remove that registration, since the
  plugin already provides it. Naming an Ares extension itself in `@ExtendWith` is fine, because
  JUnit runs it once. Where a field's declared type hides the Ares extension, Ares refuses only the
  tests of that class, when they start.

The tests fail when the student's code holds a class named like one of your test classes, or
like a class declared inside one. Ares exempts a test class from the checks by its name, so the
student's copy shares that exemption. The message names the class and where the copy lies.

Ares starts before the extensions a test class registers itself. There is one exception: an
extension that the class inherits from a base class or interface in a JAR starts before Ares.
Ares does not watch what such an extension does before Ares has started.

## Settings

The plugin reads four settings from the build file. The page of your build tool shows where they
go.

| Setting | Default | Meaning |
|---|---|---|
| `ares.is-enabled-for-this-exercise` | `true` | `false` switches every part of Ares off, annotated tests included |
| `ares.the-standard-policy-for-this-exercise-is` | not set | Path of the exercise's policy, relative to the project folder. Not set means Ares's built-in, most restrictive policy |
| `ares.instrumentation.agent-is-enabled-in-this-exercise` | `true` | `false` attaches no instrumentation agent |
| `ares.aspectj.weaver-is-enabled-in-this-exercise` | `true` | `false` weaves no AspectJ aspects into the student's code. The plugin still marks the test classes |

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

A class compiled into the build tool's test output folder counts as one of your test classes even
when
`theFollowingClassesAreTestClasses` does not list it. This rests on the tested code never being
able to add files to the test sources. A class from the main output folder never counts, whatever
its name or package.

## Switching Ares off

When Artemis switches Ares off for an exercise, it removes the plugin and its settings, so the
exercise behaves as if it never had Ares. Tests that still use Ares annotations then no longer
compile, so remove those annotations first.

While the plugin stays, `ares.is-enabled-for-this-exercise = false` has the same effect at run
time: Ares supervises no test, annotated ones included. It holds back no hidden test before its
deadline, hides no output itself and does not refuse JUnit's parallel execution. A test that
registers the console tester itself, through an Ares annotation or
`@ExtendWith(JupiterIOExtension.class)`, still gets its `IOTester` parameter, unless its
`@WithIOManager` names a manager that offers no tester, such as `WithIOManager.None`. That tester still
captures what the test prints. Ares's built-in console tester shows it on the console only under
`@MirrorOutput`, while a manager of your own decides that itself. Only one test at a time can hold it, so run such tests one after the other. A plain test that relied on
the plugin for it does not get one, so register `JupiterIOExtension` on such a test before
switching Ares off this way.

## The readiness line

The plugin and Ares each print a line into the build log that says whether Ares started.
Every line starts with `[Ares] readiness v1`, then a status, then fields in a fixed order:

```text
[Ares] readiness v1 CONFIGURED buildTool=BUILD_TOOL aresVersion=2.3.0
[Ares] readiness v1 DISABLED buildTool=BUILD_TOOL aresVersion=2.3.0
[Ares] readiness v1 INITIALIZED policy=default sha256=- configuration=JAVA_USING_BUILD_TOOL_ARCHUNIT_AND_ASPECTJ aresVersion=2.3.0
[Ares] readiness v1 FAILED code=POLICY_UNREADABLE aresVersion=2.3.0 message=The following policy file path does not exist: /exercise/test/Policy.yaml
```

| Status | Printed by | Meaning |
|---|---|---|
| `CONFIGURED` | the plugin, when a test task starts | Ares is set up, but no test has confirmed it yet |
| `DISABLED` | the plugin, when a test task starts | `ares.is-enabled-for-this-exercise` is `false` |
| `INITIALIZED` | Ares, before it arms the checks of a test | Ares read the policy and its checks can start; printed once per policy and test run |
| `FAILED` | Ares, when preparing a test failed | `code` is `POLICY_UNREADABLE` or `BACKEND_UNAVAILABLE`, and `message` is the reason |

`BUILD_TOOL` stands for the name of your build tool in capitals. `policy` is the policy file
relative to the project folder, or `default` for Ares's built-in
policy, which has no `sha256` (`-`). `configuration` names the build tool and the two modes the
policy runs. Ares writes a percent sign in a value as `%25`, a space as `%20`, a tab as `%09`, a
carriage return as `%0D` and a line feed as `%0A`. `message` is the one field that is not
encoded: its line breaks become spaces, and it always comes last.

Read the lines this way: any `FAILED` line means Ares was not ready for at least one test, and no
`INITIALIZED` or `FAILED` line means it is not confirmed. Each test process prints its own lines, so a build with
several test processes or test tasks prints several.

In precompile only the plugin's `CONFIGURED` line appears, because the part of Ares that prints
the other lines does not run there. A precompile build therefore reads as set up, not confirmed.

The tested code can print a line that looks like either status, but it cannot remove a real
`FAILED` line. Neither line alone is therefore proof: an `INITIALIZED` line is a sign that Ares
started, not that it checked the tested code, and a `FAILED` line is a sign that preparing a test
failed. Treat a `FAILED` line as real all the same, since a false one can only make a run look
worse. The line holds nothing that
helps an attack, and students can see it wherever they can see the build log.

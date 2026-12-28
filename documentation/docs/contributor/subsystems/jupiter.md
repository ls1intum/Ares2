---
title: "Jupiter"
sidebar_position: 2
description: "The JUnit Jupiter integration subsystem."
---

:::tip[Simple Story]
This part tells the teacher how to run each question. Before each question, it has the teacher
pick up the rule sheet, and afterwards put it away. It holds the stopwatch and listens to
pupils who answer out loud.

It decides whether the teacher says straight away if an answer was right, or only after the
whole examination. Before the examination is over, the teacher does not even ask a question
whose answer they keep back, so it leaves no trace. Only in a practice round before a set day do
they ask it early.

The trap: the rule sheet counts only for a question marked one of those two ways. A question
with neither mark runs with nobody clearing the desks or watching, even with a rule sheet
attached.

[Who is who](/instructor/who-is-who)
:::

## What it does

This is the primary test-framework binding. It is the package that defines the annotations an
exercise author writes, and it hooks into the JUnit Jupiter lifecycle so that Ares
gets a say before, around and after every test.

## What is in it

| Class | Purpose |
| --- | --- |
| `@Public` / `@Hidden` | Marks whether a test is public or hidden; a hidden test waits until its deadline, unless its early-run date has not passed yet, and then reports only a fixed failure text |
| `@PublicTest` / `@HiddenTest` | The same, combined with JUnit's own `@Test` |
| `JupiterAresTest` | Internal meta-annotation that registers all four extensions at once |
| `JupiterSecurityExtension` | Reads the `@Policy` configuration and applies the sandbox around each test and around the constructor and setup and teardown methods, resetting it afterwards. A phase that runs before any method policy is known needs a class `@Policy`. Within one test, a later phase arms the test cases of an earlier phase again without analysing them anew. The invocations of a parameterised or repeated test and the dynamic tests of a factory do the same with those of the test method they belong to. Both happen only while their analysis passed and nothing they were made from has changed. Ares keeps the first read of its lists of forbidden methods, so a later phase checks the same lists as a fresh analysis. One window remains in T. J. Watson Libraries for Analysis (WALA) mode. Ares keeps what it imported from a class file outside a JAR that the student code depends on. Other code can change ArchUnit's configuration or its `archunit.*` system properties during that import. The kept import can then hold classes that configuration read. The checks Ares always runs forbid the supervised code to set system properties or to use reflection. It can change ArchUnit's configuration only if the policy permits importing ArchUnit's packages |
| `JupiterTestGuard` | Applies the deadline check, removes hidden output and failure details, and tells of refusals a public test or its tested code caught |
| `JupiterIOExtension` | Redirects `System.in`, `System.out` and `System.err` |
| `JupiterStrictTimeoutExtension` | Enforces `@StrictTimeout` |
| `PlainTestsOfTheRun` | A listener JUnit loads itself. The end of an Ares test keeps older threads refused, so it lifts the checks while a test or class without an Ares annotation runs. Threads left over from a supervised phase stay checked. The test plan decides what is around a test, since a nested class can be inherited |
| `JupiterLocaleExtension` | Applies `@UseLocale` around a class |
| `JupiterContext` | Adapts JUnit's `ExtensionContext` to the Ares `TestContext` |
| `UnifiedInvocationInterceptor` | Collapses JUnit's many `InvocationInterceptor` callbacks into one generic method |

An Ares test annotation is what registers these extensions: `@PublicTest` and `@HiddenTest`, or
`@Public` and `@Hidden` combined with JUnit's `@Test`, all carry `JupiterAresTest`. `@Policy` only
selects and configures the policy, so a plain JUnit `@Test` that carries a `@Policy` but no Ares test
annotation runs unsupervised.

## Why it is shaped this way

`JupiterContext` is an adapter. It exists so that the logic behind the guards and the sandbox
is written against the framework-agnostic `TestContext` rather than against JUnit, which keeps that logic independent of the test framework.

The deadline check runs in the guard **before** the test body executes. Before that deadline,
Ares skips the body and shows the scheduling message, which names the deadline. The one exception
is the early run: while the nearest early-run date has not passed yet, the hidden test runs. That
date is the method's `@ActivateHiddenBefore`, else the nearest class's, else the policy's
`theHiddenTestsAreRunBefore`, so a method date that has passed holds the test back even while a
later policy date has not. After the
deadline, a hidden failure keeps its grading status, but Ares replaces its failure with the fixed
text `Hidden test failed.` and withholds its reason, stack and console output. This covers failures that reach Ares. A failure in a callback of an instructor's own JUnit extension goes to JUnit directly and keeps its text. Class-level `@BeforeAll` and `@AfterAll` reach Ares only when the class carries `@Public` or `@Hidden`. JUnit applies an extension declared on a method to that method alone.

Sometimes JUnit constructs a test and runs setup before Ares checks its method deadline. Ares hides
output from these phases. A failure in either phase produces the same fixed hidden failure instead
of the scheduling message; Ares still skips the test body. No test of a class can run yet when each one is hidden and its
schedule holds it back. The guard then skips the class's `@BeforeAll` and `@AfterAll` and builds no
shared instance. One public test, or one hidden test that can run, lets them all run.
The guard does not count a test marked `@Disabled`, but it does count one that JUnit leaves out
by selection or by another condition. The guard reads the time once per top-level test class, at
the first step it sees, and decides every phase and test of that class and its `@Nested` classes by
that time.

## Further reading

- [Package Overview](./package-overview.md) — every package in one place
- [JUnit Jupiter](/contributor/technologies/junit-jupiter) — the framework itself

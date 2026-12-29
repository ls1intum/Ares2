---
title: "Thread system access"
sidebar_position: 6
description: "How thread creation is enforced, and why Object monitor methods need call-site rewriting."
---

:::tip[Simple Story]
A pupil can be allowed side jobs: one kind, and only so many of them. The rule sheet always
sets that number, because without one a pupil could start side jobs until the whole school
stops.

A few moves of a side job can only be caught at the pupil's own desk. The teacher starts
watching for those last, once the whole rule sheet is in place, and only between the privacy
screens. A permitted aid that makes such a move for the pupil goes unseen.

[Who is who](/instructor/who-is-who)
:::

For the fields an exercise author writes, see
[Thread system access](/instructor/policy-reference/thread-system-access) in the instructor guide. This page is
about how the domain is enforced.

## Model

`ThreadPermission`, carrying the number of threads permitted and the class permitted to create
them.

## Validation and normalisation

The count is bounded; a policy that permits threads without a bound lets a runaway
submission exhaust the runner rather than failing its own test.

## What it generates

Architecture and aspect-oriented programming (AOP) test cases.

## Static enforcement

Matched against `thread-manipulation-methods.txt`.

## Runtime enforcement

`JavaInstrumentationAdviceThreadSystemToolbox`. `Object`'s final monitor methods cannot be
intercepted at the callee, so they need application call-site rewriting. `Thread.start()` and
the methods of an archive that a student class can override need it as well.

Java can load a student class together with the test class, for example as the type of a field,
and JUnit does that before Ares reads any policy. `CallSiteTransformer` therefore rewrites these
calls from the start of the Java Virtual Machine (JVM) on, in every class that comes from a
folder. The rewritten calls check nothing until a policy applies.

A class from a JAR is rewritten only once its package is known to be the student's.
`JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage` names that package **last** in
`JavaExecuter.executeTestCases`. It refuses the policy if a class of the package that holds such
a call was loaded without being rewritten, because the JVM cannot change it any more.

| Student classes come from | Loaded with the test class | First used inside a test |
| --- | --- | --- |
| A folder, such as `build/classes` or `target/classes` | Checked | Checked |
| A JAR | Refused if the class holds such a call | Checked |

## Where the code lives

- `policy/policySubComponents/ThreadPermission.java`
- `aop/java/instrumentation/advice/JavaInstrumentationAdviceThreadSystemToolbox.java`
- `aop/java/instrumentation/JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage`
- `aop/java/instrumentation/CallSiteTransformer.java`

## Known gaps

The call-site rewriting leaves the classes of a library JAR alone, so monitor operations reached
through a permitted library are not rewritten.

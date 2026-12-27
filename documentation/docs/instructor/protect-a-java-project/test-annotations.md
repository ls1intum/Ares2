---
title: "Test Annotations"
sidebar_position: 4
description: "The @Public, @Hidden, @PublicTest, @HiddenTest and @Deadline annotations."
---

:::tip[Simple Story]
For each question, the head teacher decides when the teacher says whether the answer was right:
at once, or only after the whole examination. For the second kind, the head teacher has to write
down when the examination is over. The teacher does not guess.

The choice does more than that. A question for which the head teacher made neither choice gets
no desk clearing and no watching, even when a rule sheet lies beside it.

[Who is who](/instructor/who-is-who)
:::

## What puts a test under supervision

An Ares test annotation is what does it. `@Public`, `@Hidden`, `@PublicTest` and `@HiddenTest`
carry the JUnit extensions that load the policy, arm the runtime interception and apply the
deadline. A plain JUnit `@Test` carries none of them.

:::danger[`@Policy` activates nothing on its own]
`@Policy` selects **which** policy applies. It registers no extension, so a method annotated
with a plain `@Test` and a `@Policy` runs completely unsupervised, and nothing reports it: the
test passes and every resource domain stays open. Dropping an `@Public` while editing a test
class therefore loses all enforcement without an error, which is the failure mode this page
exists to prevent.
:::

The security policy can list tests as hidden or public, under
[`regardingTheVisibilityAndScheduleOfTheTestCases`](/contributor/subsystems/policy/security-policy-manual#774-visibility-and-schedule).
Every test a list names still needs one of these annotations, on the method or on its class.
That annotation always wins over the list, and an entry naming a test without one fails every
test. A precompile exercise cannot use this category yet: generating one from a policy that
sets it stops with an error.

## Combined annotations

Besides using `@Public` and `@Hidden` together with JUnit's `@Test`, Ares 2 provides two
combined annotations, `@PublicTest` and `@HiddenTest`. These include the JUnit `@Test`
annotation internally and therefore offer a shorter, method-level notation. `@PublicTest`
corresponds to using `@Public` and `@Test` together, and the same applies to `@HiddenTest`.

```java
import static org.junit.jupiter.api.Assertions.*;

// IMPORTANT: use the Ares 2 package de.tum.cit.ase.ares.api.jupiter
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;

// This example will not work just like that, see below why
public class PenguinTest {

    @PublicTest
    void testPenguinPublic() {
        Penguin pingu = new Penguin("Julian");
        assertEquals("Julian", pingu.getName(), "getName() does not return the name supplied to the constructor");
    }

    @HiddenTest
    void testPenguinHidden() {
        assertThrows(NullPointerException.class, () -> new Penguin(null));
    }
}
```

The combined annotations are functionally equivalent, and can be used where a more concise
syntax is preferred.

:::warning[Shared setup needs an annotation on the class]
JUnit applies an extension that a method annotation brings to that method alone. In a class whose
tests carry only `@PublicTest` or `@HiddenTest`, Ares therefore never sees the class's `@BeforeAll`,
`@AfterAll` or a constructor shared under `@TestInstance(PER_CLASS)`. They run before the deadline,
their console output and failure text are shown, and Ares checks the policy's lists for each test
rather than once for the class. The same holds for the method that supplies the arguments of a
`@ParameterizedClass`. Put `@Public` or `@Hidden` on every class that has hidden tests and
such shared phases or arguments.
:::

## Deadlines

Hidden tests require a deadline. If a test method is marked `@Hidden` (or `@HiddenTest`), no
`@Deadline` on the method or on its class gives one, and the policy has no
`regardingTheVisibilityAndScheduleOfTheTestCases` section, JUnit reports:

```text
java.lang.SecurityException: Ares Security Error (Reason: Ares-Code; Stage: Creation): Cannot find a deadline for the hidden test testPenguinHidden().
```

A policy that has that section must set `theDeadlineIs` to a date Ares can read. If the section
leaves it out or gives a date Ares cannot read, Ares refuses the policy itself, and the message above
does not appear. A public test then reports an error naming `theDeadlineIs`. A hidden test reports
only `Hidden test failed.`, because Ares never shows why a hidden test failed when the failure comes
from Ares. Run a public test that uses the same policy to see which field is wrong.

Tell Ares 2 the deadline with another annotation:

```java
// Format must be ISO_LOCAL_DATE(T| )ISO_LOCAL_TIME( ZONE_ID)?
@Deadline("2099-06-09 03:14 Europe/Berlin")
public class PenguinTest {
    // ...
}
```

Like most Ares 2 annotations, `@Deadline` can be placed on the test method too (and on
nested classes). When several are present, the one closest to the test method wins. An annotation on
an outer class covers its nested classes.

The security policy can set one deadline for the whole exercise instead, under
[`regardingTheVisibilityAndScheduleOfTheTestCases`](/contributor/subsystems/policy/security-policy-manual#774-visibility-and-schedule). A `@Deadline` on a class or method still wins over it.

That is enough to make the example work. Try varying the deadline: if the given
`LocalDateTime` lies in the past, the test method is executed and, together with the student
code shown in [Setup](setup.md), passes. If the deadline has not passed, as in the example above, the test does not
pass either. It fails with

```text
java.lang.SecurityException: Ares Security Error (Reason: Ares-Code; Stage: Execution): Hidden tests will be executed after 2099-06-09 03:14:00 Europe/Berlin (UTC+02:00).
```

and the test was not executed, because the deadline is always checked before any hidden test
method runs.

After the deadline, a failing hidden test shows only `Hidden test failed.` and none of the console
output its own phases print. This holds for every failure that passes through Ares. A JUnit
extension of your own, added with `@ExtendWith`, is not one of them. If it fails before a hidden
test, its own failure text stays visible, so let it fail without any detail the students must not
see. The same applies to a method that supplies the arguments of a parameterised test. Ares hides
what it prints, but not the text of its failure. Ares replaces `System.out` and `System.err` while each of these phases
runs. Code that kept the stream from earlier, for example in a static field set during a public
test, or a thread that keeps running after the phase, can still print to the build log.

:::warning[Always specify the time zone]
The annotation parser permits leaving the time zone unspecified, but doing so risks running
the tests at the wrong time when the build agent's time zone differs from the one on your own
machine, or from the one you assume. Ares 2 warns in the logs when it runs tests whose time
zone was not set.
:::

## Related options

- [`@ActivateHiddenBefore`](further-options.md#testing-the-exercise-before-release) — run hidden
  tests while authoring the exercise
- [`@ExtendedDeadline`](further-options.md#extending-a-deadline-and-disability-compensation) —
  extend a deadline by a duration

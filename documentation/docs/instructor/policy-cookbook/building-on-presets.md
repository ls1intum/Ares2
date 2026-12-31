---
title: "Building on presets and a parent policy"
sidebar_position: 8
description: "Start a policy from ready-made presets or from a shared parent policy file, and what each layer can and cannot change."
---

:::tip[Simple Story]
The head teacher does not want to write the same lines for every examination. The school
hands out ready-made pages, one for each common aid, and the head teacher staples the ones
they need to their own rule sheet. A stapled page only adds aids and can make a time limit
longer. It never says which pupils sit the examination or which questions are held back. A
page that allows anything of one kind ends the desk clearing for that kind.

[Who is who](/instructor/who-is-who)
:::

:::note[Key names are proposals]
`basedOnTheFollowingPresets`, `extendsThePolicyFile`, `@Policy(presets)` and the preset names
below are still a proposal and can change before release.
:::

## The situation

Several exercises use the same library, such as Mockito, or the same course-wide permissions.
Writing those entries again in every `security-policy.yaml` is tedious and easy to get wrong.

## The policy fragment

```yaml title="security-policy.yaml"
thisPolicyFileCompliesToThePolicyVersion: 2
basedOnTheFollowingPresets: [MOCKITO, JUNIT]
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.aet.pse"
  theMainClassInsideThisPackageIs: "ReservationManager"
  theFollowingClassesAreTestClasses: ["de.tum.cit.aet.pse.ReservationManagerTest"]
  theFollowingResourceAccessesArePermitted:
    regardingFileSystemInteractions: []
    regardingNetworkConnections: []
    regardingCommandExecutions: []
    regardingThreadCreations: []
    regardingPackageImports: []
    regardingTimeouts: []
```

`basedOnTheFollowingPresets` lists presets shipped inside Ares. Sharing entries across your own
exercises takes one parent policy file, named relative to this file's folder at the top level:

```yaml
extendsThePolicyFile: "course-base-policy.yaml"
```

Both are optional. A test can add presets with
`@Policy(value = "...", presets = { SecurityPolicyPreset.SWING })`.

## The presets

Ares reads each preset from its own artefact and ignores a file of the same name in the
exercise. A preset grants permissions; it never names the supervised code or the test classes.
The last column matters: once a policy grants anything of one kind, the architecture check
before the run no longer looks at that kind.

| Preset | What it permits | Kinds it opens |
| --- | --- | --- |
| `NO_EXTERNAL_ACCESS` | Imports of `java.util`, `java.time`, `java.text`, `java.math`, `java.nio.charset` | None |
| `THREAD_BASED_CONCURRENCY` | The same, plus `java.util.concurrent`, four lambda threads, four `parallelStream()` calls (not `Stream.parallel()`) and four common-pool worker threads | Threads |
| `SPECIFIC_FILE_READS` | The same as `NO_EXTERNAL_ACCESS`, plus `java.nio.file`. It names no path: add a read-only entry per file in your own policy | None |
| `CHECKER_FRAMEWORK` | The Checker Framework qualifier packages | None |
| `JAVAFX` | `javafx`, without a screen | None |
| `LIBGDX` | `com.badlogic.gdx`, without a backend | None |
| `SWING` | `javax.swing`, `java.awt`, without a screen | None |
| `SPRING` | `org.springframework`, `reactor`, without starting a server | None |
| `EASYMOCK` | `org.easymock`, and reading `easymock.properties`, the settings file EasyMock looks for on first use | Files |
| `MOCKITO` | `org.mockito`. With instrumentation, create a first mock in the test class, as shown below | None |
| `ACTIVEMQ` | `org.apache.activemq`, `javax.jms`. Add the broker's host and port yourself | None |
| `JUNIT` | `org.junit.jupiter.api` only; the launcher stays forbidden | None |
| `GUICE` | `com.google.inject`, `jakarta.inject` | None |
| `UNIREST` | `kong.unirest`. Add the endpoint yourself | None |
| `APACHE_COMMONS` | `org.apache.commons.lang3` | None |

A window of the student's program can close itself, but not end the whole program. With `SWING`, tell
students to write `frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE)` instead of
`EXIT_ON_CLOSE`. Ares accepts the call only if it names the constant directly, not through a
variable.

On its first use in a test run, Mockito writes a temporary file and loads a native library. If
student code is the first to use it, Ares refuses this with instrumentation, and the test fails
with that refusal. At the feedback level `HIGH`, the report lists
`Could not initialize plugin: interface org.mockito.plugins.MockMaker` below it. Let the test class
use Mockito first:

```java
@BeforeAll
static void prepareMockito() {
    Mockito.mock(Object.class);
}
```

This opens nothing for the student code. With AspectJ the method is not needed and does no harm.

A preset can only add permissions. An exercise that permits
[single classes](/instructor/policy-reference/package-permission#permitting-single-classes) of `java.util`
therefore cannot use the first three presets, because they permit the whole package.

## How the layers combine

From the bottom: the presets, then the parent files (the farthest first), then your file.

- **Permission lists** combine; a repeated entry counts once.
- **Thread entries** for the same class from different layers become one entry with the larger
  count. A class one layer names keeps the `*` count of a layer that does not name it. A
  parent's ten `*` threads thus still hold for lambdas a child limits to four. Ares refuses two
  layers that name different thread classes, such as `java.lang.Thread` and a `Worker` that
  extends it, because it cannot tell before the run which count applies. Name thread
  classes in one file only, and use `*` or `Lambda-Expression` in the others. Within one
  file only the first entry for a class counts, as without layers: a file listing
  `Lambda-Expression` with three and then nine threads allows three.
- **Limits** take the most generous layer: the longest timeout, the longest strict timeout and
  grace period, and the largest output limit.
- **What keeps tests secret** takes the most protective layer. Hidden entries combine. Ares
  refuses a test one file makes public while another file hides tests, through its lists or
  `testsNotListedHereAreHidden`, unless that file lists the test as public too. Before the run
  Ares cannot see which classes a test inherits from, so it cannot tell whether that file hides
  the test. Hide tests and make tests public in the same file.
  The latest deadline, the longest extension, the earliest `theHiddenTestsAreRunBefore` and
  the lowest feedback level win. A layer that sets the schedule without
  `theHiddenTestsAreRunBefore` runs no hidden test early, so the result has no such date, and a
  layer that sets the feedback without a level counts as `HIGH`. `testsNotListedHereAreHidden` and `onlyPrivilegedExceptionsAreReported` hold when any layer
  sets them.
- **Other single values**, such as the failure message, output mirroring and the I/O manager,
  come from the nearest layer that sets them. The two I/O-manager fields always come together.
  When a parent chooses the I/O manager `NONE`, your file cannot set an output limit or mirroring
  unless it names a manager too. Ares refuses the policy, because the setting has no effect.
  Writing the default failure message `Test failed.` counts as not setting it, so it does not
  replace a parent's message. Write your own text to show a different one.
- **The supervised code** comes from your file. A parent fills in the package and the main
  class only when your file leaves them out. Test classes combine.

## What this still forbids

- A preset cannot set visibility, deadlines, feedback or the I/O manager, and cannot name the
  supervised code.
- A parent file must lie in your file's folder or below it, after following links, and must not
  be a hard link. Ares can only spot a hard link on Linux and macOS: Windows does not report
  how many names a file has. Keep the parent in the tests repository, as you do the policy file.
  In postcompile, Ares refuses the overwrite, create and delete calls it watches on every file in
  the chain while the tests run, as it does for the policy file. Precompile reads the chain only when it generates the tests, so a file changed
  later does not change their rules.
- Ares refuses a chain that returns to a file it already read.
- Your file must declare at least the highest policy version of anything it builds on.
- Ares refuses `@Policy(presets)` without a policy file in `value`.

## The tempting wrong version

Selecting a preset to save one line, then trying to tighten its limit in your own file. A
layer cannot tighten a limit another layer loosened, so remove the preset instead and write
the entries you need.

## Notes

- `@Policy(presets)` is read only when the tests run with Ares (postcompile). Precompile, and
  runs where a build plugin supplies the policy file without `@Policy`, use only the presets and
  the parent written in the file.
- A file without presets or a parent behaves exactly as before.
- With the T. J. Watson Libraries for Analysis (WALA), `ACTIVEMQ`, `APACHE_COMMONS`, `EASYMOCK`, `GUICE` and `SPRING` are not enough yet. WALA
  follows calls into those libraries and refuses what it finds there, such as reflection.
  With ArchUnit they work as described.
- With instrumentation, `EASYMOCK` is not enough when the project ships its own `easymock.properties` among
  its resources. Ares then refuses opening that file as a network connection.

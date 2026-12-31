---
title: "Phobos"
sidebar_position: 9
description: "The out-of-process sandbox subsystem: bubblewrap, the LD_PRELOAD firewall and the timeout wrapper."
---

:::tip[Simple Story]
The special examination room works from outside. It hides the worksheets a pupil must not see,
cuts the telephone lines they must not use, and ends the examination when time runs out. Its
walls do not depend on the pupil behaving.

This page describes an older plan of the room, which the school no longer follows. When the
teacher picks up the rule sheet for each question, nobody uses the room at all. The notes written
for the room use today's form, so the room can read them.

[Who is who](/instructor/who-is-who)
:::

:::note[Historical design]
The three layers and `phobos.sh` below describe the scripts Ares used to bundle, which it no
longer ships. Current Phobos works differently; see the
[Phobos documentation](https://ls1intum.github.io/phobos/).
:::

## What it does

Phobos enforces from **outside** the Java Virtual Machine (JVM), using the operating system, rather than from inside
it. It is the one subsystem whose guarantees do not depend on the supervised process behaving.

It works by generating configuration and shell scripts that an external sandbox runtime
consumes, rather than by weaving anything into bytecode.

## The three layers

| Layer | Mechanism | What it bounds |
| --- | --- | --- |
| Filesystem | `bwrap`, through mount namespaces | which paths exist at all for the process |
| Network | `libnetblocker.so`, preloaded ahead of libc | which hosts and ports may be reached |
| Timeout | the `timeout` command | how long the whole thing may run |

`phobos.sh` composes them as nested wrappers, and each can be disabled independently with
`--no-filesystem`, `--no-network` and `--no-timeout`. With no base configuration present at
all it fails closed with `PHB-EBASE` rather than running unprotected.

## What is in it

| Class | Purpose |
| --- | --- |
| `Phobos` | Utility for the CSV-driven file copy and edit configuration |
| `PhobosTestCase` | Abstract base with the extractors for file, network and resource-limit permissions |
| `JavaPhobosTestCase` | Java implementation, producing the sandbox configuration from the policy |
| `JavaPhobosTestCaseSupported` | The supported domains: `FILESYSTEM_INTERACTION`, `NETWORK_CONNECTION`, `TIMEOUT` |

## What the configuration holds

`JavaPhobosTestCase` writes `SpecificExercise.cfg` with the sections current Phobos reads.

| Policy | Section |
| --- | --- |
| `readAllFiles`, `overwriteAllFiles`, `executeAllFiles`, `deleteAllFiles` | `[read]`, `[write]`, `[execute]`, `[delete]` |
| `createAllFiles` | `[create]` and `[create-symlink]`, since Ares counts a link as created |
| `createAllFiles` and `deleteAllFiles` in one entry | `[restructure]` as well, for moving files |
| a computer to connect to | `[connect]`, one rule for TCP and one for UDP; port 0 becomes `*` |
| `listenOnThePort` | `[bind]`, one rule for TCP and one for UDP |
| `exposeOnThePort` and `acceptConnectionsFrom` | `[accept]` |
| the shortest `timeout` | `[limits]`, in seconds |

- **Network rights of policy version 1:** Phobos knows no separate right to send or to receive. Any
  one of the three rights opens the connection there, and Ares keeps the finer rule inside the JVM.
- **Names of computers:** Phobos needs its option `--resolver` to look them up.
- **Nested paths:** the kernel adds the rights along a path, and Phobos refuses an entry that grants
  less than one above it. The copy tool below leaves such entries out.
- **Paths Phobos cannot read:** Ares refuses to write a path with `#`, `?` or `[`, or with a blank at
  one of its ends.

The generator does not know the folder in which the tests run later, and Phobos accepts complete paths only. So
`PhobosCopyTool.sh`, which runs in the exercise's folder, puts that folder before each relative path.
It stops with a message when such a path leads out of the project through a link, or when Phobos
cannot read the folder's name. It leaves out an entry whose right already holds, through a folder above it
or through the base configuration of Phobos, and names each entry it leaves out. It follows links
before it compares two paths.

## Known gaps

**Nothing here bounds a Postcompile test today.** Ares creates the Phobos cases, but
`JavaTestCaseFactoryAndBuilder.executeTestCases` passes only the architecture and
aspect-oriented programming (AOP) cases to the executer, and Postcompile reaches Ares through
the test extensions, which call `executeTestCases` alone. This holds for all three layers, not
only the timeout, and is a pending migration rather than a defect. See
[Resource limits](/contributor/policy/resource-limits) for the same gap from the policy side.

Two kinds of policy still end a run of Phobos with `PHB-EPOLICY`:

- An entry for every file (`*`) becomes the root folder `/`. Phobos refuses to grant writing there.
  It refuses reading and executing everything together as well, because its own base configuration
  grants less on folders below.
- An entry to read or execute names a path that does not exist when Phobos starts.

## Further reading

- [Package Overview](./package-overview.md) — every package in one place
- [Linux-based security](/contributor/technologies/linux-based-security/base-idea/wrapper) — the ideas behind the three layers

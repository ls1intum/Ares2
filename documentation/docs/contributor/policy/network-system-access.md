---
title: "Network system access"
sidebar_position: 4
description: "How connect, send and receive permissions are enforced in the JVM and by the LD_PRELOAD firewall."
---

:::tip[Simple Story]
Three things look after the telephone. The teacher clears the desks before any call, the
teacher watches during the examination, and the special examination room is meant to cover
every line out of the room. Each sees different things, which is why all three exist. When the
teacher picks up the rule sheet for each question, nobody uses the room.

Grading instructions that test the telephone must not put their own telephone in the room,
because the rule sheet covers that telephone too. They ring a number outside the room instead.

[Who is who](/instructor/who-is-who)
:::

For the fields an exercise author writes, see
[Network system access](/instructor/policy-reference/network-system-access) in the instructor guide. This page is
about how the domain is enforced.

## Model

`NetworkPermission`, one record per host and port, with separate connect, send and receive
flags.

## Validation and normalisation

Host and port are validated separately. A wildcard host is accepted by the model but is
almost never what an exercise means.

## What it generates

Architecture, aspect-oriented programming (AOP) and Phobos test cases. The Phobos path produces the
`connect`, `bind` and `accept` [sections](/contributor/subsystems/phobos#what-the-configuration-holds) of
`SpecificExercise.cfg`.

## Static enforcement

Matched against `network-access-methods.txt`. In every domain, a policy with no network
allowance produces a static deny-all rule that fires before any runtime mechanism is
consulted.

## Runtime enforcement

`JavaInstrumentationAdviceNetworkSystemToolbox` inside the Java Virtual Machine (JVM). Outside it,
Phobos is meant to apply the allow-list to the whole process, including anything the JVM shells
out to; see [ls1intum/phobos](https://github.com/ls1intum/phobos).

### Proxies

The Java Development Kit (JDK) connects to a proxy itself. It names the address behind the proxy to the network, not the
proxy, so Ares checks proxies on their own. A proxy needs all three permissions, because everything
sent and received goes through it.

- `checkNetworkSystemInteraction()` of both modes checks a `Proxy` in a call for the three permissions, as
  in `new Socket(proxy)` or `url.openConnection(proxy)`. The address behind it keeps its own check.
- With instrumentation, `JavaInstrumentationChooseProxyMethodAdvice` runs when
  `ProxySelector.select(URI)` returns. It covers every selector, including one the student code wrote.
- With AspectJ, `CheckingProxySelector` stands before the default selector and before each one the
  code gives to an `HttpClient.Builder`. `HttpClient.proxy()` still returns the selector of the code.

Both look only at a call the JDK makes, since only then a connection follows. This happens on the
thread that connects, so the student code is still on the call stack. `proxiesTriedBy()` leaves out the
proxies the JDK does not use. An `HttpClient` takes the first proxy only, and connects directly unless
it is an HTTP proxy. A socket connects directly at the first proxy that is not a SOCKS proxy.

An `HttpClient` keeps the default selector it finds while it is built, and does not tell which one that is.
The AspectJ aspect therefore remembers the clients built in woven code. `checkProxiesOfClient()`
looks at any other client when the student code sends with it. It trusts only the selector of
`ProxySelector.of`, since every other one can name another proxy the next time.

## Where the code lives

- `policy/policySubComponents/NetworkPermission.java`
- `aop/java/instrumentation/advice/JavaInstrumentationAdviceNetworkSystemToolbox.java`
- `templates/phobos/PhobosCopyTool.sh`, copied into the exercise
- the network layer itself, in [ls1intum/phobos](https://github.com/ls1intum/phobos)

## Known gaps

Ares writes the Phobos section but only enforces it when the Phobos wrapper runs the build. In
Postcompile Ares generates the Phobos cases and never dispatches them.

A test fixture that opens a socket inside the sandboxed JVM is itself subject to the policy, so
network tests must use an external echo server. See
[Testing conventions](../testing-conventions.md).

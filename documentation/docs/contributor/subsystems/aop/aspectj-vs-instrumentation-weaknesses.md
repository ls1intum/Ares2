---
title: "AspectJ versus Instrumentation"
sidebar_position: 4
description: "Conceptual weaknesses of the AspectJ engine compared to the instrumentation engine."
---

:::tip[Simple Story]
The teacher has two ways of watching during the examination. In the first, they watch the
pupils' hands. In the second, they stand beside the forbidden things they guard, and see any
hand that reaches for one of those.

The first way misses whatever a permitted aid does on the pupil's behalf, because nobody
watches the aid's hands. The second way catches most of what the first misses. Keeping the two
in step takes constant work. This page lists what the first way misses.

[Who is who](/instructor/who-is-who)
:::

Ares enforces a security policy on untrusted student code through two
interchangeable engines:

- **Instrumentation** (`api.aop.java.instrumentation`): a ByteBuddy Java agent
  that rewrites the bytecode of the Java Development Kit (JDK) target classes themselves and injects
  advice into the intercepted method/constructor.
- **AspectJ** (`api.aop.java.aspectj`): aspects woven into the compiled
  student and project classes, with `before()` advice attached to `call(...)`
  pointcuts.

Both engines are intended to mirror the same policy decisions, but they do so
through separate AspectJ and Byte Buddy implementations that read the same
`JavaAOPTestCaseSettings` fields. For operations covered by both interception
lists, their verdicts agree only while that duplicated logic is kept in sync.
The differences below are not bugs that can be fixed
in code; they are structural consequences of how each engine attaches to the
program. They exist so that policy authors and reviewers understand that
**AspectJ mode is strictly weaker than Instrumentation mode**, and so that
ASPECTJ-mode policies are written with these limits in mind.

## 1. AspectJ uses caller-side weaving (`call()`), not target rewriting

All Ares AspectJ pointcuts are `call(...)` pointcuts. A `call()` join point is
woven into the **call site**, i.e. into the code that makes the call, not into
the method being called. AspectJ can therefore only intercept a forbidden
operation if the call to it is made from code that AspectJ wove
(student code and project code).

Instrumentation rewrites the **target** JDK class, so it intercepts the
operation no matter who calls it.

Consequence: a forbidden operation invoked from any code AspectJ did not weave
is not seen by AspectJ but is still caught by Instrumentation.

## 2. JDK-internal call sites cannot be woven

Ares does not weave the JDK. Calls that originate **inside** the JDK are
therefore invisible to AspectJ. The most important example is the NIO network
stack: a high-level connect can bottom out in `sun.nio.ch.Net.connect*` or in
the various `sun.nio.ch.*ChannelImpl` classes, and the actual OS-level call is
made from inside those JDK classes.

Instrumentation explicitly hooks `sun.nio.ch.Net`, `SocketChannelImpl`,
`DatagramChannelImpl`, the asynchronous channel implementations and
`NetMulticastSocket` precisely as a backstop for this dispatch. AspectJ has no
equivalent and cannot acquire one, because it cannot weave call sites that live
inside the JDK.

Consequence: **raw NIO and multicast network operations are not reliably
enforced under ASPECTJ.** ASPECTJ-mode network policies should be treated as
covering the high-level, directly-called socket APIs only.

An `HttpURLConnection` that follows a redirect is the same case. The JDK opens the connection to the
new host itself, so AspectJ checks only the host the code named. A `java.net.http.HttpClient` follows
redirects on threads of its own, where neither mode can tell whose request it is. Both modes therefore
refuse a request of a client that follows redirects unless the policy allows every host and port.

## 3. Indirect, reflective and library-mediated calls escape

Only woven call sites are intercepted, so an operation reached through a
layer AspectJ did not weave escapes enforcement:

- A third-party library on the classpath that performs the forbidden operation
  is not woven, so its internal call to the JDK is not seen.
- A reflective invocation (`Method.invoke`) made from inside the JDK reflection
  machinery is a JDK-internal call site and is not woven.
- An XML parser connects inside the JDK to fetch what a document names on
  another host. Ares checks this without weaving. The network aspect wraps the
  default `ProxySelector`, which the JDK asks before each such connection.
  The JDK opens the files a document names. For these the file aspect
  puts a checking `EntityResolver` around the one the code chose.
  For a filter or `SAXParser` the code wrote, Ares stands before the JDK reader inside it.
- The JDK loads an image from a web address inside itself, mostly on its own thread
  `sun.awt.image.ImageFetcher`. The network aspect checks the address where the code asks for the
  image. The same `ProxySelector` checks every later connection for it, such as one after a redirect.
  On that thread a refusal becomes an `IOException`, since the JDK waits for ever for the image after
  any other exception. Instrumentation has the same rule for that thread.
- `UIDefaults.ProxyLazyValue` creates an object of any class by its name inside the JDK. The
  static analysis therefore counts it as reflection, which no policy can allow.
- Any helper that the build does not run through the AspectJ weaver is a blind
  spot.
- A method reference such as `thread::start` compiles to a dynamic call, and
  the JDK generates the class that finally calls the referenced method at run
  time, so AspectJ never weaves it. A call through `super` and a constructor
  reached through `super(...)` are not woven either. The agent closes this gap
  in Postcompile: while a woven class loads, `JavaAspectJCallRewriter` puts a
  check before each such call, and `JavaAspectJCallCheck` asks the same aspects
  that a direct call does. A reference is led through a private synthetic method
  named `lambda$ares$...`; a refusal names the student's own method instead. A
  `super` call that hands tasks to a pool gets such a method too, so its tasks
  stay the checked ones until the call ends.
- A class that the agent did not prepare, because the agent is missing, started
  too late or could not change the class, keeps these calls unchecked. Ares
  refuses such code before the tests run (`JavaAspectJUnobservableAccessCheck`).
  It reads the pointcuts of the aspects, so it refuses only code that the
  aspects check on a direct call. The next point and the one on `notify`
  describe this refusal.
- In Precompile no agent prepares the classes, so AspectJ checks the values given
  to the constructor of a student class that extends a stream, reader or writer.
  It refuses text that is no permitted path there, although the class opens no
  file. Instrumentation, and AspectJ in Postcompile, check the `super(...)` call
  instead.
- Ares accepts an override that calls the method it overrides once and with its
  own parameters, because AspectJ checks the code that calls the override. An
  override that does more than that must not take a parameter whose content can
  change, such as a list. Ares refuses an override whose parameter types differ
  from those of the `super` method, for example `submit(String)` handing on to
  `submit(Object)`. A class the agent prepared gets no second check in an
  override that only hands on.
- AspectJ checks a call by the type the code names. Ares therefore refuses a
  class that lets a checked method stand for a method of an interface the
  library class does not have, even with the agent.
- `Object` declares `notify`, `notifyAll` and `wait`, and most compilers name
  `Object` in `thread::notifyAll` and in `super.notifyAll()`. Ares cannot tell
  there that the object is a thread, so AspectJ checks only the direct call.

Instrumentation is unaffected because it rewrites the target, so the caller
being unwoven, reflective or third-party does not matter.

## 4. Coverage is an enumerated list of call sites, not of targets

Both engines enumerate the classes and methods they care about, but the meaning
differs. For Instrumentation the enumeration selects **target types** to
rewrite (including subtypes and overrides via `hasSuperType` /
`isOverriddenFrom`), so every caller of those targets is covered. For AspectJ
the enumeration selects **call signatures** to weave at the call site, and the
`+` subtype form only helps where the call site itself is woven.

Consequence: keeping the two engines in parity requires deliberate, ongoing
effort. New JDK APIs, renamed internal classes, or new dispatch paths can widen
the AspectJ gap silently. A cross-engine parity test (run one policy through
both engines and assert identical verdicts) is the recommended guard. For the
operations the secure baseline allows without a policy entry, that test is
`BaselineExemptionParityTest`; the
[baseline verification page](baseline-verification.md) describes it.

## 5. Net effect on the threat model

Under the assumption that the student controls call sites, timing and object
shapes:

- **Instrumentation** is the fully-trusted enforcement mode: it sees every
  caller of a rewritten target.
- **AspectJ** is best-effort for anything that can be reached without a woven
  call site, and structurally cannot cover JDK-internal dispatch (most
  importantly raw NIO and multicast networking).

Recommendation: prefer Instrumentation where the platform allows it. Where only
AspectJ is available (e.g. environments where attaching a Java agent is not
possible),
document that raw NIO and reflective/library-mediated forbidden operations are
not guaranteed to be blocked, and constrain the policy accordingly.

## 6. Inherited `final` `Object` methods on `Thread`: both engines work caller-side

These methods used to invert the general ordering above, because instrumentation could not
reach them by rewriting their target. Both engines now check them at the application call sites they intercept, when the receiver
is a `Thread`: AspectJ needs a woven caller, and instrumentation rewrites callers in the
registered application packages. They are
the thread-monitor methods `Object.notify()`, `Object.notifyAll()` and the
`Object.wait(...)` overloads when the receiver is a `Thread`. The architecture
engines, ArchUnit and the T. J. Watson Libraries for Analysis (WALA), list
`java.lang.Thread.notify()` (WALA and ArchUnit) and
`java.lang.Object.wait(long)` (ArchUnit) as forbidden thread-manipulation
methods, so a policy that forbids thread manipulation expects these to be blocked.

- **Instrumentation cannot enforce them by rewriting the target.** These methods are `final` and declared
  by `java.lang.Object`; `Thread` neither declares nor can override them. Byte
  Buddy rewrites the *declaring* type, and the thread matcher is
  `named/hasSuperType(java.lang.Thread) and isDeclaredBy(that hierarchy)`, which
  never includes `Object`. There is therefore no `Thread.notify()` method to
  rewrite; the only reachable target is `Object.notify()` itself, which would
  instrument every object in the Java Virtual Machine (JVM) and is unacceptable.
- **AspectJ can enforce them, caller-side.** `call(* java.lang.Object+.notify())
  && target(java.lang.Thread+)` weaves the call site and the `target(Thread+)`
  runtime guard confines advice execution to `Thread` receivers. (The narrower
  `call(* java.lang.Thread+.notify())` does not weave: AspectJ resolves the
  declaring type to `java.lang.Object`.) The advice treats a manipulation as a
  *membership-only* check against the thread-creation allow-list: a thread whose
  class may be created may be notified as well, without consuming the creation quota.

Consequence and current scope: AspectJ enforces `notify`/`notifyAll`/`wait` on
`Thread` receivers at runtime. It records the effective task class of each admitted
`Thread` in a weak identity map and revalidates that class against the active policy
on every manipulation. This survives `Thread.exit()` clearing the task field without
mistaking `Thread.currentThread()` or another unrelated pre-existing thread for an
allowed receiver, and without retaining permission across policy changes.

Byte Buddy cannot add method-entry advice to these inherited final methods by
transforming `Thread`. The instrumentation agent instead rewrites application call
sites for all five `Object` monitor overloads (`notify`, `notifyAll`, and the three
`wait` forms) to wrappers which perform the same receiver-based policy check before
invoking the original operation. The wrappers preserve ordinary `Object`-monitor
behaviour: the thread policy runs only when the runtime receiver is a `Thread`.
Instrumentation uses the same weak instance tracking and membership-only
manipulation semantics as AspectJ, without consuming the creation quota.

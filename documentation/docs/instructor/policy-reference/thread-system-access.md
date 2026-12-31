---
title: "Thread System Access"
sidebar_position: 7
description: "How many threads of which class the supervised code may create."
---

:::tip[Simple Story]
A side job is something a pupil starts alongside their answer. The rule sheet can allow side
jobs of one kind and say how many the pupil can start. Without a limit, one pupil can start
thousands of them and halt the whole examination.

Some side jobs start without the pupil naming them, for example when they split a task into
parts that run side by side, or take a short rest. Each of those has its own line on the rule
sheet.

[Who is who](/instructor/who-is-who)
:::

## Position in the example policy file

The section documented on this page is marked in red. Every page in this section shows the
same example file, so reading them in order walks it from top to bottom.

```yaml title="security-policy.yaml"
thisPolicyFileCompliesToThePolicyVersion: 1
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_WALA_AND_ASPECTJ
  theSupervisedCodeUsesTheFollowingPackage: "org.example"
  theMainClassInsideThisPackageIs: "Main"

  theFollowingClassesAreTestClasses:
    - "org.example.PenguinTest"

  theFollowingResourceAccessesArePermitted:

    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "something.txt"
        readAllFiles: true
        overwriteAllFiles: true
        createAllFiles: true
        executeAllFiles: false
        deleteAllFiles: false

    regardingNetworkConnections:
      - onTheHost: "www.example.com"
        onThePort: 80
        openConnections: true
        sendData: true
        receiveData: true

    regardingCommandExecutions:
      - executeTheCommand: "ls"
        withTheseArguments:
          - "-l"

# policy-focus-start
    regardingThreadCreations:
      - createTheFollowingNumberOfThreads: 10
        ofThisClass: "org.example.Worker"
# policy-focus-end

    regardingPackageImports:
      - importTheFollowingPackage: "java.util"

    regardingTimeouts:
      - timeout: 120000
```

## Fields

Implemented by `ThreadPermission` in
[`policy/policySubComponents/ThreadPermission.java`](https://github.com/ls1intum/Ares2/blob/main/src/main/java/de/tum/cit/ase/ares/api/policy/policySubComponents/ThreadPermission.java).

| Field | Datatype | Explanation | Example | Regex or Range |
| --- | --- | --- | --- | --- |
| `createTheFollowingNumberOfThreads` | `int` | The maximum number of threads of this class that may be created. | `10` | Range `0` to `Integer.MAX_VALUE`. Negative values are rejected; `0` permits the class but no instances. |
| `ofThisClass` | `String` | The thread class this entry governs. | `org.example.Worker` | `THREAD_CLASS_PATTERN`: a fully qualified Java class name, `*`, `Lambda-Expression`, or one of the implicit tokens `<implicit-thread-op:parallelStream>`, `<implicit-thread-op:parallel>`, `<implicit-thread-op:SubmissionPublisher.submit>` and `<implicit-thread-op:SubmissionPublisher.offer>`. Ares accepts `<implicit-thread-op:Thread.sleep>` as well, but it has no effect. |

## Notes

The implicit tokens exist because not every thread is created by name. A parallel stream or a `SubmissionPublisher` submission reaches the threading machinery without the student ever writing `new Thread(...)`, so each needs a token a policy can refer to.

`Thread.sleep` only pauses the thread it runs on, so Ares does not count it once the policy lists any
thread. While the list is empty, the architecture check refuses it. The token for it stays accepted so that older policies load.

`Lambda-Expression` covers a thread body supplied as a lambda, which has no nameable class.

An entry for a class covers its subclasses too, and one for an interface covers the classes that implement
it. `java.lang.Thread`, for example, covers each class that extends it. An entry for the student's
own class permits less: only that class and its subclasses.

Each test starts with the full number. In Precompile, this needs the generated extension
`GeneratedTestGate`; without it, the number holds for all tests of the run together. The generator
writes it when the policy sets test behaviour, or when the build file names JUnit 5.12 or newer and
Java 16 or newer. Three limits remain with it. Tests that run at the same time share one number, so add up what they need. A thread an
earlier test left running can use up the number of the test that runs now. An argument source that
gives its values one by one uses the number of the test that reads them.

A task handed to an executor counts against the class of the task, in both runtime modes.
`runAsync`, `supplyAsync`, `thenApplyAsync` and `thenCombineAsync` count in both runtime modes. The pool threads that then run it are not counted again.
`thenCombine` starts no thread and does not count. Each task of a
batch given to `invokeAll` or `invokeAny` counts. Ares reads such a batch only from a plain list
or set of the Java runtime, such as an `ArrayList` or `List.of(...)`. It refuses `subList(...)`,
`reversed()`, `map.values()`, a list from `Collections.unmodifiableList` or `synchronizedList`, and
an `ArrayList` with a body of its own. The student can pass `new ArrayList<>(tasks)` instead.

A step added with `thenApplyAsync` or `thenCombineAsync` needs two entries: one for the class of
its function and one for `java.util.concurrent.CompletableFuture`, the class of the future itself.
Every other step whose name ends in `Async`, such as `thenAcceptAsync` or `handleAsync`, needs one
entry for the class of its function, in both runtime modes. `completeAsync` needs one for its supplier.
A task handed to a `CompletionService` counts by its class as well.

`orTimeout` needs an entry for `java.util.concurrent.CompletableFuture$Timeout`, and
`completeOnTimeout` one for `java.util.concurrent.CompletableFuture$DelayedCompleter`.

Under instrumentation a few calls need a further entry, for the class the refusal names:

- A recursive task given to `ForkJoinPool.invoke` needs `java.util.concurrent.ForkJoinWorkerThread`.
  The table at the end of this page compares both modes.
- On some Java versions `orTimeout` and `completeOnTimeout` need the class of the timer's thread as well.
- A pool whose thread factory returns a `Thread` subclass needs
  `java.util.concurrent.ThreadPoolExecutor$Worker`, one for each thread of the pool.
- `invokeAny` on a pool with one platform thread per task needs
  `java.util.concurrent.ThreadPerTaskExecutor$TaskRunner`.
- A pool class the student wrote that overrides `invokeAll` or `schedule` and calls the method it
  overrides counts each task twice, so double the number of the task's entry. One that wraps each
  task in another needs an entry for the wrapper's class.

Give the entry a number at least as high as the number of threads in the pool, and twice that for
`prestartAllCoreThreads`. Ares uses only the first entry for a class, so raise its number instead of
adding a second one.

A thread the student wrote counts by its own class when it has no task, and otherwise by its task.
Ares does not count what it keeps in its other fields, such as a list of tasks or a further thread.
The exception is a thread that has a task and a `run` method of its own. It can run something else than
its task, so Ares counts tasks in the fields of its own class too. It does not see a task that a
superclass keeps in a private field. The threads a pool class the student wrote keeps
count when they start, not again with every task.

In both runtime modes, a pool class the student wrote that hands each task on to another pool counts
it for both pools, so double the number of the task's entry. One that starts a thread for each task
needs an entry for `java.util.concurrent.FutureTask` when the student calls `submit`. A thread factory
the student wrote that asks another factory for its threads needs an entry for
`java.util.concurrent.ThreadPoolExecutor$Worker`, one for each thread of the pool.

A pool can start threads without a task: with `prestartCoreThread`, with `prestartAllCoreThreads` and with
a `setCorePoolSize` that raises the number while tasks wait. Both runtime modes count these threads as
`java.util.concurrent.ThreadPoolExecutor$Worker`. Below the table you find how many units one needs.

A thread factory the student wrote can return a thread that does something else than the work of the pool.
In both runtime modes such a thread counts like one the student starts: by its task, or by its own class if it
has none. With AspectJ a factory that only sets a name or a priority needs no entry, even if it returns a
`Thread` subclass, as long as that class has no `run` method of its own. A `ForkJoinPool` worker of a class
the student wrote always counts by that class.

Ares does not see a task that the student puts straight into the queue of a pool, as in
`pool.getQueue().add(task)`, and so does not check its class. The threads that run such tasks still count as above.

When the student has used up the number of an entry, the refusal says so. `Arrays.parallelSort`,
`Arrays.parallelPrefix` and `Arrays.parallelSetAll` count as `<implicit-thread-op:parallel>`, in both
runtime modes. They need the token for an array of any size, although Java handles a short one on the
calling thread. How short it must be depends on the Java version, the method and the machine.

The bulk operations of a `ConcurrentHashMap` that take a threshold, such as `forEach(1, action)`,
`search` and `reduce`, count as `<implicit-thread-op:parallel>` too, in both runtime modes and for a
map of any size. With the threshold `Long.MAX_VALUE`, or without one, they run on the calling thread
and need no token.

A stream made by `StreamSupport` counts as `<implicit-thread-op:parallel>` when its `parallel`
argument is `true`, and needs no token otherwise. `Stream.concat` counts as that token too when it
joins a stream of a class the student wrote. An allowed parallel stream counts once. The pool
threads the Java runtime starts for it are not counted.

A virtual thread, which Java offers from version 21 on, counts by the class of its task. It counts
once when the student or a pool starts it directly. A thread from `Thread.ofVirtual().factory()` counts
twice, when the factory makes it and when the student starts it. The
threads the Java runtime starts to carry it are not counted. For `invokeAny` on a pool with one
virtual thread per task, instrumentation needs more than the task's class, because the Java runtime
hides each task in a class of its own there.

A new `java.util.Timer` starts its thread at once, so each timer counts as one thread of the class
`java.util.TimerThread`, in both runtime modes. The tasks scheduled on a timer run on that thread
and are not counted again.

A new `java.net.http.HttpClient` starts a selector thread at once, so each client counts as one
thread of the class `java.net.http.HttpClient`, in both runtime modes. Ares counts neither the
tasks the client hands to its pool nor the pool threads that run them. That holds even for a
Java Development Kit (JDK) executor the student built and handed to
`HttpClient.newBuilder().executor(...)`. Only an executor the student implements counts what its
own code starts. The network policy still decides which hosts and ports the client reaches.

Reading a web page through `java.net.URL` or `HttpURLConnection` needs no thread entry. The Java
runtime starts clean-up threads for the connections it keeps open, and Ares does not count them.

Asking a thread about itself needs no entry. These calls are allowed under any policy:
`Thread.currentThread()`, `Thread.interrupted()`, `getName()`, `getId()`, `threadId()`,
`getPriority()`, `getState()`, `isAlive()`, `isDaemon()`, `isInterrupted()` and `isVirtual()`.
While the list is empty, Ares refuses starting, renaming, interrupting or waiting for a thread,
as well as the getters for the stack trace, the thread group, the context class loader and the
exception handlers.

Keeping a value for each thread in a `ThreadLocal` and pausing with `wait` on an ordinary object need
no entry either. Calling `wait` on a thread stays an operation on that thread.

An item given to `submit` or `offer` of a `SubmissionPublisher` counts once, by the token of that
method. That holds for a publisher class the student wrote as well, even when it overrides the method
and calls the one it overrides. Delivering it to the subscribers is part of it, as long as the publisher uses the threads of
the Java runtime. An executor the student wrote is still checked.

A policy can name the classes of a publisher's threads instead. `java.lang.Thread` then pays for an item
once somebody has subscribed. With instrumentation,
`java.util.concurrent.SubmissionPublisher$ConsumerTask` pays for a delivery that Ares counts by
itself, such as the first one to a new subscriber. The entry `*` covers both classes. Ares uses up
these entries first and the tokens after them.

Without such an entry, instrumentation counts a thread that a publisher starts outside `submit` and
`offer` as one more unit of a publisher token. Each `subscribe` or `consume` does so, and a later `request` can. Closing the
publisher can use one for each subscriber that has already handled all its items. One subscriber and
one item therefore need 2, or 3 when the student closes the publisher. AspectJ counts only `submit`
and `offer`, so it does not limit the number of subscribers.

One interruption needs no entry: `Thread.currentThread().interrupt()`, which code that catches an
`InterruptedException` uses to keep the interruption. Write it as one expression, exactly like this.
Ares refuses a thread kept in a variable first and the method reference
`Thread.currentThread()::interrupt`, because either can be another thread when the call runs. Ares
refuses the accepted call too in a class that interrupts another thread elsewhere.

The number of an entry limits two things: tasks the student hands to a pool, and threads the Java
runtime starts for a pool. The two runtime modes look at different places, so some calls need another
entry in each of them:

| Call | With AspectJ | With instrumentation |
| --- | --- | --- |
| `submit` or `execute` of a `ForkJoinPool` | each task, by its class | each task, by its class |
| `invoke` of a `ForkJoinPool` | each task, by its class | each new worker, as `java.util.concurrent.ForkJoinWorkerThread` |
| `ForkJoinTask.fork()` and the static `ForkJoinTask.invokeAll(...)` | each task, by its class | each new worker, as `java.util.concurrent.ForkJoinWorkerThread` |
| The same two calls inside a task the student handed over | nothing | each new worker, as `java.util.concurrent.ForkJoinWorkerThread` |
| `submit` of a task from `ForkJoinTask.adapt(...)` | by the class of what it wraps | by the wrapping class, such as `java.util.concurrent.ForkJoinTask$AdaptedRunnableAction` |
| `submit` or `offer` of a publisher class the student wrote | each item, by its token | each item, by its token |
| `prestartCoreThread`, `prestartAllCoreThreads` or a raised `setCorePoolSize` | each new thread, as `java.util.concurrent.ThreadPoolExecutor$Worker` | each new thread, as `java.util.concurrent.ThreadPoolExecutor$Worker` |
| A pool whose factory returns a `Thread` subclass without a `run` method | nothing | each new thread, as `java.util.concurrent.ThreadPoolExecutor$Worker` |

A pool that already has an idle worker needs no new one, so with instrumentation a second `invoke` on
the same pool can need no unit. A new worker needs none either if it replaces one that ended.

A `ForkJoinPool` starts further workers on its own, for example when one waits for a result. Once Ares has
counted a worker of a pool, instrumentation limits these workers with the same number. A worker that starts
while the student calls `submit` or `execute` needs no unit, as Ares counts the task. Ares limits its pool too
if the policy has an entry for the class of the worker or a superclass up to `java.lang.Thread`. An entry that
tasks match too, such as `*` or `java.lang.Runnable`, does not limit it. A pool that gets no
further worker keeps running its tasks on those it has, and nobody sees a refusal. Tasks that wait for each
other can then block until the time limit of the test. A pool whose workers have all ended still gets
one, so that its tasks run. Up to Java 18, the student sees the refusal of a worker class that overrides `start`.

Workers that an earlier test started stay, and do not count again. Ares goes on limiting their pool in later
tests. The common pool is different, because all code shares it: there the limit ends with the test.

With instrumentation, a thread that a pool starts without a task needs two units if the pool uses Java's own
thread factory. Ares counts one when the factory makes the thread, and one when the pool starts it. With a
factory the student wrote it needs one.

With AspectJ a recursive algorithm therefore needs one unit for its first task, however often that task
splits. A task that the student runs with its own `invoke()` is not handed over, so the tasks it forks count.

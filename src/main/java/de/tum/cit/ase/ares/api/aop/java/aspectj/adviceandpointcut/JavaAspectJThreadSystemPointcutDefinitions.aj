package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

@SuppressWarnings("AopLanguageInspection") public aspect JavaAspectJThreadSystemPointcutDefinitions {

    pointcut threadCreateMethodsWithParameters(): (
            call(* java.lang.ThreadGroup+.newThread(..)) ||
            call(* java.util.concurrent.Executor+.execute(..)) ||
            call(* java.util.concurrent.ExecutorService+.submit(..)) ||
            call(* java.util.concurrent.ExecutorService+.invokeAll(..)) ||
            call(* java.util.concurrent.ExecutorService+.invokeAny(..)) ||
            call(* java.util.concurrent.ExecutorService+.execute(..)) ||
            call(* java.util.concurrent.AbstractExecutorService+.submit(..)) ||
            call(* java.util.concurrent.AbstractExecutorService+.invokeAll(..)) ||
            call(* java.util.concurrent.AbstractExecutorService+.invokeAny(..)) ||
            call(* java.util.concurrent.AbstractExecutorService+.execute(..)) ||
            call(* java.util.concurrent.ThreadPoolExecutor+.execute(..)) ||
            call(* java.util.concurrent.ThreadPoolExecutor+.submit(..)) ||
            call(* java.util.concurrent.ThreadPoolExecutor+.invokeAll(..)) ||
            call(* java.util.concurrent.ThreadPoolExecutor+.invokeAny(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.schedule(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.scheduleAtFixedRate(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.scheduleWithFixedDelay(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.submit(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.invokeAll(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.invokeAny(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.execute(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.schedule(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.scheduleAtFixedRate(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.scheduleWithFixedDelay(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.submit(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.execute(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.invokeAll(..)) ||
            call(* java.util.concurrent.ScheduledThreadPoolExecutor+.invokeAny(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.execute(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.submit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.invokeAll(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.invokeAny(..)) ||
            call(* java.util.concurrent.CompletableFuture+.runAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.supplyAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.thenApplyAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.thenCombineAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.thenCombine(..)) ||
            call(* java.util.concurrent.ThreadFactory+.newThread(..)) ||
            call(* java.util.concurrent.Executors$DelegatedExecutorService+.submit(..)) ||
            call(* java.util.concurrent.Executors$DelegatedExecutorService+.invokeAll(..)) ||
            call(* java.util.concurrent.Executors$DelegatedExecutorService+.invokeAny(..)) ||
            call(* java.util.concurrent.Executors$DefaultThreadFactory+.newThread(..)) ||
            call(* java.util.concurrent.ExecutorCompletionService+.submit(..)) ||
            call(* java.lang.Thread+.startVirtualThread(..)) ||
            call(* java.lang.Thread$Builder+.start(..)) ||
            call(* java.lang.Thread$Builder$OfPlatform+.start(..)) ||
            call(* java.util.concurrent.SubmissionPublisher+.submit(..)) ||
            call(* java.util.concurrent.SubmissionPublisher+.offer(..)) ||
            call(* java.util.Arrays.parallelSort(..)) ||
            call(* java.util.Arrays.parallelPrefix(..)) ||
            call(* java.util.Arrays.parallelSetAll(..)) ||
            call(* java.util.stream.Stream.concat(..)) ||
            call(* java.util.stream.IntStream.concat(..)) ||
            call(* java.util.stream.LongStream.concat(..)) ||
            call(* java.util.stream.DoubleStream.concat(..)) ||
            call(* java.util.stream.StreamSupport.*(..))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // The pool calls that hand over a batch of tasks: checked on a copy, which the pool then runs.
    pointcut taskBatchCalls(): (
            call(* java.util.concurrent.ExecutorService+.invokeAll(java.util.Collection, ..)) ||
            call(* java.util.concurrent.ExecutorService+.invokeAny(java.util.Collection, ..))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // The pool calls that hand over one task: the task stays validated for the call.
    pointcut taskHandingCalls(): (
            call(* java.util.concurrent.Executor+.execute(..)) ||
            call(* java.util.concurrent.ExecutorService+.submit(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.schedule(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.scheduleAtFixedRate(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.scheduleWithFixedDelay(..)) ||
            call(* java.util.concurrent.ExecutorCompletionService+.submit(..))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // A pool of the supervised code that wraps the tasks it is given itself.
    pointcut taskWrappingHooks(): execution(* java.util.concurrent.AbstractExecutorService+.newTaskFor(..));

    // A scheduled pool of the supervised code that replaces the JDK's scheduled task.
    pointcut scheduledTaskDecorationHooks(Object given):
            execution(* java.util.concurrent.ScheduledThreadPoolExecutor+.decorateTask(..)) && args(*, given);

    pointcut threadCreateMethodsWithoutParameters(): (
            call(* java.lang.Thread+.start()) ||
            call(* java.util.Collection+.parallelStream()) ||
            call(* java.util.stream.Stream+.parallel()) ||
            call(* java.util.stream.BaseStream+.parallel())
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // Building a java.util.Timer starts its thread at once, so it is a thread creation.
    pointcut timerCreateConstructors(): call(java.util.Timer+.new(..))
            && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // Building a java.net.http.HttpClient starts its selector thread at once, so it is a thread creation.
    pointcut httpClientCreateMethods(): (
            call(* java.net.http.HttpClient.newHttpClient()) ||
            call(* java.net.http.HttpClient$Builder+.build())
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // Thread monitor manipulation (notify/notifyAll/wait). These are final methods declared by
    // java.lang.Object, so call(* java.lang.Thread+.notify()) does not weave (AspectJ resolves the
    // declaring type to java.lang.Object). call() on Object+ combined with a target(Thread+) runtime
    // guard confines interception to Thread receivers. Instrumentation mirrors this by rewriting
    // application call sites to JavaInstrumentationThreadSystemCallSite; exclude that wrapper here
    // so an AspectJ policy does not check the same operation twice.
    pointcut threadManipulateMethods(): (
            (call(* java.lang.Object+.notify())        && target(java.lang.Thread+)) ||
            (call(* java.lang.Object+.notifyAll())     && target(java.lang.Thread+)) ||
            (call(* java.lang.Object+.wait())          && target(java.lang.Thread+)) ||
            (call(* java.lang.Object+.wait(long))      && target(java.lang.Thread+)) ||
            (call(* java.lang.Object+.wait(long, int)) && target(java.lang.Thread+))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);
}

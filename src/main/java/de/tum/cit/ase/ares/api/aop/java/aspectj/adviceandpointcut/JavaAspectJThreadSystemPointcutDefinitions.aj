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
            call(* java.util.concurrent.ForkJoinPool+.invoke(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.invokeAll(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.invokeAny(..)) ||
            call(* java.util.concurrent.CompletableFuture+.runAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.supplyAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.thenApplyAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.thenCombineAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.thenAcceptAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.thenRunAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.thenComposeAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.thenAcceptBothAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.runAfterBothAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.applyToEitherAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.acceptEitherAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.runAfterEitherAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.whenCompleteAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.handleAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.exceptionallyAsync(..)) ||
            call(* java.util.concurrent.CompletionStage+.exceptionallyComposeAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.completeAsync(..)) ||
            call(* java.util.concurrent.CompletableFuture+.completeOnTimeout(..)) ||
            call(* java.util.concurrent.CompletableFuture+.orTimeout(..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.forEach(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.forEachKey(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.forEachValue(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.forEachEntry(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.search(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.searchKeys(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.searchValues(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.searchEntries(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduce(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceToDouble(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceToLong(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceToInt(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceKeys(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceKeysToDouble(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceKeysToLong(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceKeysToInt(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceValues(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceValuesToDouble(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceValuesToLong(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceValuesToInt(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceEntries(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceEntriesToDouble(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceEntriesToLong(long, ..)) ||
            call(* java.util.concurrent.ConcurrentHashMap+.reduceEntriesToInt(long, ..)) ||
            call(* java.util.concurrent.ThreadFactory+.newThread(..)) ||
            call(* java.util.concurrent.Executors$DelegatedExecutorService+.submit(..)) ||
            call(* java.util.concurrent.Executors$DelegatedExecutorService+.invokeAll(..)) ||
            call(* java.util.concurrent.Executors$DelegatedExecutorService+.invokeAny(..)) ||
            call(* java.util.concurrent.Executors$DefaultThreadFactory+.newThread(..)) ||
            call(* java.util.concurrent.CompletionService+.submit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.lazySubmit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.externalSubmit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.submitWithTimeout(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.invokeAllUninterruptibly(..)) ||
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
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite)
            && !within(de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions.CheckingThreadFactory);

    // Calls that give the JDK a thread factory as their first, second or sixth value.
    pointcut firstValueIsFactory(): (
            call(* java.util.concurrent.Executors.newCachedThreadPool(java.util.concurrent.ThreadFactory)) ||
            call(* java.util.concurrent.Executors.newSingleThreadExecutor(java.util.concurrent.ThreadFactory)) ||
            call(* java.util.concurrent.Executors.newSingleThreadScheduledExecutor(java.util.concurrent.ThreadFactory)) ||
            call(* java.util.concurrent.Executors.newThreadPerTaskExecutor(java.util.concurrent.ThreadFactory)) ||
            call(* java.lang.ref.Cleaner.create(java.util.concurrent.ThreadFactory))
            );

    pointcut secondValueIsFactory(): (
            call(* java.util.concurrent.Executors.newFixedThreadPool(int, java.util.concurrent.ThreadFactory)) ||
            call(* java.util.concurrent.Executors.newScheduledThreadPool(int, java.util.concurrent.ThreadFactory)) ||
            call(java.util.concurrent.ScheduledThreadPoolExecutor.new(int, java.util.concurrent.ThreadFactory, ..)) ||
            call(java.util.concurrent.ForkJoinPool.new(int, java.util.concurrent.ForkJoinPool$ForkJoinWorkerThreadFactory, ..))
            );

    pointcut sixthValueIsFactory():
            call(java.util.concurrent.ThreadPoolExecutor.new(int, int, long, java.util.concurrent.TimeUnit, java.util.concurrent.BlockingQueue, java.util.concurrent.ThreadFactory, ..));

    // A pool that gets another thread factory.
    pointcut factoryChanges(): call(* java.util.concurrent.ThreadPoolExecutor+.setThreadFactory(..));

    // Calls that can make a pool start threads without a task being handed over.
    pointcut workerStartingCalls(): (
            call(* java.util.concurrent.ThreadPoolExecutor+.prestartCoreThread()) ||
            call(* java.util.concurrent.ThreadPoolExecutor+.prestartAllCoreThreads()) ||
            call(* java.util.concurrent.ThreadPoolExecutor+.setCorePoolSize(int))
            );

    // A pool of the supervised code that tells the JDK which thread factory to use.
    pointcut factoryAnsweringHooks(): execution(java.util.concurrent.ThreadFactory java.util.concurrent.ThreadPoolExecutor+.getThreadFactory());

    // The pool calls that hand over a batch of tasks: checked on a copy, which the pool then runs.
    pointcut taskBatchCalls(): (
            call(* java.util.concurrent.ExecutorService+.invokeAll(java.util.Collection, ..)) ||
            call(* java.util.concurrent.ExecutorService+.invokeAny(java.util.Collection, ..)) ||
            call(* java.util.concurrent.ForkJoinPool+.invokeAllUninterruptibly(java.util.Collection, ..))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // A task handed to a fork-join pool without naming the pool: the pool of the calling thread or the common one.
    pointcut forkingCalls(): (
            call(* java.util.concurrent.ForkJoinTask+.fork()) ||
            call(* java.util.concurrent.ForkJoinTask+.invokeAll(java.util.concurrent.ForkJoinTask, java.util.concurrent.ForkJoinTask))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // The same for an array or a collection of tasks: checked on a copy, which the JDK then runs.
    pointcut forkingBatchCalls(): (
            call(* java.util.concurrent.ForkJoinTask+.invokeAll(java.util.concurrent.ForkJoinTask...)) ||
            call(* java.util.concurrent.ForkJoinTask+.invokeAll(java.util.Collection))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite);

    // The pool calls that hand over one task: the task stays validated for the call.
    pointcut taskHandingCalls(): (
            call(* java.util.concurrent.Executor+.execute(..)) ||
            call(* java.util.concurrent.ExecutorService+.submit(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.schedule(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.scheduleAtFixedRate(..)) ||
            call(* java.util.concurrent.ScheduledExecutorService+.scheduleWithFixedDelay(..)) ||
            call(* java.util.concurrent.CompletionService+.submit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.lazySubmit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.externalSubmit(..)) ||
            call(* java.util.concurrent.ForkJoinPool+.submitWithTimeout(..))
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

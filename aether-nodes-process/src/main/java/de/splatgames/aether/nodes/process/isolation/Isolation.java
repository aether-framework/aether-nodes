/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.process.isolation.internal.host.Ending;
import de.splatgames.aether.nodes.process.isolation.internal.host.PreparedTask;
import de.splatgames.aether.nodes.process.isolation.internal.host.TaskRun;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerLauncher;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerProcess;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerSupervisor;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Runs one task in a freshly launched, resource-bounded worker JVM.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=isolationRun :
 * final IsolationResult<Integer> result = Isolation.run(WordCount.class, "some input");
 * if (result instanceof IsolationResult.Completed<Integer> completed) {
 *     return completed.value();
 * }
 * return -1;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Each invocation owns an independent process and host endpoint. The method does not return until the endpoint is
 * closed, the process has exited or been killed, standard error has been drained boundedly, and ordinary private files
 * have been removed. Cancellation is polled during every protocol wait; caller interruption acts as cancellation and is
 * restored after cleanup. Worker, protocol, codec-boundary, and hard-limit failures are returned as values. Misuse and
 * host-side input encoding failures remain exceptions. A request whose JSON nesting exceeds the worker parser bound is
 * returned as {@link IsolationResult.LimitExceeded} with {@link HardLimit#FRAME_SIZE} before any worker is launched.
 * A launch training a managed AOT cache may wait up to 30 seconds for cache assembly while the worker exits.
 *
 * <p>After preflight, the cleanup bound adds startup and task deadlines, the one-second log-delivery barrier, two
 * cancellation-grace intervals, the internal two-second tree kill wait, a 250-millisecond stderr drain, and two
 * 250-millisecond endpoint close phases. Preflight checks at most 256 manifest-referenced jars for each required
 * class; file-system I/O is outside this duration bound. Concurrent calls are safe and share no mutable worker state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Isolation {

    /**
     * Prevents construction of the static facade.
     */
    private Isolation() {
    }

    /**
     * Runs a public no-argument task class with shared defaults.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param taskClass public task class with a public no-argument constructor
     * @param input non-null task input
     * @return settled isolation result
     * @throws NullPointerException if an argument is {@code null}, a codec is {@code null}, or input encoding returns
     *         {@code null}
     * @throws IllegalArgumentException if the task class cannot be used by the host
     * @throws RuntimeException if host-side input encoding fails
     */
    @Blocking
    @NotNull
    public static <I, O> IsolationResult<O> run(@NotNull final Class<? extends IsolatedTask<I, O>> taskClass,
            @NotNull final I input) {
        return run(
                taskClass,
                input,
                IsolationLimits.defaults(),
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
    }

    /**
     * Runs a public no-argument task class with explicit limits, options, sources, and cancellation.
     *
     * <p>The host constructs the task once to obtain its input and output codecs. The worker constructs its own
     * instance after launch. The task class, worker main, JSON model, and source model code locations are added to the
     * current class path deterministically.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param taskClass public task class with a public no-argument constructor
     * @param input non-null task input
     * @param limits worker and run limits
     * @param options task options
     * @param sources source map owning every configured option source
     * @param cancellation cancellation token
     * @return settled isolation result after complete teardown
     * @throws NullPointerException if an argument is {@code null}, a codec is {@code null}, or input encoding returns
     *         {@code null}
     * @throws IllegalArgumentException if the task class cannot be used or an option source belongs to another map
     * @throws RuntimeException if host-side input encoding fails
     */
    @Blocking
    @NotNull
    public static <I, O> IsolationResult<O> run(@NotNull final Class<? extends IsolatedTask<I, O>> taskClass,
            @NotNull final I input,
            @NotNull final IsolationLimits limits,
            @NotNull final TaskOptions options,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(taskClass, "taskClass");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(cancellation, "cancellation");
        PreparedTask.validateSources(options.sources(), sources);
        if (cancelled(cancellation)) {
            return new IsolationResult.Cancelled<>();
        }
        final PreparedTask.HostCodecs<I, O> codecs = PreparedTask.hostCodecs(taskClass);
        final ClassPath classPath = ClassPath.current().concat(ClassPath.containing(
                taskClass,
                WorkerMain.class,
                JsonValue.class,
                SourceMap.class));
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(classPath)
                .limits(limits)
                .build();
        return runPrepared(
                spec,
                taskClass.getName(),
                codecs.input(),
                codecs.output(),
                input,
                options,
                sources,
                cancellation,
                taskClass.getName());
    }

    /**
     * Runs one task key through an explicitly configured worker specification.
     *
     * <p>The specification controls the worker main, class path, JVM, wrapper, environment, and limits. This overload
     * supports registry keys and custom standard-worker launch arrangements while retaining all host protocol bounds.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param spec complete worker launch specification
     * @param taskKey non-empty registry key or task binary class name
     * @param inputCodec host input encoder
     * @param outputCodec host output decoder
     * @param input non-null task input
     * @param options task options
     * @param sources source map owning every configured option source
     * @param cancellation cancellation token
     * @return settled isolation result after complete teardown
     * @throws NullPointerException if an argument is {@code null} or input encoding returns {@code null}
     * @throws IllegalArgumentException if {@code taskKey} is empty or an option source belongs to another map
     * @throws RuntimeException if host-side input encoding fails
     */
    @Blocking
    @NotNull
    public static <I, O> IsolationResult<O> run(@NotNull final WorkerSpec spec,
            @NotNull final String taskKey,
            @NotNull final JsonCodec<I> inputCodec,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final I input,
            @NotNull final TaskOptions options,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(taskKey, "taskKey");
        Objects.requireNonNull(inputCodec, "inputCodec");
        Objects.requireNonNull(outputCodec, "outputCodec");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(cancellation, "cancellation");
        if (taskKey.isEmpty()) {
            throw new IllegalArgumentException("taskKey must not be empty");
        }
        PreparedTask.validateSources(options.sources(), sources);
        if (cancelled(cancellation)) {
            return new IsolationResult.Cancelled<>();
        }
        return runPrepared(
                spec,
                taskKey,
                inputCodec,
                outputCodec,
                input,
                options,
                sources,
                cancellation,
                null);
    }

    /**
     * Validates and encodes one run before performing any class-path lookup or process launch.
     *
     * @param <I> task input type
     * @param <O> task output type
     * @param spec worker specification
     * @param taskKey task selector
     * @param inputCodec host input encoder
     * @param outputCodec host output decoder
     * @param input task input
     * @param options task options
     * @param sources source map
     * @param cancellation cancellation token
     * @param requiredTaskClass additional task class required on the worker class path, or {@code null}
     * @return settled result
     */
    @NotNull
    private static <I, O> IsolationResult<O> runPrepared(@NotNull final WorkerSpec spec,
            @NotNull final String taskKey,
            @NotNull final JsonCodec<I> inputCodec,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final I input,
            @NotNull final TaskOptions options,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation,
            @Nullable final String requiredTaskClass) {
        final PreparedTask<O> prepared = PreparedTask.prepare(
                spec, taskKey, inputCodec, outputCodec, input, options);
        if (prepared.preflightFailure() != null) {
            return prepared.preflightFailure();
        }
        if (!spec.classPath().canLoad(spec.mainClass())) {
            return workerFailed(WorkerFailure.CLASS_NOT_FOUND, spec.mainClass(), "");
        }
        if (requiredTaskClass != null && !spec.classPath().canLoad(requiredTaskClass)) {
            return workerFailed(WorkerFailure.CLASS_NOT_FOUND, requiredTaskClass, "");
        }
        if (cancelled(cancellation)) {
            return new IsolationResult.Cancelled<>();
        }
        final WorkerLauncher.Launch launch = WorkerLauncher.launch(spec);
        if (launch instanceof WorkerLauncher.Failed failed) {
            return workerFailed(WorkerFailure.LAUNCH_FAILED, failed.detail(), "");
        }
        return runLaunched(
                ((WorkerLauncher.Started) launch).process(),
                spec.limits(),
                prepared,
                cancellation);
    }

    /**
     * Supervises ready, initialization, task execution, and complete worker teardown.
     *
     * @param <O> output type
     * @param process launched process
     * @param limits worker limits
     * @param prepared caller-thread task preparation
     * @param cancellation cancellation token
     * @return final result with post-teardown stderr for worker failures
     */
    @NotNull
    private static <O> IsolationResult<O> runLaunched(@NotNull final WorkerProcess process,
            @NotNull final IsolationLimits limits,
            @NotNull final PreparedTask<O> prepared,
            @NotNull final Cancellation cancellation) {
        final WorkerSupervisor supervisor;
        try {
            supervisor = WorkerSupervisor.start(
                    process,
                    limits,
                    WorkerSupervisor.Mode.STANDARD,
                    WorkerSupervisor.Settings.defaults());
        } catch (final RuntimeException failure) {
            return workerFailed(
                    WorkerFailure.LAUNCH_FAILED,
                    "cannot start worker supervision: " + failureDetail(failure),
                    "");
        }
        IsolationResult<O> result = null;
        boolean graceful = false;
        try {
            final long startDeadline = supervisor.deadlineAfter(limits.startTimeout());
            Ending ending = supervisor.awaitReady(startDeadline, cancellation);
            if (ending == null) {
                ending = supervisor.initialize(
                        prepared.taskKey(), prepared.config(), startDeadline, cancellation);
            }
            if (ending == null) {
                result = TaskRun.run(
                        supervisor,
                        prepared.params(),
                        prepared.outputCodec(),
                        prepared.options().sources(),
                        prepared.options().codes(),
                        prepared.options().log(),
                        prepared.deadline(),
                        cancellation);
            } else {
                result = ending.toResult();
            }
            graceful = PreparedTask.graceful(result);
        } finally {
            final boolean interruptedBeforeCleanup = Thread.interrupted();
            try {
                supervisor.teardown(graceful);
            } finally {
                final boolean interruptedDuringCleanup = Thread.interrupted();
                if (interruptedBeforeCleanup || interruptedDuringCleanup) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return PreparedTask.finalStderr(Objects.requireNonNull(result, "result"), supervisor.stderrTail());
    }

    /**
     * Tests both explicit cancellation and caller interruption without clearing interrupt status.
     *
     * @param cancellation cancellation token
     * @return {@code true} when launch must not proceed
     */
    private static boolean cancelled(@NotNull final Cancellation cancellation) {
        return cancellation.isCancelled() || Thread.currentThread().isInterrupted();
    }

    /**
     * Creates one worker-failure result.
     *
     * @param <O> output type
     * @param failure failure kind
     * @param detail deterministic detail
     * @param stderrTail bounded stderr tail
     * @return worker-failure result
     */
    @NotNull
    private static <O> IsolationResult<O> workerFailed(@NotNull final WorkerFailure failure,
            @NotNull final String detail,
            @NotNull final String stderrTail) {
        return new IsolationResult.WorkerFailed<>(failure, detail, stderrTail);
    }

    /**
     * Renders a useful failure detail.
     *
     * @param failure failure to render
     * @return message or throwable binary class name
     */
    @NotNull
    private static String failureDetail(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }

}

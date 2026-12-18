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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StdioTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.process.isolation.internal.worker.TaskLoader;
import de.splatgames.aether.nodes.process.isolation.internal.worker.WorkerArguments;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Launches the standard isolation protocol or supplies custom worker request handlers.
 *
 * <h2>Keyed standard worker</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=taskRegistryMain :
 * WorkerMain.serve(TaskRegistry.builder()
 *         .add("wordCount", WordCount::new)
 *         .build(), args);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Custom worker</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=customWorkerMain :
 * public static final class EchoWorker extends WorkerMain {
 *
 *     public EchoWorker() {
 *     }
 *
 *     @Override
 *     protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
 *         endpoint.onRequest("demo/echo", request -> {
 *             final JsonValue params = request.params();
 *             return RpcWork.async(
 *                     cancellation -> params == null ? JsonObject.empty() : params,
 *                     this.evaluationExecutor());
 *         });
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Standard worker</h2>
 * {@link #main(String[])} loads the task named by {@code aether/initialize} through a public no-argument constructor.
 * After protocol termination, it flushes and closes the process streams and halts with exit code zero so a task-created
 * non-daemon thread cannot retain the worker. Applications that prefer stable keys call
 * {@link #serve(TaskRegistry, String[])} from their own main method; serving returns after endpoint termination and
 * evaluation-executor shutdown and does not halt the calling process.
 *
 * <h2>Custom protocol</h2>
 * A subclass served through {@link #serve(WorkerMain, String[])} receives a builder after the framework has registered
 * shutdown. It registers its own methods and can schedule large-stack asynchronous work through
 * {@link #evaluationExecutor()}. Initialization and run are not registered for a custom protocol. One instance may be
 * served only once.
 *
 * <h2>Process streams and lifecycle</h2>
 * Nothing writes to {@link System#out} before serving because the stdio claim flushes it into the protocol stream. The
 * claim then directs later standard output to stderr and replaces standard input with an empty stream. Serving blocks
 * until stdin closes, transport I/O fails or the endpoint closes locally. The serving methods return and leave only
 * daemon framework threads behind. The standard {@link #main(String[])} instead halts after serving, while a custom
 * main that calls a serving method decides how its process terminates.
 *
 * <h2>Thread safety</h2>
 * Static serving operations own process-global standard streams and are not safe to invoke concurrently. A custom main
 * publishes its evaluation executor before registration; its handlers may read the executor safely afterwards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolatedTask
 * @see TaskRegistry
 */
public abstract class WorkerMain {

    /**
     * Guards the custom-main single-use lifecycle.
     */
    @NotNull
    private final AtomicBoolean served = new AtomicBoolean();

    /**
     * Evaluation executor published before custom registration.
     */
    @Nullable
    private volatile Executor executor;

    /**
     * Creates an unserved custom worker main.
     */
    protected WorkerMain() {
    }

    /**
     * Runs the standard reflective task launcher over claimed process stdio and then halts the worker normally.
     *
     * <p>After protocol termination, the process streams are flushed and closed before exit code zero is committed with
     * {@link Runtime#halt(int)}. Halting prevents a task-created non-daemon thread or shutdown hook from retaining the
     * standard worker. Applications that need return-based lifecycle control call a {@code serve} overload instead.
     *
     * @param args optional {@code --eval-stack=} and {@code --max-frame=} arguments
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws IllegalArgumentException if an argument is unknown, duplicated, malformed or out of range
     * @throws IllegalStateException if process stdio was already claimed
     */
    public static void main(@NotNull final String @NotNull [] args) {
        final ClassLoader loader = Objects.requireNonNull(WorkerMain.class.getClassLoader(), "worker class loader");
        serve(TaskLoader.reflective(loader), args, null);
        try {
            closeProcessStreams();
        } finally {
            Runtime.getRuntime().halt(0);
        }
    }

    /**
     * Runs the standard keyed-task protocol over claimed process stdio.
     *
     * @param tasks immutable task registry
     * @param args optional {@code --eval-stack=} and {@code --max-frame=} arguments
     * @throws NullPointerException if {@code tasks}, {@code args} or an argument element is {@code null}
     * @throws IllegalArgumentException if an argument is unknown, duplicated, malformed or out of range
     * @throws IllegalStateException if process stdio was already claimed
     */
    @Blocking
    public static void serve(@NotNull final TaskRegistry tasks,
            @NotNull final String @NotNull [] args) {
        Objects.requireNonNull(tasks, "tasks");
        serve(TaskLoader.of(tasks), args, null);
    }

    /**
     * Runs one custom protocol over claimed process stdio.
     *
     * <p>The framework registers shutdown before invoking {@link #register(JsonRpcEndpoint.Builder)} exactly once. A
     * duplicate registration of shutdown is rejected by the endpoint builder and propagates from serving.
     *
     * @param main single-use custom worker main
     * @param args optional {@code --eval-stack=} and {@code --max-frame=} arguments
     * @throws NullPointerException if {@code main}, {@code args} or an argument element is {@code null}
     * @throws IllegalArgumentException if an argument is invalid or custom registration duplicates a framework method
     * @throws IllegalStateException if {@code main} was served before or process stdio was already claimed
     */
    @Blocking
    public static void serve(@NotNull final WorkerMain main,
            @NotNull final String @NotNull [] args) {
        Objects.requireNonNull(main, "main");
        final WorkerArguments arguments = WorkerArguments.parse(args);
        main.beginServe();
        final MessageTransport transport = claim(arguments);
        WorkerServer.serve(transport, TaskLoader.of(TaskRegistry.builder().build()), arguments, main);
    }

    /**
     * Registers custom request and notification handlers before the endpoint is built.
     *
     * <p>{@code aether/shutdown} is already registered. Initialization and run are absent. Long-running handlers return
     * {@link de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork#async} using {@link #evaluationExecutor()}.
     *
     * @param endpoint mutable single-use endpoint builder
     * @throws NullPointerException if application registration passes a null method or handler
     * @throws IllegalArgumentException if application registration duplicates a method
     */
    @ApiStatus.OverrideOnly
    protected abstract void register(@NotNull final JsonRpcEndpoint.Builder endpoint);

    /**
     * Returns the custom worker's single large-stack evaluation executor.
     *
     * @return executor whose only platform thread is named {@code aether-worker-eval}
     * @throws IllegalStateException if called before serving begins registration
     */
    @NotNull
    protected final Executor evaluationExecutor() {
        final Executor current = this.executor;
        if (current == null) {
            throw new IllegalStateException("evaluation executor is available only while serving");
        }
        return current;
    }

    /**
     * Runs the standard protocol with one supplied loader.
     *
     * @param loader task loader
     * @param args raw process arguments
     * @param custom always {@code null}; retained to share the launch path
     */
    @Blocking
    private static void serve(@NotNull final TaskLoader loader,
            @NotNull final String @NotNull [] args,
            @Nullable final WorkerMain custom) {
        final WorkerArguments arguments = WorkerArguments.parse(args);
        final MessageTransport transport = claim(arguments);
        WorkerServer.serve(transport, loader, arguments, custom);
    }

    /**
     * Flushes and closes the process stream replacements after the protocol transport has closed its descriptors.
     *
     * <p>Closing the redirected {@link System#out} also closes its shared stderr stream. Repeating the close through
     * {@link System#err} is harmless and keeps the lifecycle explicit. Standard input is the empty replacement
     * installed by {@link StdioTransport#claim(Framing, TransportLimits)}; an unexpected close failure cannot prevent
     * worker halt.
     */
    private static void closeProcessStreams() {
        System.out.flush();
        System.err.flush();
        try {
            System.in.close();
        } catch (final IOException ignored) {
            // The protocol transport already closed the owned input descriptor.
        }
        System.out.close();
        System.err.close();
    }

    /**
     * Claims standard streams using content-length framing and the configured frame bound.
     *
     * @param arguments parsed worker arguments
     * @return owned message transport
     */
    @NotNull
    private static MessageTransport claim(@NotNull final WorkerArguments arguments) {
        final TransportLimits limits = TransportLimits.defaults()
                .withMaxMessageBytes(arguments.maxFrameBytes());
        return StdioTransport.claim(Framing.CONTENT_LENGTH, limits);
    }

    /**
     * Claims the single-use custom-main lifecycle.
     *
     * @throws IllegalStateException if this instance was already served
     */
    private void beginServe() {
        if (!this.served.compareAndSet(false, true)) {
            throw new IllegalStateException("worker main may be served only once");
        }
    }

    /**
     * Publishes the evaluation executor immediately before custom registration.
     *
     * @param executor server-owned executor
     * @throws NullPointerException if {@code executor} is {@code null}
     * @throws IllegalStateException if an executor was already published
     */
    final void bindEvaluationExecutor(@NotNull final Executor executor) {
        Objects.requireNonNull(executor, "executor");
        if (this.executor != null) {
            throw new IllegalStateException("evaluation executor is already bound");
        }
        this.executor = executor;
    }
}

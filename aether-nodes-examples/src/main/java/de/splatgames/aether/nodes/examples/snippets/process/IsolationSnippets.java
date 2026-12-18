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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.process.isolation.worker.AotCache;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.Isolation;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.LaunchWrapper;
import de.splatgames.aether.nodes.process.isolation.pool.RecyclePolicy;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerConnection;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Supplies compiled worker-task, guest-failure, registry, and custom-protocol examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IsolationSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private IsolationSnippets() {
    }

    // @formatter:off
    // @start region="isolatedTask"
    /**
     * Counts characters while charging the worker's cooperative step budget.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WordCount implements IsolatedTask<String, Integer> {

        /**
         * Creates a word-count task for the standard reflective launcher.
         */
        public WordCount() {
        }

        /**
         * Returns the string input codec.
         *
         * @return shared string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the integer result codec.
         *
         * @return shared integer codec
         */
        @NotNull
        @Override
        public JsonCodec<Integer> outputCodec() {
            return JsonCodecs.INT;
        }

        /**
         * Counts input characters while charging one step per character.
         *
         * @param input input text
         * @param context current task context
         * @return input length
         */
        @NotNull
        @Override
        public Integer run(@NotNull final String input, @NotNull final TaskContext context) {
            for (int index = 0; index < input.length(); index++) {
                context.budget().step();
            }
            return input.length();
        }
    }
    // @end
    // @formatter:on

    /**
     * Runs the word-count task in a fresh worker and extracts a successful value.
     *
     * @return the counted input length, or {@code -1} for any non-completed outcome
     */
    public static int isolationRun() {
        // @formatter:off
        // @start region="isolationRun"
        final IsolationResult<Integer> result = Isolation.run(WordCount.class, "some input");
        if (result instanceof IsolationResult.Completed<Integer> completed) {
            return completed.value();
        }
        return -1;
        // @end
        // @formatter:on
    }

    /**
     * Reuses warm workers for bounded asynchronous task submissions.
     *
     * @return the counted input length, or {@code -1} for any non-completed outcome
     * @throws InterruptedException if the bounded caller wait is interrupted
     * @throws ExecutionException if the pool rejects the task asynchronously
     * @throws TimeoutException if the task future does not settle within 30 seconds
     */
    public static int workerPool()
            throws InterruptedException, ExecutionException, TimeoutException {
        // @formatter:off
        // @start region="workerPool"
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        try (WorkerPool pool = WorkerPool.builder(spec).maxWorkers(2).build()) {
            final IsolationResult<Integer> result = pool.submit(WordCount.class, "some input")
                    .get(30, TimeUnit.SECONDS);
            if (result instanceof IsolationResult.Completed<Integer> completed) {
                return completed.value();
            }
            return -1;
        }
        // @end
        // @formatter:on
    }

    /**
     * Builds a worker specification with a managed content-keyed AOT cache.
     *
     * @param cacheDirectory operating-system cache directory
     * @return immutable worker specification
     * @throws NullPointerException if {@code cacheDirectory} is {@code null}
     * @throws IllegalArgumentException if {@code cacheDirectory} is not on the default file system
     */
    @NotNull
    public static WorkerSpec aotCacheSpec(@NotNull final Path cacheDirectory) {
        // @formatter:off
        // @start region="aotCacheSpec"
        return WorkerSpec.java().classPath(ClassPath.current())
                .aotCache(AotCache.managed(cacheDirectory)).build();
        // @end
        // @formatter:on
    }

    /**
     * Combines task-count, age, and used-heap recycling thresholds.
     *
     * @return immutable combined policy
     */
    @NotNull
    public static RecyclePolicy recyclePolicy() {
        // @formatter:off
        // @start region="recyclePolicy"
        return RecyclePolicy.afterTasks(500)
                .orAge(Duration.ofMinutes(10))
                .orHeapAbove(0.7);
        // @end
        // @formatter:on
    }

    /**
     * Describes every frozen isolation outcome with an exhaustive switch.
     *
     * @param result isolation outcome
     * @return short outcome description
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    public static String isolationResultSwitch(@NotNull final IsolationResult<Integer> result) {
        // @formatter:off
        // @start region="isolationResultSwitch"
        return switch (result) {
            case IsolationResult.Completed<Integer> completed -> "completed " + completed.value();
            case IsolationResult.GuestFailure<Integer> _ -> "guest failure";
            case IsolationResult.BudgetExceeded<Integer> exceeded -> "budget " + exceeded.kind();
            case IsolationResult.LimitExceeded<Integer> exceeded -> "limit " + exceeded.limit();
            case IsolationResult.Cancelled<Integer> _ -> "cancelled";
            case IsolationResult.WorkerFailed<Integer> failed -> "worker " + failed.failure();
        };
        // @end
        // @formatter:on
    }

    /**
     * Builds a worker specification with a larger heap and Serial GC.
     *
     * @return immutable worker specification
     */
    @NotNull
    public static WorkerSpec workerSpec() {
        // @formatter:off
        // @start region="workerSpec"
        return WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(IsolationLimits.defaults().withHeapBytes(512L << 20))
                .jvmFlags("-XX:+UseSerialGC")
                .build();
        // @end
        // @formatter:on
    }

    /**
     * Builds a Bubblewrap prefix that adds filesystem and network confinement.
     *
     * @return immutable launch wrapper
     */
    @NotNull
    public static LaunchWrapper launchWrapper() {
        // @formatter:off
        // @start region="launchWrapper"
        return LaunchWrapper.command(
                "bwrap",
                "--ro-bind", "/", "/",
                "--unshare-net",
                "--die-with-parent",
                "--");
        // @end
        // @formatter:on
    }

    /**
     * Reports a located guest error and transfers to the guest-failure outcome.
     *
     * @param context current task context
     * @param length desired source prefix length
     * @return never returns normally
     */
    @NotNull
    public static Integer rejectInput(@NotNull final TaskContext context, final int length) {
        // @formatter:off
        // @start region="guestFailure"
        final int end = Math.min(length, context.source("main").length());
        context.diagnostics().emit(Diagnostic.error(
                context.source("main").span(0, end), "invalid input"));
        return context.fail();
        // @end
        // @formatter:on
    }

    /**
     * Serves stable task keys from an application main method.
     *
     * @param args worker resource-bound arguments
     */
    public static void taskRegistryMain(@NotNull final String @NotNull [] args) {
        // @formatter:off
        // @start region="taskRegistryMain"
        WorkerMain.serve(TaskRegistry.builder()
                .add("wordCount", WordCount::new)
                .build(), args);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="customWorkerMain"
    /**
     * Evaluates one custom echo request on the large-stack executor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class EchoWorker extends WorkerMain {

        /**
         * Creates a custom worker main.
         */
        public EchoWorker() {
        }

        /**
         * Registers the custom echo request.
         *
         * @param endpoint worker endpoint builder
         */
        @Override
        protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
            endpoint.onRequest("demo/echo", request -> {
                final JsonValue params = request.params();
                return RpcWork.async(
                        cancellation -> params == null ? JsonObject.empty() : params,
                        this.evaluationExecutor());
            });
        }
    }
    // @end
    // @formatter:on

    /**
     * Starts the custom echo worker on the process standard streams.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class EchoWorkerMain {

        /**
         * Prevents construction of the entry-point namespace.
         */
        private EchoWorkerMain() {
        }

        /**
         * Serves the custom echo protocol until the host closes the connection.
         *
         * @param args worker resource-bound arguments
         */
        public static void main(@NotNull final String @NotNull [] args) {
            WorkerMain.serve(new EchoWorker(), args);
        }
    }

    /**
     * Opens a supervised raw connection and performs one bounded echo request.
     *
     * @return echoed empty JSON object
     * @throws InterruptedException if the bounded caller wait is interrupted
     * @throws ExecutionException if worker startup or request processing fails
     * @throws TimeoutException if the exposed future does not settle within ten seconds
     */
    @NotNull
    public static JsonValue workerConnection()
            throws InterruptedException, ExecutionException, TimeoutException {
        // @formatter:off
        // @start region="workerConnection"
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .mainClass(EchoWorkerMain.class.getName())
                .build();
        try (WorkerConnection connection = WorkerConnection.start(spec, Cancellation.none())) {
            return connection.request(
                    "demo/echo", JsonObject.empty(), Duration.ofSeconds(5))
                    .get(10, TimeUnit.SECONDS);
        }
        // @end
        // @formatter:on
    }

    /**
     * Builds the example registry without claiming process streams.
     *
     * @return immutable registry containing the word-count task
     */
    @NotNull
    public static TaskRegistry registry() {
        return TaskRegistry.builder().add("wordCount", WordCount::new).build();
    }
}

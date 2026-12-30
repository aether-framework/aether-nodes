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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Describes how an incoming request produces its one protocol response.
 *
 * <h2>Asynchronous cancellation</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cancelOutgoing :
 * final CountDownLatch started = new CountDownLatch(1);
 * final InMemoryTransport.Pair pair = InMemoryTransport.pair();
 * try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
 *         .onRequest("index", request -> RpcWork.async(cancellation -> {
 *             started.countDown();
 *             while (true) {
 *                 cancellation.checkCancelled();
 *                 Thread.onSpinWait();
 *             }
 *         }))
 *         .build();
 *      JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
 *     server.start();
 *     client.start();
 *     final OutgoingRequest call = client.request("index", null);
 *     if (!started.await(5, TimeUnit.SECONDS)) {
 *         return "the task did not start";
 *     }
 *     call.cancel();
 *     final RpcResponse response = call.finalResponse().get(5, TimeUnit.SECONDS);
 *     final RpcError error = response.error();
 *     return call.result().isCancelled() + " " + (error == null ? "no error" : String.valueOf(error.code()));
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>An immediate result or error is answered on the ordered dispatcher. An asynchronous task runs after acquiring the
 * endpoint's work permit, normally on a virtual thread. With an executor, the permit-holding virtual thread submits a
 * {@link java.util.concurrent.FutureTask} and waits for it; a direct executor is valid, and rejection becomes an
 * internal-error response traced as {@code AN0948}. The executor must run an accepted command eventually or reject it.
 * Cancellation before it starts cancels the command and answers cancellation; a running task receives the request
 * cancellation token.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RequestHandler
 */
public final class RpcWork {

    /**
     * Distinguishes the three immutable work alternatives.
     */
    @NotNull
    private final Kind kind;

    /**
     * Immediate result for {@link Kind#RESULT}, otherwise {@code null}.
     */
    @Nullable
    private final JsonValue result;

    /**
     * Immediate error for {@link Kind#ERROR}, otherwise {@code null}.
     */
    @Nullable
    private final RpcError error;

    /**
     * Asynchronous task for {@link Kind#ASYNC}, otherwise {@code null}.
     */
    @Nullable
    private final RpcTask task;

    /**
     * Optional application executor for asynchronous work.
     */
    @Nullable
    private final Executor executor;

    /**
     * Action that runs once the result is on its way to the peer, or {@code null}.
     *
     * @since 0.2.0
     */
    @Nullable
    private final Runnable followUp;

    /**
     * Creates one validated work alternative.
     *
     * @param kind the alternative discriminator
     * @param result the immediate result, or {@code null}
     * @param error the immediate error, or {@code null}
     * @param task the asynchronous task, or {@code null}
     * @param executor the optional task executor
     * @param followUp the action after the result, or {@code null}
     */
    private RpcWork(@NotNull final Kind kind,
            @Nullable final JsonValue result,
            @Nullable final RpcError error,
            @Nullable final RpcTask task,
            @Nullable final Executor executor,
            @Nullable final Runnable followUp) {
        this.kind = kind;
        this.result = result;
        this.error = error;
        this.task = task;
        this.executor = executor;
        this.followUp = followUp;
    }

    /**
     * Creates an immediate successful response.
     *
     * @param result the result value, or {@code null} for JSON null
     * @return new immediate result work
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static RpcWork result(@Nullable final JsonValue result) {
        return new RpcWork(Kind.RESULT, result == null ? JsonNull.INSTANCE : result, null, null, null, null);
    }

    /**
     * Creates an immediate error response.
     *
     * @param error the protocol error
     * @return new immediate error work
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static RpcWork error(@NotNull final RpcError error) {
        return new RpcWork(Kind.ERROR, null, Objects.requireNonNull(error, "error"), null, null, null);
    }

    /**
     * Creates asynchronous work executed on an endpoint virtual thread.
     *
     * @param task the cancellable task
     * @return new asynchronous work
     * @throws NullPointerException if {@code task} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static RpcWork async(@NotNull final RpcTask task) {
        return new RpcWork(Kind.ASYNC, null, null, Objects.requireNonNull(task, "task"), null, null);
    }

    /**
     * Creates asynchronous work submitted to a caller-supplied executor after acquiring an endpoint work
     * permit.
     *
     * <p>The permit-holding virtual thread waits for the submitted task. An executor that runs commands inline is
     * valid.
     * This form supports a dedicated platform thread with a deliberately large stack while retaining endpoint
     * cancellation and response isolation.
     *
     * @param task the cancellable task
     * @param executor the executor that runs the task body
     * @return new executor-backed asynchronous work
     * @throws NullPointerException if {@code task} or {@code executor} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static RpcWork async(@NotNull final RpcTask task, @NotNull final Executor executor) {
        return new RpcWork(
                Kind.ASYNC,
                null,
                null,
                Objects.requireNonNull(task, "task"),
                Objects.requireNonNull(executor, "executor"),
                null);
    }

    /**
     * Returns the same work with an action that runs after its result was handed to the transport.
     *
     * <p>A message that the action sends reaches the peer behind the response. The action runs on the thread that
     * answered, and never after an error, a cancellation or the end of the endpoint. It should not block. The answer is
     * on its way already, so an exception of the action changes nothing.
     *
     * @param action the action to run at most once for each response
     * @return new work with this action instead of an earlier one
     * @throws NullPointerException if {@code action} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    @ApiStatus.Internal
    @Contract(value = "_ -> new", pure = true)
    public RpcWork withFollowUp(@NotNull final Runnable action) {
        return new RpcWork(this.kind, this.result, this.error, this.task, this.executor,
                Objects.requireNonNull(action, "action"));
    }

    /**
     * Reports whether the work contains an immediate result.
     *
     * @return {@code true} only for result work
     */
    boolean isResult() {
        return this.kind == Kind.RESULT;
    }

    /**
     * Reports whether the work contains an immediate protocol error.
     *
     * @return {@code true} only for error work
     */
    boolean isError() {
        return this.kind == Kind.ERROR;
    }

    /**
     * Returns the immediate result retained by result work.
     *
     * @return the result, or {@code null} for another alternative
     */
    @Nullable
    JsonValue resultValue() {
        return this.result;
    }

    /**
     * Returns the protocol error retained by error work.
     *
     * @return the error, or {@code null} for another alternative
     */
    @Nullable
    RpcError errorValue() {
        return this.error;
    }

    /**
     * Returns the task retained by asynchronous work.
     *
     * @return the task, or {@code null} for another alternative
     */
    @Nullable
    RpcTask task() {
        return this.task;
    }

    /**
     * Returns the optional application executor for asynchronous work.
     *
     * @return the executor, or {@code null} for endpoint virtual-thread execution
     */
    @Nullable
    Executor executor() {
        return this.executor;
    }

    /**
     * Returns the action that runs after the result.
     *
     * @return the action, or {@code null} when nothing follows
     * @since 0.2.0
     */
    @Nullable
    Runnable followUp() {
        return this.followUp;
    }

    /**
     * Renders the work alternative without evaluating or exposing its result value.
     *
     * @return a bounded alternative summary
     */
    @NotNull
    @Override
    public String toString() {
        return switch (this.kind) {
            case RESULT -> "RpcWork[result]";
            case ERROR -> "RpcWork[error " + Objects.requireNonNull(this.error, "error").code() + "]";
            case ASYNC -> this.executor == null ? "RpcWork[async]" : "RpcWork[async on executor]";
        };
    }

    /**
     * Enumerates the closed internal work alternatives.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * Immediate successful result.
         */
        RESULT,

        /**
         * Immediate protocol error.
         */
        ERROR,

        /**
         * Cancellable asynchronous task.
         */
        ASYNC
    }
}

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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.LockSupport;

/**
 * Supplies public nested task classes for in-process and reflective worker tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Tasks {

    /**
     * Start signal for a currently selected control operation.
     */
    @NotNull
    private static volatile CountDownLatch started = new CountDownLatch(0);

    /**
     * Start signal for the queued-operation cancellation assertion.
     */
    @NotNull
    private static volatile CountDownLatch queuedStarted = new CountDownLatch(0);

    /**
     * Release flag for the deliberately uncooperative control operation.
     */
    private static volatile boolean stopIgnoring;

    /**
     * Completion signal for a log append attempted after endpoint closure.
     */
    @NotNull
    private static volatile CountDownLatch loggedAfterPeerClosure = new CountDownLatch(0);

    /**
     * Context retained by the failure-finalization fixture.
     */
    @Nullable
    private static volatile TaskContext capturedContext;

    /**
     * Prevents construction of the fixture namespace.
     */
    private Tasks() {
    }

    /**
     * Resets cross-thread control state for one test.
     */
    public static void resetControl() {
        started = new CountDownLatch(1);
        queuedStarted = new CountDownLatch(1);
        loggedAfterPeerClosure = new CountDownLatch(1);
        stopIgnoring = false;
        capturedContext = null;
    }

    /**
     * Returns the current operation-start latch.
     *
     * @return latch with count one after reset
     */
    @NotNull
    public static CountDownLatch started() {
        return started;
    }

    /**
     * Returns the queued-operation start latch.
     *
     * @return latch that remains nonzero when queued work is cancelled before start
     */
    @NotNull
    public static CountDownLatch queuedStarted() {
        return queuedStarted;
    }

    /**
     * Releases a deliberately cancellation-ignoring operation.
     */
    public static void stopIgnoring() {
        stopIgnoring = true;
    }

    /**
     * Returns the completion signal for a post-closure log append.
     *
     * @return latch counted down after the append returns
     */
    @NotNull
    public static CountDownLatch loggedAfterPeerClosure() {
        return loggedAfterPeerClosure;
    }

    /**
     * Returns the context retained immediately before a fixture task failure.
     *
     * @return captured context
     * @throws NullPointerException if the capture operation did not run
     */
    @NotNull
    public static TaskContext capturedContext() {
        return Objects.requireNonNull(capturedContext, "capturedContext");
    }

    /**
     * Multi-operation task used to exercise the standard worker boundary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class FixtureTask implements IsolatedTask<JsonValue, JsonValue> {

        /**
         * Public no-argument constructor used by the reflective launcher.
         */
        public FixtureTask() {
        }

        /**
         * Returns the raw immutable JSON input codec.
         *
         * @return raw codec
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> inputCodec() {
            return JsonCodecs.RAW;
        }

        /**
         * Returns the raw immutable JSON output codec.
         *
         * @return raw codec
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> outputCodec() {
            return JsonCodecs.RAW;
        }

        /**
         * Executes the operation named by the input object's {@code op} member.
         *
         * @param input operation object
         * @param context current task context
         * @return operation-specific JSON value
         * @throws Exception if logging reports an impossible append failure
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public JsonValue run(@NotNull final JsonValue input, @NotNull final TaskContext context) throws Exception {
            final JsonObject object = JsonFields.requireObject(input);
            final String operation = JsonFields.require(object, "op", JsonCodecs.STRING);
            return switch (operation) {
                case "echo" -> JsonFields.require(object, "value", JsonCodecs.RAW);
                case "fail" -> this.fail(context, false);
                case "swallowFail" -> this.fail(context, true);
                case "exceed" -> context.exceeded(BudgetKind.valueOf(
                        JsonFields.require(object, "kind", JsonCodecs.STRING)));
                case "budget" -> throw context.budget().exhaust(BudgetDimension.valueOf(
                        JsonFields.require(object, "dimension", JsonCodecs.STRING)));
                case "budgetSteps" -> this.exhaustSteps(context);
                case "bug" -> throw new IllegalStateException("boom");
                case "markerBug" -> throw markerFailure();
                case "captureBug" -> this.captureAndFail(context);
                case "vme" -> throw new StackOverflowError("fixture overflow");
                case "cancelled" -> throw CancelledException.shared();
                case "null" -> null;
                case "cancel" -> this.spinUntilCancelled(context);
                case "ignore" -> this.spinIgnoringCancellation(context);
                case "logAfterPeerClosure" -> this.logAfterPeerClosure(context);
                case "queued" -> this.markQueued();
                case "thread" -> this.recordThread();
                case "context" -> this.recordContext(context);
                case "unknownSource" -> this.unknownSource(context);
                case "log" -> this.log(context, JsonFields.require(object, "count", JsonCodecs.INT));
                case "diagnostics" -> this.diagnostics(context,
                        JsonFields.require(object, "count", JsonCodecs.INT));
                case "systemOut" -> this.writeSystemOut();
                case "nonDaemonThread" -> this.startNonDaemonThread();
                default -> throw new IllegalArgumentException("unknown fixture operation " + operation);
            };
        }

        /**
         * Reports one located diagnostic and optionally catches the internal control transfer.
         */
        @NotNull
        private JsonValue fail(@NotNull final TaskContext context, final boolean swallow) {
            context.diagnostics().emit(Diagnostic.error(context.source("main").span(0, 1), "guest failure"));
            if (!swallow) {
                return context.fail();
            }
            try {
                return context.fail();
            } catch (final RuntimeException ignored) {
                return new JsonString("swallowed");
            }
        }

        /**
         * Charges enough steps to exceed a ten-step test budget.
         */
        @NotNull
        private JsonValue exhaustSteps(@NotNull final TaskContext context) {
            for (int index = 0; index < 11; index++) {
                context.budget().step();
            }
            return JsonNull.INSTANCE;
        }

        /**
         * Retains the context and throws a task implementation failure.
         */
        @NotNull
        private JsonValue captureAndFail(@NotNull final TaskContext context) {
            capturedContext = context;
            throw new IllegalStateException("captured failure");
        }

        /**
         * Polls context cancellation until the endpoint requests it.
         */
        @NotNull
        private JsonValue spinUntilCancelled(@NotNull final TaskContext context) {
            started.countDown();
            while (true) {
                context.cancellation().checkCancelled();
                Thread.onSpinWait();
            }
        }

        /**
         * Ignores cancellation until the test releases the static flag.
         */
        @NotNull
        private JsonValue spinIgnoringCancellation(@NotNull final TaskContext context) throws Exception {
            context.log().append("x".repeat(TaskLog.FLUSH_CHARS));
            started.countDown();
            while (!stopIgnoring) {
                Thread.onSpinWait();
            }
            return JsonNull.INSTANCE;
        }

        /**
         * Appends a full log chunk after the test closes the peer and proves sender failure stays inside the log.
         *
         * @param context current task context
         * @return JSON null after the append returns
         * @throws Exception if the append contract fails
         */
        @NotNull
        private JsonValue logAfterPeerClosure(@NotNull final TaskContext context) throws Exception {
            started.countDown();
            while (!stopIgnoring) {
                Thread.onSpinWait();
            }
            context.log().append("x".repeat(TaskLog.FLUSH_CHARS));
            loggedAfterPeerClosure.countDown();
            return JsonNull.INSTANCE;
        }

        /**
         * Records that queued work unexpectedly started.
         */
        @NotNull
        private JsonValue markQueued() {
            queuedStarted.countDown();
            return JsonNull.INSTANCE;
        }

        /**
         * Records evaluation-thread properties after deep recursion.
         */
        @NotNull
        private JsonValue recordThread() {
            final Thread thread = Thread.currentThread();
            final int reached = recurse(200_000);
            return JsonObject.builder()
                    .put("name", thread.getName())
                    .put("daemon", thread.isDaemon())
                    .put("depth", reached)
                    .build();
        }

        /**
         * Returns stable context values for direct assertions.
         */
        @NotNull
        private JsonValue recordContext(@NotNull final TaskContext context) {
            final List<JsonValue> keys = new ArrayList<>();
            for (final String key : context.sourceKeys()) {
                keys.add(new JsonString(key));
            }
            return JsonObject.builder()
                    .put("deadlineMillis", context.deadline().toMillis())
                    .put("steps", context.isolationBudget().steps())
                    .put("sourceKeys", JsonArray.of(keys))
                    .put("sameLineage", context.source("main").map() == context.source("other").map())
                    .put("config", context.config())
                    .build();
        }

        /**
         * Exercises the context's stable unknown-source failure.
         */
        @NotNull
        private JsonValue unknownSource(@NotNull final TaskContext context) {
            return new JsonString(context.source("missing").name());
        }

        /**
         * Appends the requested count of log units.
         */
        @NotNull
        private JsonValue log(@NotNull final TaskContext context, final int count) throws Exception {
            context.log().append("x".repeat(count));
            return JsonNumber.of(count);
        }

        /**
         * Emits the requested count of distinct errors.
         */
        @NotNull
        private JsonValue diagnostics(@NotNull final TaskContext context, final int count) {
            for (int index = 0; index < count; index++) {
                context.diagnostics().emit(Diagnostic.error(
                        context.source("main").span(0, 1), "diagnostic " + index));
            }
            return JsonNumber.of(count);
        }

        /**
         * Writes enough lines to prove standard output is redirected away from the protocol.
         */
        @NotNull
        private JsonValue writeSystemOut() {
            for (int index = 0; index < 1_000; index++) {
                System.out.println("worker-out-" + index);
            }
            return JsonNull.INSTANCE;
        }

        /**
         * Starts a parked non-daemon thread that only process termination can end.
         */
        @NotNull
        private JsonValue startNonDaemonThread() {
            Thread.ofPlatform()
                    .name("fixture-non-daemon")
                    .daemon(false)
                    .start(() -> {
                        while (true) {
                            LockSupport.park();
                        }
                    });
            return JsonNull.INSTANCE;
        }

        /**
         * Recurses to a fixed depth on the large-stack evaluation thread.
         */
        private static int recurse(final int remaining) {
            if (remaining == 0) {
                return 0;
            }
            return 1 + recurse(remaining - 1);
        }
    }

    /**
     * Task whose selected codec exhausts a budget signal rather than reporting a guest outcome.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BudgetCodecTask implements IsolatedTask<JsonValue, JsonValue> {

        /**
         * Whether input decoding rather than output encoding throws the fixture signal.
         */
        private final boolean input;

        /**
         * Selects the codec boundary that throws the fixture signal.
         *
         * @param input whether input decoding throws
         */
        public BudgetCodecTask(final boolean input) {
            this.input = input;
        }

        /**
         * Returns a throwing or raw input codec according to the selected boundary.
         *
         * @return selected input codec
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> inputCodec() {
            return this.input ? BudgetCodec.INSTANCE : JsonCodecs.RAW;
        }

        /**
         * Returns a raw or throwing output codec according to the selected boundary.
         *
         * @return selected output codec
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> outputCodec() {
            return this.input ? JsonCodecs.RAW : BudgetCodec.INSTANCE;
        }

        /**
         * Returns the unchanged raw value when the selected codec permits the boundary.
         *
         * @param input decoded value
         * @param context current task context
         * @return unchanged raw value
         */
        @NotNull
        @Override
        public JsonValue run(@NotNull final JsonValue input, @NotNull final TaskContext context) {
            return input;
        }
    }

    /**
     * Throws a core budget signal from either codec direction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum BudgetCodec implements JsonCodec<JsonValue> {

        /**
         * Sole immutable fixture instance.
         */
        INSTANCE;

        /**
         * Throws the fixture signal instead of encoding a value.
         *
         * @param value value to encode
         * @return never returns normally
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final JsonValue value) {
            throw new BudgetExceededException(BudgetDimension.STEPS, 1, "codec");
        }

        /**
         * Throws the fixture signal instead of decoding a value.
         *
         * @param json JSON value to decode
         * @return never returns normally
         */
        @NotNull
        @Override
        public JsonValue decode(@NotNull final JsonValue json) {
            throw new BudgetExceededException(BudgetDimension.STEPS, 1, "codec");
        }
    }

    /**
     * Task whose input-codec accessor fails before decoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BrokenInputCodecTask implements IsolatedTask<JsonValue, JsonValue> {

        /**
         * Public no-argument constructor.
         */
        public BrokenInputCodecTask() {
        }

        /**
         * Throws the fixture failure.
         *
         * @return never returns normally
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> inputCodec() {
            throw new IllegalStateException("input codec");
        }

        /**
         * Returns the raw output codec.
         *
         * @return raw codec
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> outputCodec() {
            return JsonCodecs.RAW;
        }

        /**
         * Returns an unreachable JSON null.
         *
         * @param input decoded input
         * @param context task context
         * @return JSON null
         */
        @NotNull
        @Override
        public JsonValue run(@NotNull final JsonValue input, @NotNull final TaskContext context) {
            return JsonNull.INSTANCE;
        }
    }

    /**
     * Task whose output-codec accessor fails after execution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BrokenOutputCodecTask implements IsolatedTask<JsonValue, JsonValue> {

        /**
         * Public no-argument constructor.
         */
        public BrokenOutputCodecTask() {
        }

        /**
         * Returns the raw input codec.
         *
         * @return raw codec
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> inputCodec() {
            return JsonCodecs.RAW;
        }

        /**
         * Throws the fixture failure.
         *
         * @return never returns normally
         */
        @NotNull
        @Override
        public JsonCodec<JsonValue> outputCodec() {
            throw new IllegalStateException("output codec");
        }

        /**
         * Returns JSON null for the failing output codec.
         *
         * @param input decoded input
         * @param context task context
         * @return JSON null
         */
        @NotNull
        @Override
        public JsonValue run(@NotNull final JsonValue input, @NotNull final TaskContext context) {
            return JsonNull.INSTANCE;
        }
    }

    /**
     * Creates a failure whose message, cause and suppressed exception all carry a marker text.
     *
     * @return marked failure
     * @since 0.2.0
     */
    @NotNull
    private static IllegalStateException markerFailure() {
        final IllegalStateException failure = new IllegalStateException(
                "marker-7f3a", new IllegalArgumentException("marker-7f3a cause"));
        failure.addSuppressed(new UnsupportedOperationException("marker-7f3a suppressed"));
        return failure;
    }
}

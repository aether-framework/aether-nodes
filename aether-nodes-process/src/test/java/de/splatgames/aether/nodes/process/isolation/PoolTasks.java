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

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Supplies deterministic tasks and gates for in-process and child-JVM pool tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PoolTasks {

    /**
     * Named task gates shared by in-process worker servers.
     */
    @NotNull
    private static final ConcurrentHashMap<String, Gate> GATES = new ConcurrentHashMap<>();

    /**
     * Run-start order observed across worker evaluation threads.
     */
    @NotNull
    private static final CopyOnWriteArrayList<String> START_ORDER = new CopyOnWriteArrayList<>();

    /**
     * Stable task-instance ids used to prove worker reuse.
     */
    @NotNull
    private static final AtomicInteger NEXT_IDENTITY = new AtomicInteger();

    /**
     * Prevents construction of the fixture namespace.
     */
    private PoolTasks() {
    }

    /**
     * Clears in-process static fixture state between tests.
     */
    public static void reset() {
        GATES.clear();
        START_ORDER.clear();
        NEXT_IDENTITY.set(0);
    }

    /**
     * Returns or creates one named gate.
     *
     * @param name non-null gate name
     * @return shared gate
     */
    @NotNull
    public static Gate gate(@NotNull final String name) {
        return GATES.computeIfAbsent(Objects.requireNonNull(name, "name"), ignored -> new Gate());
    }

    /**
     * Returns an immutable snapshot of gate-task starts.
     *
     * @return start names in observation order
     */
    @NotNull
    public static List<String> startOrder() {
        return List.copyOf(START_ORDER);
    }

    /**
     * Blocks one run behind a named bounded gate while polling cancellation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class GateTask implements IsolatedTask<String, String> {

        /**
         * Public no-argument constructor used by task loading.
         */
        public GateTask() {
        }

        /**
         * Returns the gate-name codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the echoed gate-name codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Records start, waits in one-millisecond slices, and echoes the released gate name.
         *
         * @param input gate name
         * @param context task context
         * @return released gate name
         * @throws InterruptedException if the evaluation thread is interrupted
         * @throws IllegalStateException if the five-second fixture bound elapses
         */
        @NotNull
        @Override
        public String run(@NotNull final String input,
                @NotNull final TaskContext context) throws InterruptedException {
            final Gate gate = gate(input);
            START_ORDER.add(input);
            gate.started.countDown();
            for (int slice = 0; slice < 5_000; slice++) {
                context.cancellation().checkCancelled();
                if (gate.release.await(1L, TimeUnit.MILLISECONDS)) {
                    return input;
                }
            }
            throw new IllegalStateException("gate was not released within five seconds: " + input);
        }
    }

    /**
     * Returns an id allocated when the worker constructs its task instance.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class IdentityTask implements IsolatedTask<String, Integer> {

        /**
         * Worker-local identity allocated at initialization.
         */
        private final int identity = NEXT_IDENTITY.incrementAndGet();

        /**
         * Public no-argument constructor used by task loading.
         */
        public IdentityTask() {
        }

        /**
         * Returns the ignored string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the identity output codec.
         *
         * @return integer codec
         */
        @NotNull
        @Override
        public JsonCodec<Integer> outputCodec() {
            return JsonCodecs.INT;
        }

        /**
         * Returns the stable task-instance id.
         *
         * @param input ignored input
         * @param context current context
         * @return worker-local task-instance id
         */
        @NotNull
        @Override
        public Integer run(@NotNull final String input, @NotNull final TaskContext context) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(context, "context");
            return this.identity;
        }
    }

    /**
     * Returns the current operating-system process id.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class PidTask implements IsolatedTask<String, Long> {

        /**
         * Public no-argument constructor used by task loading.
         */
        public PidTask() {
        }

        /**
         * Returns the ignored string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the process-id output codec.
         *
         * @return long codec
         */
        @NotNull
        @Override
        public JsonCodec<Long> outputCodec() {
            return JsonCodecs.LONG;
        }

        /**
         * Returns the worker process id.
         *
         * @param input ignored input
         * @param context current context
         * @return current process id
         */
        @NotNull
        @Override
        public Long run(@NotNull final String input, @NotNull final TaskContext context) {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(context, "context");
            return ProcessHandle.current().pid();
        }
    }

    /**
     * Coordinates one started task and its explicit release.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Gate {

        /**
         * Signals that evaluation entered the gate.
         */
        @NotNull
        private final CountDownLatch started = new CountDownLatch(1);

        /**
         * Releases the task.
         */
        @NotNull
        private final CountDownLatch release = new CountDownLatch(1);

        /**
         * Creates one closed gate.
         */
        private Gate() {
        }

        /**
         * Waits boundedly for the task to enter the gate.
         *
         * @param timeout positive wait
         * @return {@code true} when start was observed
         * @throws InterruptedException if the caller is interrupted
         */
        public boolean awaitStarted(@NotNull final java.time.Duration timeout) throws InterruptedException {
            return this.started.await(timeout.toNanos(), TimeUnit.NANOSECONDS);
        }

        /**
         * Releases every task waiting on the named gate.
         */
        public void release() {
            this.release.countDown();
        }
    }
}

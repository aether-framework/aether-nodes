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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Supplies deterministic probe results keyed by executable file name and exact arguments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FakeProbeRunner implements ProbeRunner {

    /**
     * Configured response sequences.
     */
    @NotNull
    private final Map<Key, Responses> responses = new ConcurrentHashMap<>();

    /**
     * Invocation counts by exact key.
     */
    @NotNull
    private final Map<Key, AtomicInteger> counts = new ConcurrentHashMap<>();

    /**
     * Optional exact key held for concurrency tests.
     */
    @Nullable
    private volatile Key blockedKey;

    /**
     * Signals entry into the optional blocked run.
     */
    @Nullable
    private volatile CountDownLatch entered;

    /**
     * Releases the optional blocked run.
     */
    @Nullable
    private volatile CountDownLatch release;

    /**
     * Configures one stable response for all calls to an exact key.
     *
     * @param program executable file name
     * @param arguments exact arguments
     * @param result response
     */
    void respond(@NotNull final String program,
            @NotNull final List<String> arguments,
            @NotNull final ProbeRun result) {
        this.respondSequence(program, arguments, List.of(result));
    }

    /**
     * Configures responses in call order, repeating the final response after the sequence is exhausted.
     *
     * @param program executable file name
     * @param arguments exact arguments
     * @param results non-empty response sequence
     */
    void respondSequence(@NotNull final String program,
            @NotNull final List<String> arguments,
            @NotNull final List<ProbeRun> results) {
        this.responses.put(new Key(program, arguments), new Responses(results));
    }

    /**
     * Holds one exact run between two caller-owned latches.
     *
     * @param program executable file name
     * @param arguments exact arguments
     * @param entered latch decremented on entry
     * @param release latch awaited for at most sixty seconds
     */
    void block(@NotNull final String program,
            @NotNull final List<String> arguments,
            @NotNull final CountDownLatch entered,
            @NotNull final CountDownLatch release) {
        this.blockedKey = new Key(program, arguments);
        this.entered = entered;
        this.release = release;
    }

    /**
     * Returns the number of runs for an exact key.
     *
     * @param program executable file name
     * @param arguments exact arguments
     * @return non-negative invocation count
     */
    int count(@NotNull final String program, @NotNull final List<String> arguments) {
        final AtomicInteger count = this.counts.get(new Key(program, arguments));
        return count == null ? 0 : count.get();
    }

    /**
     * Returns the total number of process runs.
     *
     * @return sum across keys
     */
    int totalCount() {
        int total = 0;
        for (final AtomicInteger count : this.counts.values()) {
            total += count.get();
        }
        return total;
    }

    /**
     * Returns the configured response after optional bounded blocking.
     *
     * @param command immutable command
     * @param limits execution limits whose zero capture policy is reflected in the fake result
     * @param cancellation token checked before and after a blocked wait
     * @return configured result
     */
    @NotNull
    @Override
    public ProbeRun run(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(limits, "limits");
        cancellation.checkCancelled();
        final Path path = Path.of(command.program());
        final Path fileName = path.getFileName();
        final String program = fileName == null ? command.program() : fileName.toString();
        final Key key = new Key(program, command.arguments());
        this.counts.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
        if (key.equals(this.blockedKey)) {
            final CountDownLatch enteredLatch = Objects.requireNonNull(this.entered, "entered");
            final CountDownLatch releaseLatch = Objects.requireNonNull(this.release, "release");
            enteredLatch.countDown();
            try {
                if (!releaseLatch.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("fake probe release did not arrive within sixty seconds");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                return new ProbeRun(ProbeRun.Status.CANCELLED, -1, "", "", "");
            }
            cancellation.checkCancelled();
        }
        final Responses configured = this.responses.get(key);
        if (configured == null) {
            return new ProbeRun(ProbeRun.Status.FAILED_TO_START, -1, "", "", "unconfigured fake probe");
        }
        final ProbeRun result = configured.next();
        if (limits.capture().headBytes() == 0 && limits.capture().tailBytes() == 0) {
            return new ProbeRun(result.status(), result.exitCode(), "", "", result.detail());
        }
        return result;
    }

    /**
     * Keys exact fake runs without retaining the command object.
     *
     * @param program executable file name
     * @param arguments exact immutable arguments
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(@NotNull String program, @NotNull List<String> arguments) {

        /**
         * Snapshots exact arguments.
         *
         * @throws NullPointerException if a component or argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Key {
            Objects.requireNonNull(program, "program");
            arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        }
    }

    /**
     * Advances through a finite result sequence and then repeats its final value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Responses {

        /**
         * Non-empty immutable response sequence.
         */
        @NotNull
        private final List<ProbeRun> values;

        /**
         * Next sequence offset.
         */
        @NotNull
        private final AtomicInteger index = new AtomicInteger();

        /**
         * Copies a non-empty sequence.
         *
         * @param values response sequence
         * @throws NullPointerException if the list or an element is {@code null}
         * @throws IllegalArgumentException if the list is empty
         */
        private Responses(@NotNull final List<ProbeRun> values) {
            this.values = List.copyOf(Objects.requireNonNull(values, "values"));
            if (this.values.isEmpty()) {
                throw new IllegalArgumentException("values must not be empty");
            }
        }

        /**
         * Returns the next response or repeats the final response.
         *
         * @return configured immutable result
         */
        @NotNull
        private ProbeRun next() {
            final int offset = Math.min(this.index.getAndIncrement(), this.values.size() - 1);
            return this.values.get(offset);
        }
    }
}

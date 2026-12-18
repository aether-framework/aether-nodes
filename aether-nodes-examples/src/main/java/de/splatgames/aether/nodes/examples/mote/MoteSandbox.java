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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Embeds Mote programs in a reusable evaluator with explicit cooperative limits and host bindings.
 *
 * <p>Bindings accept only {@link Long}, {@link Boolean} and {@link String} values and are immutable inside the guest.
 * Parsing, checking, guest failures and runtime aborts are returned in {@link MoteRunner.Outcome}. The in-JVM limits
 * are suitable for trusted or semi-trusted scripts; hostile code requires process isolation.
 *
 * <h2>Thread safety</h2>
 * The sandbox delegates scheduling to a thread-safe {@link Evaluator} with at most two concurrent workers. Calls may
 * run concurrently until {@link #close()} begins. Closing is idempotent; a later {@link #run(String, Map)} throws
 * {@link IllegalStateException}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MoteSandbox implements AutoCloseable {

    // @formatter:off
    // @start region="moteSandboxLimits"
    /**
     * Restrictive defaults for untrusted-looking embedded examples.
     */
    @NotNull
    public static final ExecutionLimits UNTRUSTED = ExecutionLimits.RESTRICTIVE
            .withMaxSteps(100_000L)
            .withMaxCallDepth(200)
            .withMaxOutputChars(4_096L)
            .withDeadline(Duration.ofSeconds(2L));
    // @end
    // @formatter:on

    /**
     * Managed evaluator retained across script runs.
     */
    @NotNull
    private final Evaluator evaluator;

    /**
     * Publishes the lifecycle transition before parsing can bypass the evaluator.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    // @formatter:off
    // @start region="moteSandboxOpen"
    /**
     * Opens a reusable Mote evaluator under the supplied limits.
     *
     * @param limits cooperative limits applied to every run
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    public MoteSandbox(@NotNull final ExecutionLimits limits) {
        Objects.requireNonNull(limits, "limits");
        this.evaluator = Evaluator.builder()
                .limits(limits)
                .rootName("<script>")
                .maxThreads(2)
                .build();
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="moteSandboxRun"
    /**
     * Parses, checks and evaluates one script with immutable host bindings.
     *
     * @param text the complete Mote script
     * @param bindings binding names and scalar Mote values
     * @return output, final value and diagnostics from the run
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if a value is not a {@link Long}, {@link Boolean} or {@link String}
     * @throws IllegalStateException if the sandbox is closed
     */
    @NotNull
    @Blocking
    public MoteRunner.Outcome run(@NotNull final String text,
                                  @NotNull final Map<String, Object> bindings) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(bindings, "bindings");
        if (this.closed.get()) {
            throw new IllegalStateException("sandbox is closed");
        }
        for (final Map.Entry<String, Object> binding : bindings.entrySet()) {
            Objects.requireNonNull(binding.getKey(), "bindings key");
            final Object value = Objects.requireNonNull(binding.getValue(), "bindings value");
            if (!(value instanceof Long || value instanceof Boolean || value instanceof String)) {
                throw new IllegalArgumentException(
                        "unsupported Mote binding value: " + value.getClass().getName());
            }
        }
        return MoteRunner.run("<script>", text, Map.copyOf(bindings), this.evaluator::run);
    }
    // @end
    // @formatter:on

    /**
     * Closes the evaluator idempotently and waits for active scripts according to its lifecycle policy.
     */
    @Override
    @Blocking
    public void close() {
        this.closed.set(true);
        this.evaluator.close();
    }

    // @formatter:off
    // @start region="moteSandboxMain"
    /**
     * Demonstrates successful bindings and each relevant execution limit.
     *
     * @param args unused command-line arguments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        try (MoteSandbox sandbox = new MoteSandbox(UNTRUSTED)) {
            print(sandbox.run("width * height", Map.of("width", 6L, "height", 7L)));
            print(sandbox.run("while true { }", Map.of()));
            print(sandbox.run("fn down(n: Int): Int { down(n + 1) } down(0)", Map.of()));
            print(sandbox.run("while true { print(1); }", Map.of()));
            print(sandbox.run("width = 1;", Map.of("width", 6L)));
        }
        final ExecutionLimits deadline = UNTRUSTED
                .withMaxSteps(Long.MAX_VALUE)
                .withDeadline(Duration.ofMillis(200L));
        try (MoteSandbox sandbox = new MoteSandbox(deadline)) {
            print(sandbox.run("while true { }", Map.of()));
        }
    }

    /**
     * Prints the value or first rendered failure of one demonstration run.
     *
     * @param outcome completed demonstration outcome
     */
    private static void print(@NotNull final MoteRunner.Outcome outcome) {
        if (outcome.succeeded()) {
            System.out.println(MoteInterpreter.show(Objects.requireNonNull(outcome.value())));
        } else {
            System.out.print(outcome.rendered());
        }
    }
    // @end
    // @formatter:on
}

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

import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies bounded Mote embedding, lifecycle and concurrent sandbox use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
@DisplayName("Mote sandbox")
final class MoteSandboxTest {

    @Test
    @DisplayName("host bindings participate in successful evaluation")
    void evaluatesWithHostBindings() {
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final MoteRunner.Outcome outcome = sandbox.run(
                    "width * height", Map.of("width", 6L, "height", 7L));

            assertTrue(outcome.succeeded(), outcome::rendered);
            assertEquals(42L, outcome.value());
        }
    }

    @Test
    @DisplayName("the untrusted step limit reports AN0650")
    void reportsStepLimit() {
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final MoteRunner.Outcome outcome = sandbox.run("while true { }", Map.of());

            assertEquals("AN0650", code(outcome));
            assertTrue(outcome.rendered().contains("step limit of 100000"));
        }
    }

    @Test
    @DisplayName("the untrusted call-depth limit reports AN0651")
    void reportsCallDepthLimit() {
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final MoteRunner.Outcome outcome = sandbox.run(
                    "fn down(n: Int): Int { down(n + 1) }\ndown(0)", Map.of());

            assertEquals("AN0651", code(outcome));
            assertTrue(outcome.rendered().contains("call depth limit of 200"));
        }
    }

    @Test
    @DisplayName("the untrusted output limit reports AN0655 and retains prior output")
    void reportsOutputLimit() {
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final MoteRunner.Outcome outcome = sandbox.run("while true { print(1); }", Map.of());

            assertEquals("AN0655", code(outcome));
            assertTrue(outcome.rendered().contains("output limit of 4096 characters"));
            assertEquals(4_096, outcome.output().length());
        }
    }

    @Test
    @DisplayName("host bindings are immutable inside the guest")
    void rejectsAssignmentToHostBinding() {
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final MoteRunner.Outcome outcome = sandbox.run("width = 1;", Map.of("width", 6L));

            assertEquals("MT0105", code(outcome));
        }
    }

    @Test
    @DisplayName("an endless script reaches its configured deadline as AN0656")
    void reportsDeadline() {
        final ExecutionLimits limits = MoteSandbox.UNTRUSTED
                .withMaxSteps(Long.MAX_VALUE)
                .withDeadline(Duration.ofMillis(200L));
        try (MoteSandbox sandbox = new MoteSandbox(limits)) {
            final MoteRunner.Outcome outcome = sandbox.run("while true { }", Map.of());

            assertEquals("AN0656", code(outcome));
            assertTrue(outcome.rendered().contains("deadline of 200 ms"));
        }
    }

    @Test
    @DisplayName("unsupported host values are rejected before evaluation")
    void rejectsUnsupportedHostValue() {
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final IllegalArgumentException failure = assertThrows(
                    IllegalArgumentException.class,
                    () -> sandbox.run("value", Map.of("value", new Object())));

            assertTrue(failure.getMessage().contains("unsupported Mote binding value"));
        }
    }

    @Test
    @DisplayName("public sandbox entry points reject null parameters by name")
    void rejectsNullParameters() {
        assertEquals("limits", assertThrows(NullPointerException.class, () -> new MoteSandbox(null)).getMessage());
        try (MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            assertEquals("text", assertThrows(
                    NullPointerException.class, () -> sandbox.run(null, Map.of())).getMessage());
            assertEquals("bindings", assertThrows(
                    NullPointerException.class, () -> sandbox.run("1", null)).getMessage());
            final Map<String, Object> nullKey = new HashMap<>();
            nullKey.put(null, 1L);
            assertEquals("bindings key", assertThrows(
                    NullPointerException.class, () -> sandbox.run("1", nullKey)).getMessage());
            final Map<String, Object> nullValue = new HashMap<>();
            nullValue.put("value", null);
            assertEquals("bindings value", assertThrows(
                    NullPointerException.class, () -> sandbox.run("1", nullValue)).getMessage());
        }
    }

    @Test
    @DisplayName("close is idempotent and later runs fail")
    void closesIdempotently() {
        final MoteSandbox sandbox = new MoteSandbox(MoteSandbox.UNTRUSTED);

        assertDoesNotThrow(sandbox::close);
        assertDoesNotThrow(sandbox::close);
        assertThrows(IllegalStateException.class, () -> sandbox.run("1", Map.of()));
        assertThrows(IllegalStateException.class, () -> sandbox.run("1 +", Map.of()));
    }

    @Test
    @DisplayName("two sandboxes run concurrently and both finish within the join bound")
    void runsSandboxesConcurrently() throws InterruptedException {
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<MoteRunner.Outcome> first = new AtomicReference<>();
        final AtomicReference<MoteRunner.Outcome> second = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        try (MoteSandbox firstSandbox = new MoteSandbox(MoteSandbox.UNTRUSTED);
             MoteSandbox secondSandbox = new MoteSandbox(MoteSandbox.UNTRUSTED)) {
            final Thread firstThread = worker(ready, start, failure,
                    () -> first.set(firstSandbox.run("value * 2", Map.of("value", 20L))));
            final Thread secondThread = worker(ready, start, failure,
                    () -> second.set(secondSandbox.run("value + 2", Map.of("value", 40L))));

            assertTrue(ready.await(60L, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(firstThread.join(Duration.ofSeconds(60L)));
            assertTrue(secondThread.join(Duration.ofSeconds(60L)));
            assertFalse(firstThread.isAlive());
            assertFalse(secondThread.isAlive());
        }

        assertEquals(null, failure.get(), () -> String.valueOf(failure.get()));
        assertEquals(40L, Objects.requireNonNull(first.get()).value());
        assertEquals(42L, Objects.requireNonNull(second.get()).value());
    }

    /**
     * Starts a daemon worker that waits on the bounded shared start signal.
     */
    @NotNull
    private static Thread worker(@NotNull final CountDownLatch ready, @NotNull final CountDownLatch start,
                                 @NotNull final AtomicReference<Throwable> failure,
                                 @NotNull final Runnable action) {
        return Thread.ofPlatform().daemon().start(() -> {
            ready.countDown();
            try {
                if (!start.await(60L, TimeUnit.SECONDS)) {
                    throw new AssertionError("start signal timed out");
                }
                action.run();
            } catch (final Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        });
    }

    /**
     * Returns the sole diagnostic code of one failed outcome.
     */
    @NotNull
    private static String code(@NotNull final MoteRunner.Outcome outcome) {
        assertFalse(outcome.succeeded());
        assertEquals(1, outcome.diagnostics().all().size());
        return Objects.requireNonNull(outcome.diagnostics().all().getFirst().code()).id();
    }
}

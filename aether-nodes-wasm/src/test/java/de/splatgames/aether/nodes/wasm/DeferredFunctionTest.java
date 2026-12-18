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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleState;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies exactly-once deferred body encoding and cross-thread failure semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeferredFunctionTest {

    @Test
    @DisplayName("exposes its handle, bounded text and exactly-once sequential encoding")
    void exposesHandleAndEncodesOnce() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final DeferredFunction deferred = state.deferredFunction("work", FuncType.empty());

        assertAll(
                () -> assertThat(deferred.handle().debugName()).isEqualTo("work"),
                () -> assertThat(deferred.toString()).isEqualTo("DeferredFunction[func $work]"));

        deferred.encode(body -> {
        });

        assertThatThrownBy(() -> deferred.encode(body -> {
        })).isInstanceOf(IllegalStateException.class)
                .hasMessage("the body of function $work was already encoded");
    }

    @Test
    @DisplayName("allows exactly one of two forced concurrent encode attempts")
    void serializesRacingEncodes() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final ModuleState state = new ModuleState(WasmFeatures.wasm3());
            final DeferredFunction deferred = state.deferredFunction("race", FuncType.empty());
            final CountDownLatch ready = new CountDownLatch(2);
            final CountDownLatch start = new CountDownLatch(1);
            final CountDownLatch entered = new CountDownLatch(1);
            final CountDownLatch release = new CountDownLatch(1);
            final CountDownLatch firstFinished = new CountDownLatch(1);
            final AtomicInteger successes = new AtomicInteger();
            final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
            final AtomicReference<Throwable> secondFailure = new AtomicReference<>();
            final Thread first = raceThread(
                    "race-first", deferred, ready, start, entered, release,
                    firstFinished, successes, firstFailure);
            final Thread second = raceThread(
                    "race-second", deferred, ready, start, entered, release,
                    firstFinished, successes, secondFailure);
            first.start();
            second.start();
            assertThat(ready.await(60, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(firstFinished.await(60, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            first.join(60_000);
            second.join(60_000);

            final long illegalStates = java.util.stream.Stream.of(firstFailure.get(), secondFailure.get())
                    .filter(IllegalStateException.class::isInstance)
                    .count();
            assertAll(
                    () -> assertThat(first.isAlive()).isFalse(),
                    () -> assertThat(second.isAlive()).isFalse(),
                    () -> assertThat(successes.get()).isEqualTo(1),
                    () -> assertThat(illegalStates).isEqualTo(1),
                    () -> assertThat(java.util.stream.Stream.of(firstFailure.get(), secondFailure.get())
                            .filter(IllegalStateException.class::isInstance)
                            .findFirst().orElseThrow())
                            .hasMessage("the body of function $race is already being encoded"));
        });
    }

    @Test
    @DisplayName("propagates the body callback exception by identity and permanently fails the body")
    void propagatesBodyFailureIdentity() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final DeferredFunction deferred = state.deferredFunction("failed", FuncType.empty());
        final RuntimeException expected = new RuntimeException("boom");
        final AtomicReference<Throwable> actual = new AtomicReference<>();

        try {
            deferred.encode(body -> {
                throw expected;
            });
        } catch (final Throwable failure) {
            actual.set(failure);
        }

        assertAll(
                () -> assertThat(actual.get()).isSameAs(expected),
                () -> assertThatThrownBy(() -> deferred.encode(body -> {
                })).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the body of function $failed failed and cannot be encoded again"),
                () -> assertThatThrownBy(state::build)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $failed has no body: encoding its body failed"));
    }

    @Test
    @DisplayName("encodes on the calling worker thread and refuses starts after build")
    void encodesOnWorkerAndRejectsAfterBuild() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final ModuleState state = new ModuleState(WasmFeatures.wasm3());
            final DeferredFunction deferred = state.deferredFunction("worker", FuncType.empty());
            final AtomicReference<String> callbackThread = new AtomicReference<>();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try {
                    deferred.encode(body -> callbackThread.set(Thread.currentThread().getName()));
                } catch (final Throwable throwable) {
                    failure.set(throwable);
                }
            }, "deferred-worker");
            worker.start();
            worker.join(60_000);

            assertAll(
                    () -> assertThat(worker.isAlive()).isFalse(),
                    () -> assertThat(failure.get()).isNull(),
                    () -> assertThat(callbackThread.get()).isEqualTo("deferred-worker"));
            state.build();
            assertThatThrownBy(() -> deferred.encode(body -> {
            })).isInstanceOf(IllegalStateException.class)
                    .hasMessage("the module was already built");
        });
    }

    /**
     * Creates one racing worker with a latch-held winner callback.
     */
    @NotNull
    private static Thread raceThread(@NotNull final String name,
            @NotNull final DeferredFunction deferred,
            @NotNull final CountDownLatch ready,
            @NotNull final CountDownLatch start,
            @NotNull final CountDownLatch entered,
            @NotNull final CountDownLatch release,
            @NotNull final CountDownLatch firstFinished,
            @NotNull final AtomicInteger successes,
            @NotNull final AtomicReference<Throwable> failure) {
        return new Thread(() -> {
            ready.countDown();
            try {
                if (!start.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("start latch did not open");
                }
                deferred.encode(body -> {
                    entered.countDown();
                    try {
                        if (!release.await(60, TimeUnit.SECONDS)) {
                            throw new AssertionError("release latch did not open");
                        }
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("worker was interrupted", exception);
                    }
                });
                successes.incrementAndGet();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            } finally {
                firstFinished.countDown();
            }
        }, name);
    }
}

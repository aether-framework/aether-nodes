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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies evaluator builder defaults, supported ranges and mode selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluatorBuilderTest {

    @Test
    @DisplayName("the default builder creates a lazy pool evaluator with clamped processor capacity")
    void defaultsCreatePoolEvaluator() {
        final int processors = Math.min(4_096, Math.max(1, Runtime.getRuntime().availableProcessors()));
        try (Evaluator evaluator = Evaluator.builder().build()) {
            assertThat(evaluator.toString()).isEqualTo(
                    "Evaluator[mode=pool, maxThreads=" + processors
                            + ", stackSize=67108864, active=0, closed=false]");
            final EvaluationResult<String> result = evaluator.run(context -> Thread.currentThread().getName());
            assertThat(result.valueOrThrow()).startsWith("aether-eval-");
        }
    }

    @Test
    @DisplayName("caller-thread mode ignores pool sizing and runs on the invoking thread")
    void callerThreadModeRunsInline() {
        final Thread current = Thread.currentThread();
        try (Evaluator evaluator = Evaluator.builder()
                .stackSize(1_048_576L)
                .maxThreads(1)
                .callerThread()
                .build()) {
            assertAll(
                    () -> assertThat(evaluator.toString())
                            .isEqualTo("Evaluator[mode=callerThread, active=0, closed=false]"),
                    () -> assertThat(evaluator.run(context -> Thread.currentThread()).valueOrThrow())
                            .isSameAs(current));
        }
    }

    @Test
    @DisplayName("stack-size bounds accept both endpoints and reject values outside them")
    void validatesStackSizeRange() {
        final Evaluator lower = Evaluator.builder().stackSize(1_048_576L).build();
        final Evaluator upper = Evaluator.builder().stackSize(17_179_869_184L).build();
        try {
            assertAll(
                    () -> assertThat(lower.toString()).contains("stackSize=1048576"),
                    () -> assertThat(upper.toString()).contains("stackSize=17179869184"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> Evaluator.builder().stackSize(1_048_575L))
                            .withMessage("stackSize must be in [1048576, 17179869184]: 1048575"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> Evaluator.builder().stackSize(17_179_869_185L))
                            .withMessage("stackSize must be in [1048576, 17179869184]: 17179869185"));
        } finally {
            lower.close();
            upper.close();
        }
    }

    @Test
    @DisplayName("thread-count bounds accept both endpoints and reject values outside them")
    void validatesMaxThreadsRange() {
        final Evaluator lower = Evaluator.builder().maxThreads(1).build();
        final Evaluator upper = Evaluator.builder().maxThreads(4_096).build();
        try {
            assertAll(
                    () -> assertThat(lower.toString()).contains("maxThreads=1"),
                    () -> assertThat(upper.toString()).contains("maxThreads=4096"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> Evaluator.builder().maxThreads(0))
                            .withMessage("maxThreads must be in [1, 4096]: 0"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> Evaluator.builder().maxThreads(4_097))
                            .withMessage("maxThreads must be in [1, 4096]: 4097"));
        } finally {
            lower.close();
            upper.close();
        }
    }

    @Test
    @DisplayName("grace accepts one nanosecond and rejects zero and negative durations")
    void validatesGrace() {
        final Evaluator evaluator = Evaluator.builder()
                .unresponsiveGrace(Duration.ofNanos(1L))
                .build();
        try {
            assertAll(
                    () -> assertThat(evaluator).isNotNull(),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> Evaluator.builder().unresponsiveGrace(Duration.ZERO))
                            .withMessage("grace must be positive: PT0S"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> Evaluator.builder().unresponsiveGrace(Duration.ofNanos(-1L)))
                            .withMessage("grace must be positive: PT-0.000000001S"));
        } finally {
            evaluator.close();
        }
    }

    @Test
    @DisplayName("builder reference setters reject null")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluator.builder().limits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluator.builder().capabilities(null))
                        .withMessage("capabilities"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluator.builder().unresponsiveGrace(null))
                        .withMessage("grace"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluator.builder().rootName(null))
                        .withMessage("name"));
    }

    @Test
    @DisplayName("run rejects null arguments and use after idempotent close")
    void validatesRunLifecycle() {
        final Evaluator evaluator = Evaluator.builder().build();
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> evaluator.run(null))
                        .withMessage("evaluation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> evaluator.run(context -> "unused", null))
                        .withMessage("overrides"));

        evaluator.close();
        evaluator.close();

        assertAll(
                () -> assertThat(evaluator.toString()).contains("closed=true"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> evaluator.run(context -> "unused"))
                        .withMessage("evaluator is closed"));
    }

    @Test
    @DisplayName("builder values are reusable snapshots")
    void buildsIndependentSnapshots() {
        final Evaluator.Builder builder = Evaluator.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(3L))
                .capabilities(CapabilitySet.none())
                .maxThreads(1);
        final Evaluator first = builder.build();
        final Evaluator second = builder.maxThreads(2).build();
        try {
            assertAll(
                    () -> assertThat(first.toString()).contains("maxThreads=1"),
                    () -> assertThat(second.toString()).contains("maxThreads=2"));
        } finally {
            first.close();
            second.close();
        }
    }
}

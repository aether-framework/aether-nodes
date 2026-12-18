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

package de.splatgames.aether.nodes.process.isolation.limit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies isolation-limit defaults, bounds, copying, equality, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationLimitsTest {

    @Test
    @DisplayName("defaults expose all twelve documented values from one shared instance")
    void exposesDefaults() {
        final IsolationLimits limits = IsolationLimits.defaults();
        assertAll(
                () -> assertThat(IsolationLimits.defaults()).isSameAs(limits),
                () -> assertThat(limits.wallTime()).isEqualTo(Duration.ofSeconds(5)),
                () -> assertThat(limits.heapBytes()).isEqualTo(268_435_456L),
                () -> assertThat(limits.metaspaceBytes()).isEqualTo(67_108_864L),
                () -> assertThat(limits.directMemoryBytes()).isEqualTo(16_777_216L),
                () -> assertThat(limits.codeCacheBytes()).isEqualTo(67_108_864L),
                () -> assertThat(limits.evaluationStackBytes()).isEqualTo(67_108_864L),
                () -> assertThat(limits.processors()).isEqualTo(1),
                () -> assertThat(limits.maxFrameBytes()).isEqualTo(16_777_216),
                () -> assertThat(limits.stderrTailBytes()).isEqualTo(65_536),
                () -> assertThat(limits.startTimeout()).isEqualTo(Duration.ofSeconds(10)),
                () -> assertThat(limits.cancelGrace()).isEqualTo(Duration.ofMillis(500)),
                () -> assertThat(limits.budget()).isSameAs(IsolationBudget.defaults()));
    }

    @Test
    @DisplayName("inclusive numeric endpoints are accepted")
    void acceptsNumericEndpoints() {
        final IsolationLimits limits = IsolationLimits.defaults();
        assertAll(
                () -> assertThatCode(() -> limits.withHeapBytes(16_777_216L)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withHeapBytes(Long.MAX_VALUE)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withMetaspaceBytes(16_777_216L)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withDirectMemoryBytes(0L)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withCodeCacheBytes(8_388_608L)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withCodeCacheBytes(2_147_483_648L)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withEvaluationStackBytes(65_536L)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withEvaluationStackBytes(17_179_869_184L))
                        .doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withProcessors(1)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withProcessors(1_024)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withMaxFrameBytes(1_024)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withMaxFrameBytes(1_073_741_824)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withStderrTailBytes(0)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withStderrTailBytes(1_048_576)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> limits.withCancelGrace(Duration.ZERO)).doesNotThrowAnyException());
    }

    @Test
    @DisplayName("one-past numeric bounds are rejected with the field name")
    void rejectsNumericOutOfRangeValues() {
        final IsolationLimits limits = IsolationLimits.defaults();
        assertAll(
                () -> rejects(() -> limits.withHeapBytes(16_777_215L), "heapBytes"),
                () -> rejects(() -> limits.withMetaspaceBytes(16_777_215L), "metaspaceBytes"),
                () -> rejects(() -> limits.withDirectMemoryBytes(-1L), "directMemoryBytes"),
                () -> rejects(() -> limits.withCodeCacheBytes(8_388_607L), "codeCacheBytes"),
                () -> rejects(() -> limits.withCodeCacheBytes(2_147_483_649L), "codeCacheBytes"),
                () -> rejects(() -> limits.withEvaluationStackBytes(65_535L), "evaluationStackBytes"),
                () -> rejects(() -> limits.withProcessors(0), "processors"),
                () -> rejects(() -> limits.withProcessors(1_025), "processors"),
                () -> rejects(() -> limits.withMaxFrameBytes(1_023), "maxFrameBytes"),
                () -> rejects(() -> limits.withMaxFrameBytes(1_073_741_825), "maxFrameBytes"),
                () -> rejects(() -> limits.withStderrTailBytes(-1), "stderrTailBytes"),
                () -> rejects(() -> limits.withStderrTailBytes(1_048_577), "stderrTailBytes"));
    }

    @Test
    @DisplayName("duration values enforce positivity, non-negativity, and nanosecond representation")
    void validatesDurations() {
        final IsolationLimits limits = IsolationLimits.defaults();
        assertAll(
                () -> rejects(() -> limits.withWallTime(Duration.ZERO), "wallTime"),
                () -> rejects(() -> limits.withStartTimeout(Duration.ZERO), "startTimeout"),
                () -> rejects(() -> limits.withCancelGrace(Duration.ofMillis(-1)), "cancelGrace"),
                () -> rejects(() -> limits.withWallTime(Duration.ofSeconds(Long.MAX_VALUE)), "wallTime"),
                () -> assertThatNullPointerException().isThrownBy(() -> limits.withWallTime(null))
                        .withMessage("wallTime"),
                () -> assertThatNullPointerException().isThrownBy(() -> limits.withStartTimeout(null))
                        .withMessage("startTimeout"),
                () -> assertThatNullPointerException().isThrownBy(() -> limits.withCancelGrace(null))
                        .withMessage("cancelGrace"));
    }

    @Test
    @DisplayName("withers return new values without changing the shared defaults")
    void copiesImmutably() {
        final IsolationLimits defaults = IsolationLimits.defaults();
        final IsolationLimits changed = defaults.withHeapBytes(16_777_216L).withBudget(
                IsolationBudget.defaults().withSteps(1L));
        assertAll(
                () -> assertThat(changed).isNotSameAs(defaults),
                () -> assertThat(changed.heapBytes()).isEqualTo(16_777_216L),
                () -> assertThat(changed.budget().steps()).isEqualTo(1L),
                () -> assertThat(defaults.heapBytes()).isEqualTo(268_435_456L),
                () -> assertThatNullPointerException().isThrownBy(() -> defaults.withBudget(null))
                        .withMessage("budget"));
    }

    @Test
    @DisplayName("value equality and hashing include every supervision field")
    void comparesAndHashesAllFields() {
        final IsolationLimits first = IsolationLimits.defaults().withHeapBytes(16_777_216L);
        final IsolationLimits same = IsolationLimits.defaults().withHeapBytes(16_777_216L);
        final IsolationLimits differentGrace = first.withCancelGrace(Duration.ofMillis(501));
        final IsolationLimits differentTail = first.withStderrTailBytes(65_535);
        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(first).isNotEqualTo(differentGrace),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentGrace.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentTail),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentTail.hashCode()),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("limits"));
    }

    @Test
    @DisplayName("toString is bounded and names all fields")
    void rendersBoundedText() {
        final String text = IsolationLimits.defaults().toString();
        assertThat(text)
                .startsWith("IsolationLimits[wallTime=PT5S")
                .contains("heapBytes=268435456")
                .contains("stderrTailBytes=65536")
                .contains("budget=IsolationBudget")
                .hasSizeLessThan(600);
    }

    /**
     * Applies a mutator expected to reject its value and checks the named field.
     *
     * @param operation invalid operation
     * @param field expected field name
     */
    private static void rejects(
            @org.jetbrains.annotations.NotNull final Runnable operation,
            @org.jetbrains.annotations.NotNull final String field) {
        assertThatIllegalArgumentException().isThrownBy(operation::run).withMessageContaining(field);
    }
}

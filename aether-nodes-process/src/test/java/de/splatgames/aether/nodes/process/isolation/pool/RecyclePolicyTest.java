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

package de.splatgames.aether.nodes.process.isolation.pool;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies recycling-policy defaults, validation, trigger boundaries, replacement, equality, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecyclePolicyTest {

    @Test
    @DisplayName("defaults and after-every-task expose the documented task thresholds")
    void exposesFactories() {
        assertAll(
                () -> assertThat(RecyclePolicy.defaults().toString())
                        .isEqualTo("RecyclePolicy[tasks=1000, age=PT30M, heap=0.75]"),
                () -> assertThat(RecyclePolicy.afterEveryTask().maxTasks()).isEqualTo(1),
                () -> assertThat(RecyclePolicy.afterEveryTask().maxAge()).isNull(),
                () -> assertThat(RecyclePolicy.afterEveryTask().heapFraction()).isEmpty(),
                () -> assertThat(RecyclePolicy.afterTasks(Integer.MAX_VALUE).maxTasks())
                        .isEqualTo(Integer.MAX_VALUE),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> RecyclePolicy.afterTasks(0)));
    }

    @Test
    @DisplayName("age triggers must be positive and representable in nanoseconds")
    void validatesAge() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RecyclePolicy.afterTasks(1).orAge(Duration.ZERO)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RecyclePolicy.afterTasks(1).orAge(Duration.ofNanos(-1))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RecyclePolicy.afterTasks(1).orAge(Duration.ofSeconds(Long.MAX_VALUE))));
    }

    @Test
    @DisplayName("heap triggers accept only finite fractions in the open-closed unit interval")
    void validatesHeapFraction() {
        final double[] rejected = {0.0, -0.1, 1.0000001, Double.NaN, Double.POSITIVE_INFINITY};
        for (final double value : rejected) {
            assertThatIllegalArgumentException()
                    .as(Double.toString(value))
                    .isThrownBy(() -> RecyclePolicy.afterTasks(1).orHeapAbove(value));
        }
        assertThat(RecyclePolicy.afterTasks(1).orHeapAbove(1.0).heapFraction())
                .hasValue(1.0);
    }

    @Test
    @DisplayName("age and heap withers replace their corresponding trigger")
    void replacesCombinedTriggers() {
        final RecyclePolicy policy = RecyclePolicy.afterTasks(500)
                .orAge(Duration.ofMinutes(1))
                .orAge(Duration.ofMinutes(2))
                .orHeapAbove(0.5)
                .orHeapAbove(0.7);

        assertAll(
                () -> assertThat(policy.maxTasks()).isEqualTo(500),
                () -> assertThat(policy.maxAge()).isEqualTo(Duration.ofMinutes(2)),
                () -> assertThat(policy.heapFraction()).hasValue(0.7),
                () -> assertThat(policy.toString())
                        .isEqualTo("RecyclePolicy[tasks=500, age=PT2M, heap=0.7]"));
    }

    @Test
    @DisplayName("task and elapsed-age triggers recycle exactly at their limits")
    void appliesTaskAndAgeBoundaries() {
        final RecyclePolicy tasks = RecyclePolicy.afterTasks(2);
        final RecyclePolicy age = RecyclePolicy.afterTasks(Integer.MAX_VALUE)
                .orAge(Duration.ofNanos(10));

        assertAll(
                () -> assertThat(tasks.shouldRecycle(1, 0, -1, 100)).isFalse(),
                () -> assertThat(tasks.shouldRecycle(2, 0, -1, 100)).isTrue(),
                () -> assertThat(age.shouldRecycle(0, 9, -1, 100)).isFalse(),
                () -> assertThat(age.shouldRecycle(0, 10, -1, 100)).isTrue());
    }

    @Test
    @DisplayName("heap recycling is strict and ignores unavailable statistics")
    void appliesHeapBoundary() {
        final RecyclePolicy policy = RecyclePolicy.afterTasks(Integer.MAX_VALUE).orHeapAbove(0.5);

        assertAll(
                () -> assertThat(policy.shouldRecycle(0, 0, 50, 100)).isFalse(),
                () -> assertThat(policy.shouldRecycle(0, 0, 51, 100)).isTrue(),
                () -> assertThat(policy.shouldRecycle(0, 0, -1, 100)).isFalse());
    }

    @Test
    @DisplayName("value equality and hashing include every trigger")
    void comparesAndHashesEveryTrigger() {
        final RecyclePolicy first = RecyclePolicy.afterTasks(10)
                .orAge(Duration.ofMinutes(1))
                .orHeapAbove(0.5);
        final RecyclePolicy equal = RecyclePolicy.afterTasks(10)
                .orAge(Duration.ofMinutes(1))
                .orHeapAbove(0.5);
        final RecyclePolicy differentHeap = RecyclePolicy.afterTasks(10)
                .orAge(Duration.ofMinutes(1))
                .orHeapAbove(0.6);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentHeap),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentHeap.hashCode()));
    }
}

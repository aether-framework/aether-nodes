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

package de.splatgames.aether.nodes.testkit.growth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that measured growth separates linear from quadratic work.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CpuGrowthTest {

    /**
     * Receives every computed value, so that the compiler cannot drop the work.
     */
    private final AtomicLong sink = new AtomicLong();

    @Test
    @Timeout(60)
    @DisplayName("linear work stays below and quadratic work above the bound between them")
    void separatesLinearFromQuadraticWork() {
        final CpuGrowth linear = CpuGrowth.measure(() -> this.spin(20_000L), () -> this.spin(320_000L));
        final CpuGrowth quadratic = CpuGrowth.measure(() -> this.spin(200L * 200L), () -> this.spin(3_200L * 3_200L));

        assertAll(
                () -> assertThat(linear.ratio()).as("%s", linear).isBetween(4.0, 64.0),
                () -> assertThat(quadratic.ratio()).as("%s", quadratic).isGreaterThan(64.0));
    }

    @Test
    @Timeout(60)
    @DisplayName("short work is repeated until a sample is long enough")
    void repeatsShortWork() {
        final AtomicInteger smaller = new AtomicInteger();
        final AtomicInteger larger = new AtomicInteger();

        final CpuGrowth growth = CpuGrowth.measure(smaller::incrementAndGet, larger::incrementAndGet);

        assertAll(
                () -> assertThat(smaller.get()).isGreaterThan(1_000),
                () -> assertThat(larger.get()).isGreaterThan(1_000),
                () -> assertThat(growth.smallerNanos()).isLessThan(5_000_000L));
    }

    @Test
    @DisplayName("the ratio divides the larger time by the smaller one")
    void dividesTimes() {
        assertAll(
                () -> assertThat(new CpuGrowth(2L, 9L).ratio()).isEqualTo(4.5),
                () -> assertThat(new CpuGrowth(4L, 1L).ratio()).isEqualTo(0.25));
    }

    @Test
    @DisplayName("times are positive and both sides are present")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CpuGrowth(0L, 1L))
                        .withMessage("smallerNanos must be positive: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new CpuGrowth(1L, -1L))
                        .withMessage("largerNanos must be positive: -1"),
                () -> assertThatNullPointerException().isThrownBy(() -> CpuGrowth.measure(null, () -> { }))
                        .withMessage("smaller"),
                () -> assertThatNullPointerException().isThrownBy(() -> CpuGrowth.measure(() -> { }, null))
                        .withMessage("larger"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a virtual thread is rejected because it has no CPU clock")
    void rejectsVirtualThread() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofVirtual().start(() -> {
            try {
                CpuGrowth.measure(() -> { }, () -> { });
            } catch (final UnsupportedOperationException unsupported) {
                failure.set(unsupported);
            }
        });

        assertThat(thread.join(Duration.ofSeconds(30L))).isTrue();
        assertThat(failure.get()).isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("the CPU time of the calling thread cannot be measured");
    }

    /**
     * Does a number of dependent steps that the compiler cannot shorten.
     *
     * @param steps number of steps
     */
    private void spin(final long steps) {
        long value = this.sink.get();
        for (long step = 0L; step < steps; step++) {
            value = (value ^ step) * 31L;
            value ^= value >>> 7;
        }
        this.sink.set(value);
    }
}

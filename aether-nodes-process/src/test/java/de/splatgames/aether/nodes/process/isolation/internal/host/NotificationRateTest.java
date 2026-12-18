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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies deterministic fixed-window notification-rate accounting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NotificationRateTest {

    @Test
    @DisplayName("the ten-thousand-and-first notification exceeds a one-second window")
    void enforcesExactWindowLimit() {
        final AtomicLong clock = new AtomicLong(123L);
        final NotificationRate rate = new NotificationRate(10_000, 1_000_000_000L, clock::get);
        for (int index = 0; index < 10_000; index++) {
            assertThat(rate.record()).as("notification %s", index + 1).isFalse();
        }
        assertThat(rate.record()).isTrue();
        clock.addAndGet(1_000_000_000L);
        assertThat(rate.record()).as("exact window boundary restarts the count").isFalse();
    }

    @Test
    @DisplayName("elapsed subtraction remains correct when the nanosecond clock wraps")
    void handlesClockWrap() {
        final AtomicLong clock = new AtomicLong(Long.MAX_VALUE - 10L);
        final NotificationRate rate = new NotificationRate(1, 20L, clock::get);
        assertThat(rate.record()).isFalse();
        clock.addAndGet(19L);
        assertThat(rate.record()).isTrue();
        clock.incrementAndGet();
        assertThat(rate.record()).as("twenty elapsed nanoseconds restart the window").isFalse();
    }

    @Test
    @DisplayName("constructor rejects non-positive bounds and a missing clock")
    void rejectsInvalidConfiguration() {
        assertThatIllegalArgumentException().isThrownBy(() -> new NotificationRate(0, 1L, System::nanoTime));
        assertThatIllegalArgumentException().isThrownBy(() -> new NotificationRate(1, 0L, System::nanoTime));
        assertThatNullPointerException().isThrownBy(() -> new NotificationRate(1, 1L, null));
    }
}

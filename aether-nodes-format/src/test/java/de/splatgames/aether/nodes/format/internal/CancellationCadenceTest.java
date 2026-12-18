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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immediate and periodic cancellation polling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CancellationCadenceTest {

    @Test
    @DisplayName("start polls immediately and steps poll exactly every 1024 operations")
    void cadencePollsAtExactBoundaries() {
        final AtomicInteger polls = new AtomicInteger();
        final CancellationCadence cadence = new CancellationCadence(() -> {
            polls.incrementAndGet();
            return false;
        });

        cadence.start();
        for (int step = 0; step < 1_023; step++) {
            cadence.step();
        }
        final int beforeBoundary = polls.get();
        cadence.step();
        final int atFirstBoundary = polls.get();
        for (int step = 0; step < 1_024; step++) {
            cadence.step();
        }

        assertAll(
                () -> assertThat(beforeBoundary).isEqualTo(1),
                () -> assertThat(atFirstBoundary).isEqualTo(2),
                () -> assertThat(polls).hasValue(3));
    }

    @Test
    @DisplayName("start propagates cancellation before any step")
    void startPropagatesCancellation() {
        final CancellationCadence cadence = new CancellationCadence(() -> true);
        assertThatThrownBy(cadence::start).isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("constructor rejects a null token")
    void constructorRejectsNull() {
        assertThatThrownBy(() -> new CancellationCadence(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cancellation");
    }
}

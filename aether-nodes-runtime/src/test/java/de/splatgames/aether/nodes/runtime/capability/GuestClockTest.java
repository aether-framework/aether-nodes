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

package de.splatgames.aether.nodes.runtime.capability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixed and system guest-clock capabilities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestClockTest {

    @Test
    @DisplayName("a fixed clock returns the same instant on every read")
    void fixedClockReturnsItsInstant() {
        final GuestClock clock = GuestClock.fixed(Instant.EPOCH);

        assertAll(
                () -> assertThat(clock.now()).isEqualTo(Instant.EPOCH),
                () -> assertThat(clock.now()).isEqualTo(Instant.EPOCH),
                () -> assertThat(clock.toString()).isEqualTo("GuestClock.fixed(1970-01-01T00:00:00Z)"));
    }

    @Test
    @DisplayName("fixed clocks retain identity equality")
    void fixedClocksRetainIdentityEquality() {
        final GuestClock first = GuestClock.fixed(Instant.EPOCH);
        final GuestClock second = GuestClock.fixed(Instant.EPOCH);

        assertThat(first).isNotEqualTo(second).isNotSameAs(second);
    }

    @Test
    @DisplayName("the system clock reads between surrounding host clock reads")
    void systemClockReadsHostTime() {
        final Instant before = Instant.now();
        final GuestClock clock = GuestClock.system();
        final Instant guest = clock.now();
        final Instant after = Instant.now();

        assertAll(
                () -> assertThat(guest).isBetween(before, after),
                () -> assertThat(clock).isSameAs(GuestClock.system()),
                () -> assertThat(clock.toString()).isEqualTo("GuestClock.system()"));
    }

    @Test
    @DisplayName("a fixed clock rejects a null instant by parameter name")
    void fixedClockRejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> GuestClock.fixed(null)).withMessage("instant");
    }
}

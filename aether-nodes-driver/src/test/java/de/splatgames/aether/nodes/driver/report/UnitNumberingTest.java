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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dense source-unit numbering and its synchronized inverse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitNumberingTest {

    @Test
    @DisplayName("numbers source ids densely in first-query order")
    void numbersInFirstQueryOrder() {
        final UnitNumbering numbering = UnitNumbering.create();
        final SourceId five = SourceId.of(5);
        final SourceId two = SourceId.of(2);
        final SourceId nine = SourceId.of(9);

        assertAll(
                () -> assertThat(numbering.applyAsInt(five)).isZero(),
                () -> assertThat(numbering.applyAsInt(two)).isEqualTo(1),
                () -> assertThat(numbering.applyAsInt(five)).isZero(),
                () -> assertThat(numbering.applyAsInt(nine)).isEqualTo(2),
                () -> assertThat(numbering.size()).isEqualTo(3),
                () -> assertThat(numbering.find(0)).isEqualTo(five),
                () -> assertThat(numbering.find(1)).isEqualTo(two),
                () -> assertThat(numbering.find(2)).isEqualTo(nine),
                () -> assertThat(numbering.toString()).isEqualTo("UnitNumbering[3 units]"));
    }

    @Test
    @DisplayName("inverse misses do not assign source ids")
    void inverseMissDoesNotAssign() {
        final UnitNumbering numbering = UnitNumbering.create();

        assertAll(
                () -> assertThat(numbering.find(-1)).isNull(),
                () -> assertThat(numbering.find(7)).isNull(),
                () -> assertThat(numbering.size()).isZero(),
                () -> assertThat(numbering.toString()).isEqualTo("UnitNumbering[0 units]"));
    }

    @Test
    @DisplayName("a null source id is rejected by name")
    void rejectsNullSourceId() {
        final UnitNumbering numbering = UnitNumbering.create();

        assertThatNullPointerException()
                .isThrownBy(() -> numbering.applyAsInt(null))
                .withMessage("unit");
    }

    @Test
    @DisplayName("concurrent assignments remain dense and mutually consistent")
    void assignsConsistentlyAcrossThreads() throws InterruptedException {
        final UnitNumbering numbering = UnitNumbering.create();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread first = new Thread(() -> numberRange(numbering, 0, 1_000, failure), "numbering-first");
        final Thread second = new Thread(() -> numberRange(numbering, 500, 1_500, failure), "numbering-second");

        first.start();
        second.start();
        first.join(60_000L);
        second.join(60_000L);

        assertAll(
                () -> assertThat(first.isAlive()).isFalse(),
                () -> assertThat(second.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(numbering.size()).isEqualTo(1_500));
        final Set<SourceId> assigned = new HashSet<>();
        for (int number = 0; number < numbering.size(); number++) {
            final SourceId unit = numbering.find(number);
            assertThat(unit).isNotNull();
            assertThat(assigned.add(unit)).isTrue();
            assertThat(numbering.applyAsInt(unit)).isEqualTo(number);
        }
        assertThat(assigned).hasSize(1_500);
    }

    /**
     * Assigns one half-open source-id range and records any worker failure.
     *
     * @param numbering shared synchronized numbering
     * @param from inclusive first id
     * @param to exclusive last id
     * @param failure shared failure slot
     */
    private static void numberRange(@NotNull final UnitNumbering numbering,
            final int from,
            final int to,
            @NotNull final AtomicReference<Throwable> failure) {
        try {
            for (int index = from; index < to; index++) {
                numbering.applyAsInt(SourceId.of(index));
            }
        } catch (final Throwable throwable) {
            failure.compareAndSet(null, throwable);
        }
    }
}

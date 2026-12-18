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

package de.splatgames.aether.nodes.lex;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dense mode interning, capacity behavior and reverse lookups.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModeTableTest {

    @Test
    @DisplayName("creation interns the exact base stack as state zero")
    void internsBaseAsZero() {
        final ModeStack base = ModeStack.of(new Mode(0));
        final ModeTable table = ModeTable.create(base);

        assertAll(
                () -> assertThat(table.base()).isSameAs(base),
                () -> assertThat(table.intern(base)).isZero(),
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.maxStates()).isEqualTo(ModeTable.DEFAULT_MAX_STATES),
                () -> assertThat(table.stack(0)).isSameAs(base),
                () -> assertThat(table).hasToString("ModeTable[states=1, max=1048576]"));
    }

    @Test
    @DisplayName("distinct stacks receive dense ids in first-intern order")
    void assignsDenseIds() {
        final ModeStack base = ModeStack.of(new Mode(0));
        final ModeStack first = base.push(new Mode(1));
        final ModeStack second = base.push(new Mode(2));
        final ModeTable table = ModeTable.create(base);

        assertAll(
                () -> assertThat(table.intern(first)).isEqualTo(1),
                () -> assertThat(table.intern(second)).isEqualTo(2),
                () -> assertThat(table.intern(ModeStack.of(new Mode(0)).push(new Mode(1)))).isEqualTo(1),
                () -> assertThat(table.stack(2)).isEqualTo(second),
                () -> assertThat(table.size()).isEqualTo(3));
    }

    @Test
    @DisplayName("full tables reject only new states and never evict known states")
    void degradesToUninternedAtCapacity() {
        final ModeStack base = ModeStack.of(new Mode(0));
        final ModeStack accepted = base.push(new Mode(1));
        final ModeStack rejected = base.push(new Mode(2));
        final ModeTable table = ModeTable.create(base, 2);

        assertAll(
                () -> assertThat(table.intern(accepted)).isEqualTo(1),
                () -> assertThat(table.intern(rejected)).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table.intern(accepted)).isEqualTo(1),
                () -> assertThat(table.stack(1)).isEqualTo(accepted));
    }

    @Test
    @DisplayName("reverse lookup rejects negative uninterned and upper-bound ids")
    void rejectsInvalidStateIds() {
        final ModeTable table = ModeTable.create(ModeStack.of(new Mode(0)));

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> table.stack(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> table.stack(ModeTable.UNINTERNED)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> table.stack(table.size())));
    }

    @Test
    @DisplayName("factory validates base and capacity bounds")
    void validatesFactoryArguments() {
        final ModeStack base = ModeStack.of(new Mode(0));
        final ModeTable maximum = ModeTable.create(base, ModeTable.MAX_STATES_LIMIT);

        assertAll(
                () -> assertThat(maximum.maxStates()).isEqualTo(ModeTable.MAX_STATES_LIMIT),
                () -> assertThatNullPointerException().isThrownBy(() -> ModeTable.create(null)).withMessage("base"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ModeTable.create(base, 0))
                        .withMessageContaining("0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ModeTable.create(base, ModeTable.MAX_STATES_LIMIT + 1))
                        .withMessageContaining(String.valueOf(ModeTable.MAX_STATES_LIMIT + 1)),
                () -> assertThatNullPointerException().isThrownBy(() -> ModeTable.create(base).intern(null))
                        .withMessage("stack"));
    }

    /**
     * Supplies a structural mode value.
     *
     * @param value the distinct payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Mode(int value) implements LexMode {
    }
}

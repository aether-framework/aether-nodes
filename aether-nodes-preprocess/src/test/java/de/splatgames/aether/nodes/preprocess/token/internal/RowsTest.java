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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expansion-row storage, mutation, growth, copying, and overflow checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RowsTest {

    @Test
    @DisplayName("all row columns survive growth and cross-buffer copying")
    void rowsGrowAndCopyEveryColumn() {
        final TokenBuffer tokens = MiniCpp.tokens("a+b");
        final SourceUnit unit = tokens.unit();
        final Rows source = new Rows(1);
        source.append(tokens.kindId(0), 11, 12, 13, 14,
                unit.id().index(), 0, 1, unit.id().index(), 0, 1, 15, 16);
        source.append(tokens.kindId(1), 21, 22, 23, 24,
                unit.id().index(), 1, 2, unit.id().index(), 1, 2, 25, 26);
        final Rows copy = new Rows(0);
        final int copied = copy.appendFrom(source, 1);

        assertAll(
                () -> assertThat(source.size()).isEqualTo(2),
                () -> assertThat(source.capacity()).isGreaterThanOrEqualTo(2),
                () -> assertThat(copied).isZero(),
                () -> assertThat(copy.kind(0)).isEqualTo(tokens.kindId(1)),
                () -> assertThat(copy.flags(0)).isEqualTo(21),
                () -> assertThat(copy.auxiliary(0)).isEqualTo(22),
                () -> assertThat(copy.hideSet(0)).isEqualTo(23),
                () -> assertThat(copy.depth(0)).isEqualTo(24),
                () -> assertThat(copy.locationUnit(0)).isEqualTo(unit.id().index()),
                () -> assertThat(copy.locationSpan(0)).isEqualTo(unit.span(1, 2)),
                () -> assertThat(copy.spellingUnit(0)).isEqualTo(unit.id().index()),
                () -> assertThat(copy.spellingSpan(0)).isEqualTo(unit.span(1, 2)),
                () -> assertThat(copy.sourceSequence(0)).isEqualTo(25),
                () -> assertThat(copy.sourceIndex(0)).isEqualTo(26));
    }

    @Test
    @DisplayName("typed setters replace columns and truncation permits reuse")
    void settersAndTruncationReuseStorage() {
        final TokenBuffer tokens = MiniCpp.tokens("a+b");
        final SourceUnit unit = tokens.unit();
        final Rows rows = new Rows();
        rows.append(-1, 0, 0, 0, 0,
                -1, 0, 0, -1, 0, 0, -1, -1);
        rows.kind(0, tokens.kindId(2));
        rows.flags(0, 1);
        rows.auxiliary(0, 2);
        rows.hideSet(0, 3);
        rows.depth(0, 4);
        rows.location(0, unit.id().index(), 2, 3);
        rows.spelling(0, unit.id().index(), 2, 3);
        rows.source(0, 5, 6);
        final int capacity = rows.capacity();

        assertAll(
                () -> assertThat(rows.kind(0)).isEqualTo(tokens.kindId(2)),
                () -> assertThat(rows.flags(0)).isEqualTo(1),
                () -> assertThat(rows.auxiliary(0)).isEqualTo(2),
                () -> assertThat(rows.hideSet(0)).isEqualTo(3),
                () -> assertThat(rows.depth(0)).isEqualTo(4),
                () -> assertThat(rows.locationStart(0)).isEqualTo(2),
                () -> assertThat(rows.locationEnd(0)).isEqualTo(3),
                () -> assertThat(rows.spellingStart(0)).isEqualTo(2),
                () -> assertThat(rows.spellingEnd(0)).isEqualTo(3),
                () -> assertThat(rows.sourceSequence(0)).isEqualTo(5),
                () -> assertThat(rows.sourceIndex(0)).isEqualTo(6));

        rows.truncate(0);
        rows.appendFrom(newRow(tokens), 0);
        assertAll(
                () -> assertThat(rows.size()).isEqualTo(1),
                () -> assertThat(rows.capacity()).isEqualTo(capacity),
                () -> assertThat(rows.kind(0)).isEqualTo(tokens.kindId(0)));
    }

    @Test
    @DisplayName("bounds and wide growth arithmetic fail deterministically")
    void rejectsInvalidBoundsAndOverflow() {
        final Rows rows = new Rows(0);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new Rows(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new Rows(Integer.MAX_VALUE)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> Rows.growthCapacity(Rows.MAX_CAPACITY, (long) Rows.MAX_CAPACITY + 1L)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> rows.kind(0)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> rows.truncate(1)));
    }

    /**
     * Creates one populated source row.
     *
     * @param tokens fixture tokens
     * @return one-row store
     */
    @org.jetbrains.annotations.NotNull
    private static Rows newRow(@org.jetbrains.annotations.NotNull final TokenBuffer tokens) {
        final Rows rows = new Rows(1);
        rows.append(tokens.kindId(0), 0, 0, 0, 0,
                tokens.unit().id().index(), 0, 1, tokens.unit().id().index(), 0, 1, 0, 0);
        return rows;
    }
}

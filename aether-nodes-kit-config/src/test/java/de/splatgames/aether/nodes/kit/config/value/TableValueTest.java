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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.source.Span;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact table keys, defensive copying, lookup, structural comparison, and builder reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TableValueTest {

    @Test
    @DisplayName("constructor copies insertion order and exposes an unmodifiable list")
    void copiesEntriesInOrder() {
        final TableValue.Entry first = entry("a", 1);
        final TableValue.Entry second = entry("b", 2);
        final List<TableValue.Entry> source = new ArrayList<>(List.of(first, second));
        final TableValue table = new TableValue(source);
        source.clear();

        assertAll(
                () -> assertThat(table.entries()).containsExactly(first, second),
                () -> assertThatThrownBy(() -> table.entries().add(entry("c", 3)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("constructor validates a sequential list without indexed reads")
    void validatesSequentialListsInLinearTime() {
        final IterationOnlyList<TableValue.Entry> source = new IterationOnlyList<>(List.of(
                entry("a", 1), entry("b", 2)));

        final TableValue table = new TableValue(source);

        assertAll(
                () -> assertThat(table.entries()).hasSize(2),
                () -> assertThat(source.indexedReads()).isZero());
    }

    @Test
    @DisplayName("constructor rejects duplicate keys exposed by its defensive snapshot")
    void rejectsDuplicatesFromDefensiveSnapshot() {
        final TableValue.Entry first = entry("a", 1);
        final TableValue.Entry second = entry("b", 2);
        final List<TableValue.Entry> source = new SplitReadList(first, second);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TableValue(source))
                .withMessage("duplicate table key \"a\"");
    }

    @Test
    @DisplayName("entry and constructor reject null, empty, and duplicate keys")
    void validatesEntries() {
        final TableValue.Entry a = entry("a", 1);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableValue(null))
                        .withMessage("entries"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableValue(Arrays.asList(a, null)))
                        .withMessage("entries[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableValue.Entry(null, IntegerValue.of(1), null, null))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableValue.Entry("a", null, null, null))
                        .withMessage("value"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TableValue.Entry("", IntegerValue.of(1), null, null))
                        .withMessage("table keys are not empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TableValue(List.of(a, entry("a", 2))))
                        .withMessage("duplicate table key \"a\""),
                () -> assertThat(new TableValue(List.of(entry("Port", 1), entry("port", 2))).entries())
                        .hasSize(2));
    }

    @Test
    @DisplayName("lookup uses exact keys and returns null when absent")
    void looksUpExactKeys() {
        final TableValue table = TableValue.builder()
                .put("Port", IntegerValue.of(1))
                .put("port", IntegerValue.of(2))
                .build();

        assertAll(
                () -> assertThat(table.get("Port")).isEqualTo(IntegerValue.of(1)),
                () -> assertThat(table.get("port")).isEqualTo(IntegerValue.of(2)),
                () -> assertThat(table.get("missing")).isNull(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> table.get(null))
                        .withMessage("key"));
    }

    @Test
    @DisplayName("entry hashing substitutes a stable hash for configuration null")
    void hashesNullEntriesDeterministically() {
        final TableValue.Entry entry = new TableValue.Entry("a", NullValue.INSTANCE, null, null);

        assertThat(entry.hashCode()).isEqualTo(-1_493_690_005);
    }

    @Test
    @DisplayName("entry order is ignored by equality and hashing but retained by the accessor")
    void ignoresOrderForStructure() {
        final TableValue first = TableValue.builder()
                .put("a", IntegerValue.of(1))
                .put("b", IntegerValue.of(2))
                .build();
        final TableValue reversed = TableValue.builder()
                .put("b", IntegerValue.of(2))
                .put("a", IntegerValue.of(1))
                .build();

        assertAll(
                () -> assertThat(first).isEqualTo(reversed),
                () -> assertThat(first.sameAs(reversed)).isTrue(),
                () -> assertThat(first.hashCode()).isEqualTo(reversed.hashCode()),
                () -> assertThat(first.entries().stream().map(TableValue.Entry::key).toList())
                        .containsExactly("a", "b"),
                () -> assertThat(reversed.entries().stream().map(TableValue.Entry::key).toList())
                        .containsExactly("b", "a"),
                () -> assertThat(first).hasToString("TableValue[size=2]"));
    }

    @Test
    @DisplayName("equal-sized tables with different keys are not structurally equal")
    void rejectsDifferentKeySets() {
        final TableValue first = TableValue.builder().put("a", IntegerValue.of(1)).build();
        final TableValue second = TableValue.builder().put("b", IntegerValue.of(1)).build();

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.sameAs(second)).isFalse());
    }

    @Test
    @DisplayName("equality includes key and value sites while sameness ignores them")
    void comparesSitesSeparatelyFromMeaning() {
        final TableValue first = new TableValue(List.of(new TableValue.Entry(
                "a", IntegerValue.of(1), Span.of(0, 1, 2), Span.of(0, 3, 4))));
        final TableValue second = new TableValue(List.of(new TableValue.Entry(
                "a", IntegerValue.of(1), Span.of(1, 1, 2), Span.of(1, 3, 4))));

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.sameAs(second)).isTrue());
    }

    @Test
    @DisplayName("builder rejects invalid keys at put time")
    void builderRejectsInvalidPuts() {
        final TableValue.Builder builder = TableValue.builder();
        builder.put("a", IntegerValue.of(1));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.put(null, IntegerValue.of(2)))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.put("b", null))
                        .withMessage("value"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.put("", IntegerValue.of(2)))
                        .withMessage("table keys are not empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.put("a", IntegerValue.of(2)))
                        .withMessage("duplicate table key \"a\""));
    }

    @Test
    @DisplayName("builder reuse returns distinct snapshots unaffected by later puts")
    void builderCanBeReused() {
        final TableValue.Builder builder = TableValue.builder().put("a", IntegerValue.of(1));
        final TableValue first = builder.build();
        final TableValue equal = builder.build();
        builder.put("b", IntegerValue.of(2));
        final TableValue later = builder.build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first).isNotSameAs(equal),
                () -> assertThat(first.entries()).hasSize(1),
                () -> assertThat(later.entries()).hasSize(2));
    }

    /**
     * Presents distinct iterator and array snapshots to verify constructor snapshot validation.
     *
     * <p>The list models a concurrent source changing after validation without relying on scheduling in the test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SplitReadList extends AbstractList<TableValue.Entry> {

        /**
         * First entry exposed by both snapshots.
         */
        @org.jetbrains.annotations.NotNull
        private final TableValue.Entry first;

        /**
         * Second entry exposed only by iteration.
         */
        @org.jetbrains.annotations.NotNull
        private final TableValue.Entry second;

        /**
         * Creates a list with a valid iteration snapshot and a duplicate array snapshot.
         *
         * @param first the first entry in both snapshots
         * @param second the second entry in the iteration snapshot
         */
        private SplitReadList(
                @org.jetbrains.annotations.NotNull final TableValue.Entry first,
                @org.jetbrains.annotations.NotNull final TableValue.Entry second
        ) {
            this.first = first;
            this.second = second;
        }

        /**
         * Returns an entry from the valid iteration snapshot.
         *
         * @param index the zero-based entry index
         * @return the entry at {@code index}
         * @throws IndexOutOfBoundsException if {@code index} is outside this two-entry list
         */
        @Override
        @org.jetbrains.annotations.NotNull
        public TableValue.Entry get(final int index) {
            return switch (index) {
                case 0 -> this.first;
                case 1 -> this.second;
                default -> throw new IndexOutOfBoundsException(index);
            };
        }

        /**
         * Returns the two-entry size shared by both snapshots.
         *
         * @return {@code 2}
         */
        @Override
        public int size() {
            return 2;
        }

        /**
         * Returns a valid, unique-key iteration snapshot.
         *
         * @return an iterator over the first and second entries
         */
        @Override
        @org.jetbrains.annotations.NotNull
        public Iterator<TableValue.Entry> iterator() {
            return List.of(this.first, this.second).iterator();
        }

        /**
         * Returns the changed snapshot copied by collection-copying APIs.
         *
         * @return an array with the first entry twice
         */
        @Override
        @org.jetbrains.annotations.NotNull
        public Object[] toArray() {
            return new Object[]{this.first, this.first};
        }
    }

    /**
     * Creates a site-free integer entry for concise fixtures.
     *
     * @param key the exact key
     * @param value the integer value
     * @return a new entry
     */
    @org.jetbrains.annotations.NotNull
    private static TableValue.Entry entry(@org.jetbrains.annotations.NotNull final String key, final long value) {
        return new TableValue.Entry(key, IntegerValue.of(value), null, null);
    }
}

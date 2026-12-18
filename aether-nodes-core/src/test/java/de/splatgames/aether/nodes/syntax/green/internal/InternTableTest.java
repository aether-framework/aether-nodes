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

package de.splatgames.aether.nodes.syntax.green.internal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies linear probing, collision handling, resizing and clearing of the internal interner table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InternTableTest {

    @Test
    @DisplayName("inserted values are found through the documented probe protocol")
    void insertsAndFindsValues() {
        final InternTable table = InternTable.create();
        insert(table, 17, "seventeen");
        insert(table, 42, "forty-two");

        assertAll(
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(find(table, 17, "seventeen")).isEqualTo("seventeen"),
                () -> assertThat(find(table, 42, "forty-two")).isEqualTo("forty-two"),
                () -> assertThat(find(table, 99, "missing")).isNull());
    }

    @Test
    @DisplayName("deliberately colliding hashes occupy consecutive probe positions")
    void handlesHashCollisions() {
        final InternTable table = InternTable.create();
        for (int index = 0; index < 40; index++) {
            insert(table, 7, "v" + index);
        }

        for (int index = 0; index < 40; index++) {
            assertThat(find(table, 7, "v" + index)).isEqualTo("v" + index);
        }
        assertThat(table.size()).isEqualTo(40);
    }

    @Test
    @DisplayName("ten thousand entries survive every load-factor resize")
    void resizesAndRehashesStoredHashes() {
        final InternTable table = InternTable.create();
        for (int index = 0; index < 10_000; index++) {
            insert(table, index * 31, "v" + index);
        }

        for (int index = 0; index < 10_000; index++) {
            assertThat(find(table, index * 31, "v" + index)).isEqualTo("v" + index);
        }
        assertThat(table.size()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("clear discards entries and restores an empty reusable table")
    void clearsAllEntries() {
        final InternTable table = InternTable.create();
        insert(table, 1, "one");
        insert(table, 2, "two");

        table.clear();
        insert(table, 3, "three");

        assertAll(
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(find(table, 1, "one")).isNull(),
                () -> assertThat(find(table, 3, "three")).isEqualTo("three"));
    }

    /**
     * Inserts a value at the first free slot for a caller hash.
     *
     * @param table the table to mutate
     * @param hash the caller hash
     * @param value the distinct value
     */
    private static void insert(@NotNull final InternTable table, final int hash, @NotNull final String value) {
        int slot = table.slotFor(hash);
        while (table.entryAt(slot) != null) {
            slot = table.next(slot);
        }
        table.insert(slot, hash, value);
    }

    /**
     * Finds one value by full hash and value equality using the documented probe protocol.
     *
     * @param table the table to inspect
     * @param hash the caller hash
     * @param expected the expected value key
     * @return the retained value, or {@code null} when absent
     */
    @Nullable
    private static Object find(@NotNull final InternTable table, final int hash, @NotNull final String expected) {
        int slot = table.slotFor(hash);
        Object entry = table.entryAt(slot);
        while (entry != null) {
            if (table.hashAt(slot) == hash && entry.equals(expected)) {
                return entry;
            }
            slot = table.next(slot);
            entry = table.entryAt(slot);
        }
        return null;
    }
}

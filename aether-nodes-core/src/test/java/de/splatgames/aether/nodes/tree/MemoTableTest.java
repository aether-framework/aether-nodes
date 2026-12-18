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

package de.splatgames.aether.nodes.tree;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies both key regimes and ordered lifecycle operations of the attribute memo table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemoTableTest {

    @Test
    @DisplayName("identity tables keep equal objects separate")
    void identityTableKeepsEqualObjectsSeparate() {
        final String first = new String(new char[]{'k'});
        final String second = new String(new char[]{'k'});
        final MemoTable table = MemoTable.identity();

        table.put(first, "first");
        table.put(second, "second");

        assertAll(
                () -> assertThat(table.identityKeyed()).isTrue(),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table.get(first)).isEqualTo("first"),
                () -> assertThat(table.get(second)).isEqualTo("second"),
                () -> assertThat(table.containsKey(first)).isTrue());
    }

    @Test
    @DisplayName("value tables merge equal objects")
    void valueTableMergesEqualObjects() {
        final String first = new String(new char[]{'k'});
        final String second = new String(new char[]{'k'});
        final MemoTable table = MemoTable.byValue();

        table.put(first, "first");
        table.put(second, "second");

        assertAll(
                () -> assertThat(table.identityKeyed()).isFalse(),
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.get(first)).isEqualTo("second"),
                () -> assertThat(table.get(second)).isEqualTo("second"));
    }

    @Test
    @DisplayName("removal reinsertion and clear preserve lifecycle semantics")
    void removalReinsertionAndClearWork() {
        final Object first = new Object();
        final Object second = new Object();
        final MemoTable table = MemoTable.identity();
        table.put(first, 1);
        table.put(second, 2);
        table.remove(first);
        table.put(first, 3);
        final List<Object> values = new ArrayList<>();
        table.forEach((key, value) -> values.add(value));

        assertAll(
                () -> assertThat(values).containsExactly(2, 3),
                () -> assertThat(table.containsKey(first)).isTrue(),
                () -> assertThat(table.size()).isEqualTo(2));

        table.clear();

        assertAll(
                () -> assertThat(table.size()).isZero(),
                () -> assertThat(table.get(first)).isNull(),
                () -> assertThat(table.containsKey(second)).isFalse());
    }

    @Test
    @DisplayName("value tables retain insertion order through removal reinsertion and clear")
    void valueTableRetainsOrderedLifecycle() {
        final MemoTable table = MemoTable.byValue();
        table.put("first", 1);
        table.put("second", 2);
        table.remove("first");
        table.put("first", 3);
        final List<Object> values = new ArrayList<>();
        table.forEach((key, value) -> values.add(value));

        assertAll(
                () -> assertThat(values).containsExactly(2, 3),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table.get("first")).isEqualTo(3));

        table.clear();
        table.forEach((key, value) -> values.add(value));

        assertAll(
                () -> assertThat(table.size()).isZero(),
                () -> assertThat(values).containsExactly(2, 3));
    }

    @Test
    @DisplayName("identity storage remains bounded and correct under heavy churn")
    void identityStorageSurvivesHeavyChurn() {
        final MemoTable table = MemoTable.identity();
        final Object[] keys = new Object[32];
        for (int index = 0; index < keys.length; index++) {
            keys[index] = new Object();
        }

        for (int operation = 0; operation < 10_000; operation++) {
            final Object key = keys[operation % keys.length];
            table.put(key, operation);
            table.remove(key);
        }
        table.put(keys[0], 7);
        final List<Object> values = new ArrayList<>();
        table.forEach((key, value) -> values.add(value));

        assertAll(
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.entryCount()).isLessThanOrEqualTo(keys.length),
                () -> assertThat(values).containsExactly(7),
                () -> assertThat(table.get(keys[0])).isEqualTo(7));
    }

    @Test
    @DisplayName("table operations reject null keys values and actions")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final MemoTable table = MemoTable.identity();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> table.get(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.containsKey(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.put(null, 1)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.put(new Object(), null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.remove(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.forEach(null)).withMessage("action"));
    }
}

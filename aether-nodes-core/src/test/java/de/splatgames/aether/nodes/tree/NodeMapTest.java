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
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity keys, insertion ordering, callback safety and frozen snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NodeMapTest {

    @Test
    @DisplayName("equal but distinct records occupy independent identity entries")
    void distinguishesEqualRecordKeys() {
        final TestTrees.Node first = TestTrees.leaf("same");
        final TestTrees.Node equal = TestTrees.leaf("same");
        final NodeMap<TestTrees.Node, String> map = NodeMap.create();

        map.put(first, "first");
        map.put(equal, "equal");

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first).isNotSameAs(equal),
                () -> assertThat(map.size()).isEqualTo(2),
                () -> assertThat(map.get(first)).isEqualTo("first"),
                () -> assertThat(map.get(equal)).isEqualTo("equal"),
                () -> assertThat(map.keys()).containsExactly(first, equal));
    }

    @Test
    @DisplayName("put replaces in place while remove and reinsert append")
    void preservesInsertionOrderRules() {
        final Object first = new Object();
        final Object second = new Object();
        final NodeMap<Object, String> map = NodeMap.create();

        assertThat(map.put(first, "one")).isNull();
        map.put(second, "two");
        assertThat(map.put(first, "updated")).isEqualTo("one");
        assertThat(map.keys()).containsExactly(first, second);
        assertThat(map.remove(first)).isEqualTo("updated");
        assertThat(map.remove(first)).isNull();
        map.put(first, "again");

        assertAll(
                () -> assertThat(map.keys()).containsExactly(second, first),
                () -> assertThat(map.get(first)).isEqualTo("again"),
                () -> assertThat(map.containsKey(second)).isTrue(),
                () -> assertThat(map.containsKey(new Object())).isFalse());
    }

    @Test
    @DisplayName("removing more than half the entries preserves compacted map order and values")
    void preservesLiveEntriesThroughRemovalCompaction() {
        final Object first = new Object();
        final Object second = new Object();
        final Object third = new Object();
        final Object fourth = new Object();
        final Object fifth = new Object();
        final NodeMap<Object, String> map = NodeMap.create();
        map.put(first, "one");
        map.put(second, "two");
        map.put(third, "three");
        map.put(fourth, "four");
        map.put(fifth, "five");
        assertThat(map.remove(first)).isEqualTo("one");
        assertThat(map.remove(third)).isEqualTo("three");
        assertThat(map.remove(fifth)).isEqualTo("five");
        final List<Object> iteratedKeys = new ArrayList<>();
        map.forEach((key, value) -> iteratedKeys.add(key));
        final NodeMap<Object, String> frozen = map.freeze();

        assertAll(
                () -> assertThat(map.size()).isEqualTo(2),
                () -> assertThat(map.keys()).containsExactly(second, fourth),
                () -> assertThat(iteratedKeys).containsExactly(second, fourth),
                () -> assertThat(map.get(second)).isEqualTo("two"),
                () -> assertThat(map.get(fourth)).isEqualTo("four"),
                () -> assertThat(frozen.keys()).containsExactly(second, fourth),
                () -> assertThat(frozen.get(second)).isEqualTo("two"),
                () -> assertThat(frozen.get(fourth)).isEqualTo("four"));
    }

    @Test
    @DisplayName("computeIfAbsent calls its function once only for an absent key")
    void computesOnlyAbsentValues() {
        final Object present = new Object();
        final Object absent = new Object();
        final NodeMap<Object, String> map = NodeMap.create();
        final AtomicInteger calls = new AtomicInteger();
        map.put(present, "present");

        final String existing = map.computeIfAbsent(present, key -> {
            calls.incrementAndGet();
            return "wrong";
        });
        final String computed = map.computeIfAbsent(absent, key -> {
            calls.incrementAndGet();
            return "computed";
        });

        assertAll(
                () -> assertThat(existing).isEqualTo("present"),
                () -> assertThat(computed).isEqualTo("computed"),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(map.keys()).containsExactly(present, absent));
    }

    @Test
    @DisplayName("computeIfAbsent discards a result after reentrant mutation")
    void rejectsMutationDuringComputation() {
        final Object key = new Object();
        final NodeMap<Object, String> map = NodeMap.create();

        assertThatThrownBy(() -> map.computeIfAbsent(key, ignored -> {
            map.put(key, "side effect");
            return "discarded";
        }))
                .isInstanceOf(ConcurrentModificationException.class)
                .hasMessage("the node map was modified while computing a value");
        assertThat(map.get(key)).isEqualTo("side effect");
    }

    @Test
    @DisplayName("a null computed value fails without inserting the key")
    void rejectsNullComputedValue() {
        final Object key = new Object();
        final NodeMap<Object, String> map = NodeMap.create();

        assertThatNullPointerException()
                .isThrownBy(() -> map.computeIfAbsent(key, ignored -> null))
                .withMessage("function returned null for a key of type " + key.getClass().getName());
        assertThat(map.containsKey(key)).isFalse();
    }

    @Test
    @DisplayName("forEach uses insertion order and detects callback mutation")
    void iteratesInOrderAndRejectsMutation() {
        final Object first = new Object();
        final Object second = new Object();
        final NodeMap<Object, String> map = NodeMap.create();
        map.put(first, "one");
        map.put(second, "two");
        final List<String> values = new ArrayList<>();

        map.forEach((key, value) -> values.add(value));

        assertThat(values).containsExactly("one", "two");
        assertThatThrownBy(() -> map.forEach((key, value) -> map.remove(key)))
                .isInstanceOf(ConcurrentModificationException.class)
                .hasMessage("the node map was modified during iteration");
    }

    @Test
    @DisplayName("keys is an immutable snapshot unaffected by later mutation")
    void snapshotsKeys() {
        final Object first = new Object();
        final Object second = new Object();
        final NodeMap<Object, String> map = NodeMap.create();
        map.put(first, "one");
        final List<Object> snapshot = map.keys();
        map.put(second, "two");

        assertThat(snapshot).containsExactly(first);
        assertThatThrownBy(() -> snapshot.add(second)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("freeze returns independent immutable snapshots including from a frozen map")
    void freezesIndependentSnapshot() {
        final Object first = new Object();
        final Object second = new Object();
        final NodeMap<Object, String> source = NodeMap.create();
        source.put(first, "one");
        final NodeMap<Object, String> frozen = source.freeze();
        final NodeMap<Object, String> copied = frozen.freeze();
        source.put(second, "two");

        assertAll(
                () -> assertThat(source.isFrozen()).isFalse(),
                () -> assertThat(frozen.isFrozen()).isTrue(),
                () -> assertThat(copied).isNotSameAs(frozen),
                () -> assertThat(frozen.keys()).containsExactly(first),
                () -> assertThat(copied.keys()).containsExactly(first),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> frozen.put(second, "two"))
                        .withMessage("the node map is frozen"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> frozen.remove(second))
                        .withMessage("the node map is frozen"),
                () -> assertThat(frozen.computeIfAbsent(first, ignored -> "wrong")).isEqualTo("one"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> frozen.computeIfAbsent(second, ignored -> "two"))
                        .withMessage("the node map is frozen"));
    }

    @Test
    @DisplayName("factories enforce sizing bounds and expose empty state")
    void validatesFactoriesAndEmptyState() {
        final NodeMap<Object, Object> empty = NodeMap.create(0);
        final NodeMap<Object, Object> largestHint = NodeMap.create(1 << 30);

        assertAll(
                () -> assertThat(empty.isEmpty()).isTrue(),
                () -> assertThat(empty.size()).isZero(),
                () -> assertThat(empty).hasToString("NodeMap[size=0, frozen=false]"),
                () -> assertThat(largestHint.isEmpty()).isTrue(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> NodeMap.create(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> NodeMap.create((1 << 30) + 1)));
    }

    @Test
    @DisplayName("public reference arguments reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final NodeMap<Object, String> map = NodeMap.create();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> map.get(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.put(null, "x")),
                () -> assertThatNullPointerException().isThrownBy(() -> map.put(new Object(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.computeIfAbsent(null, key -> "x")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.computeIfAbsent(new Object(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.remove(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.containsKey(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.forEach(null)));
    }
}

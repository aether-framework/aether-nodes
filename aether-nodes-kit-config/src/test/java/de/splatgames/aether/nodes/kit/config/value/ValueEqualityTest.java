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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative deep operations and structural hash quality across list and table shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueEqualityTest {

    /**
     * Nesting depth far beyond the practical recursive Java stack.
     */
    private static final int DEEP = 10_000;

    /**
     * Stack size used to expose accidental recursive traversal.
     */
    private static final long SMALL_STACK_BYTES = 256L * 1024L;

    /**
     * Maximum bounded wait for a deep operation.
     */
    private static final long JOIN_MILLIS = 60_000L;

    @Test
    @DisplayName("ten-thousand-deep lists compare, hash, render, and compare as elements on a small stack")
    void handlesDeepLists() throws InterruptedException {
        runWithSmallStack(() -> {
            final ConfigValue first = nestedLists(DEEP, IntegerValue.of(1));
            final ConfigValue equal = nestedLists(DEEP, IntegerValue.of(1));
            final ConfigValue different = nestedLists(DEEP, IntegerValue.of(2));
            final ListValue.Element firstElement = new ListValue.Element(first, null);
            final ListValue.Element equalElement = new ListValue.Element(equal, null);

            assertAll(
                    () -> assertThat(first).isEqualTo(equal),
                    () -> assertThat(first.sameAs(equal)).isTrue(),
                    () -> assertThat(first).isNotEqualTo(different),
                    () -> assertThat(first.sameAs(different)).isFalse(),
                    () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                    () -> assertThat(first).hasToString("ListValue[size=1]"),
                    () -> assertThat(firstElement).isEqualTo(equalElement));
        });
    }

    @Test
    @DisplayName("ten-thousand-deep tables compare, hash, and render on a small stack")
    void handlesDeepTables() throws InterruptedException {
        runWithSmallStack(() -> {
            final ConfigValue first = nestedTables(DEEP, IntegerValue.of(1));
            final ConfigValue equal = nestedTables(DEEP, IntegerValue.of(1));
            final ConfigValue different = nestedTables(DEEP, IntegerValue.of(2));

            assertAll(
                    () -> assertThat(first).isEqualTo(equal),
                    () -> assertThat(first.sameAs(equal)).isTrue(),
                    () -> assertThat(first).isNotEqualTo(different),
                    () -> assertThat(first.sameAs(different)).isFalse(),
                    () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                    () -> assertThat(first).hasToString("TableValue[size=1]"));
        });
    }

    @Test
    @DisplayName("ten-thousand-deep mixed containers compare and hash on a small stack")
    void handlesDeepMixedContainers() throws InterruptedException {
        runWithSmallStack(() -> {
            final ConfigValue first = nestedMixed(DEEP, IntegerValue.of(1));
            final ConfigValue equal = nestedMixed(DEEP, IntegerValue.of(1));
            final ConfigValue different = nestedMixed(DEEP, IntegerValue.of(2));

            assertAll(
                    () -> assertThat(first).isEqualTo(equal),
                    () -> assertThat(first.sameAs(equal)).isTrue(),
                    () -> assertThat(first).isNotEqualTo(different),
                    () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()));
        });
    }

    @Test
    @DisplayName("nested scalar values preserve float, unknown, and deferred comparison contracts")
    void comparesScalarValuesInsideContainers() {
        final ListValue firstNaN = ListValue.of(FloatValue.of(Double.longBitsToDouble(0x7FF8_0000_0000_0000L)));
        final ListValue secondNaN = ListValue.of(FloatValue.of(Double.longBitsToDouble(0x7FF8_0000_0000_0001L)));
        final ListValue positiveZero = ListValue.of(FloatValue.of(0.0));
        final ListValue negativeZero = ListValue.of(FloatValue.of(-0.0));
        final UnknownValue poisoned = UnknownValue.poisoned(Diagnostics.create().error("first"));
        final ListValue poisonedList = ListValue.of(poisoned);
        final ListValue unpoisonedList = ListValue.of(UnknownValue.of(poisoned.reason()));
        final TableValue firstProof = TableValue.builder()
                .put("result", UnknownValue.poisoned(Diagnostics.create().error("first"))).build();
        final TableValue secondProof = TableValue.builder()
                .put("result", UnknownValue.poisoned(Diagnostics.create().error("second"))).build();
        final DeferredComputation computation = context -> IntegerValue.of(1);
        final ListValue firstDeferred = ListValue.of(new DeferredValue(computation, Span.of(0, 1, 2)));
        final ListValue secondDeferred = ListValue.of(new DeferredValue(computation, Span.of(1, 1, 2)));

        assertAll(
                () -> assertThat(firstNaN).isEqualTo(secondNaN),
                () -> assertThat(firstNaN.sameAs(secondNaN)).isTrue(),
                () -> assertThat(firstNaN.hashCode()).isEqualTo(secondNaN.hashCode()),
                () -> assertThat(positiveZero).isNotEqualTo(negativeZero),
                () -> assertThat(positiveZero.sameAs(negativeZero)).isFalse(),
                () -> assertThat(poisonedList).isNotEqualTo(unpoisonedList),
                () -> assertThat(poisonedList.sameAs(unpoisonedList)).isFalse(),
                () -> assertThat(firstProof).isEqualTo(secondProof),
                () -> assertThat(firstProof.sameAs(secondProof)).isTrue(),
                () -> assertThat(firstProof.hashCode()).isEqualTo(secondProof.hashCode()),
                () -> assertThat(firstDeferred).isNotEqualTo(secondDeferred),
                () -> assertThat(firstDeferred.sameAs(secondDeferred)).isTrue());
    }

    @Test
    @DisplayName("table entries compare and hash ten-thousand-deep values on a small stack")
    void handlesDeepValuesInTableEntries() throws InterruptedException {
        runWithSmallStack(() -> {
            final ConfigValue firstValue = nestedLists(DEEP, IntegerValue.of(1));
            final ConfigValue equalValue = nestedLists(DEEP, IntegerValue.of(1));
            final TableValue.Entry first = new TableValue.Entry("value", firstValue, null, null);
            final TableValue.Entry equal = new TableValue.Entry("value", equalValue, null, null);

            assertAll(
                    () -> assertThat(first).isEqualTo(equal),
                    () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()));
        });
    }

    @Test
    @DisplayName("hash distinguishes depth, list order, table key-value associations, and null-list sizes")
    void distinguishesStructuralHashes() {
        final Set<Integer> listDepthHashes = new HashSet<>();
        final Set<Integer> tableDepthHashes = new HashSet<>();
        final Set<Integer> nullListHashes = new HashSet<>();
        ConfigValue list = ListValue.of();
        ConfigValue table = TableValue.builder().build();
        for (int depth = 1; depth <= 64; depth++) {
            list = ListValue.of(list);
            table = TableValue.builder().put("a", table).build();
            listDepthHashes.add(list.hashCode());
            tableDepthHashes.add(table.hashCode());
            final ConfigValue[] nulls = new ConfigValue[depth];
            java.util.Arrays.fill(nulls, NullValue.INSTANCE);
            nullListHashes.add(ListValue.of(nulls).hashCode());
        }
        final ListValue oneTwo = ListValue.of(IntegerValue.of(1), IntegerValue.of(2));
        final ListValue twoOne = ListValue.of(IntegerValue.of(2), IntegerValue.of(1));
        final TableValue tableOneTwo = TableValue.builder()
                .put("a", IntegerValue.of(1)).put("b", IntegerValue.of(2)).build();
        final TableValue tableTwoOne = TableValue.builder()
                .put("a", IntegerValue.of(2)).put("b", IntegerValue.of(1)).build();

        assertAll(
                () -> assertThat(listDepthHashes).hasSize(64),
                () -> assertThat(tableDepthHashes).hasSize(64),
                () -> assertThat(nullListHashes).hasSize(64),
                () -> assertThat(oneTwo.hashCode()).isNotEqualTo(twoOne.hashCode()),
                () -> assertThat(tableOneTwo.hashCode()).isNotEqualTo(tableTwoOne.hashCode()));
    }

    @Test
    @DisplayName("table hash remains unchanged when insertion order changes")
    void tableHashIgnoresOrder() {
        final TableValue first = TableValue.builder()
                .put("a", IntegerValue.of(1)).put("b", IntegerValue.of(2)).build();
        final TableValue reversed = TableValue.builder()
                .put("b", IntegerValue.of(2)).put("a", IntegerValue.of(1)).build();

        assertThat(first.hashCode()).isEqualTo(reversed.hashCode());
    }

    /**
     * Runs a deep assertion on a deliberately small daemon stack and transfers uncaught failures to the test thread.
     *
     * @param operation the bounded operation to run
     * @throws InterruptedException if the test thread is interrupted during its bounded join
     */
    private static void runWithSmallStack(@NotNull final Runnable operation) throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, operation, "deep-values", SMALL_STACK_BYTES);
        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));
        thread.start();
        thread.join(JOIN_MILLIS);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep value operation ended within two seconds").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    /**
     * Builds a bottom-up single-element list chain without using the call stack.
     *
     * @param depth the number of list containers
     * @param leaf the innermost value
     * @return the outer list value
     */
    @NotNull
    private static ConfigValue nestedLists(final int depth, @NotNull final ConfigValue leaf) {
        ConfigValue result = leaf;
        for (int index = 0; index < depth; index++) {
            result = new ListValue(List.of(new ListValue.Element(result, Span.of(0, index, index))));
        }
        return result;
    }

    /**
     * Builds a bottom-up single-entry table chain without using the call stack.
     *
     * @param depth the number of table containers
     * @param leaf the innermost value
     * @return the outer table value
     */
    @NotNull
    private static ConfigValue nestedTables(final int depth, @NotNull final ConfigValue leaf) {
        ConfigValue result = leaf;
        for (int index = 0; index < depth; index++) {
            result = new TableValue(List.of(new TableValue.Entry("a", result, null, null)));
        }
        return result;
    }

    /**
     * Builds a bottom-up chain alternating lists and tables without using the call stack.
     *
     * @param depth the total number of containers
     * @param leaf the innermost value
     * @return the outer mixed value
     */
    @NotNull
    private static ConfigValue nestedMixed(final int depth, @NotNull final ConfigValue leaf) {
        ConfigValue result = leaf;
        for (int index = 0; index < depth; index++) {
            result = index % 2 == 0
                    ? ListValue.of(result)
                    : TableValue.builder().put("a", result).build();
        }
        return result;
    }
}

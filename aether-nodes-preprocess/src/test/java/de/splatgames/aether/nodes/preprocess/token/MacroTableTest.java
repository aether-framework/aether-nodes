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

package de.splatgames.aether.nodes.preprocess.token;

import com.sun.management.ThreadMXBean;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.testkit.growth.CpuGrowth;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable macro-table construction, ordering, updates, equality, and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MacroTableTest {

    @Test
    @DisplayName("bulk construction consumes iteration order and sorts exact names")
    void bulkLoadsAndSorts() {
        final ObjectMacro lower = macro("a", "1");
        final ObjectMacro upper = macro("A", "2");
        final Iterable<MacroDefinition> iterationOnly = () -> List.<MacroDefinition>of(lower, upper).iterator();
        final MacroTable table = MacroTable.of(iterationOnly);

        assertAll(
                () -> assertThat(table.names()).containsExactly("A", "a"),
                () -> assertThat(table.macros()).containsExactly(upper, lower),
                () -> assertThat(table.find("A")).isSameAs(upper),
                () -> assertThat(table.find("missing")).isNull(),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table).isEqualTo(MacroTable.of(List.of(upper, lower))),
                () -> assertThat(table.hashCode()).isEqualTo(MacroTable.of(List.of(lower, upper)).hashCode()));
    }

    @Test
    @DisplayName("persistent updates replace, insert, remove, and preserve an absent removal")
    void updatesPersistently() {
        final ObjectMacro first = macro("A", "1");
        final ObjectMacro replacement = macro("A", "2");
        final MacroTable original = MacroTable.of(List.of(first));
        final MacroTable replaced = original.with(replacement);
        final MacroTable inserted = replaced.with(macro("B", "3"));

        assertAll(
                () -> assertThat(original.find("A")).isSameAs(first),
                () -> assertThat(replaced.find("A")).isSameAs(replacement),
                () -> assertThat(inserted.names()).containsExactly("A", "B"),
                () -> assertThat(inserted.without("missing")).isSameAs(inserted),
                () -> assertThat(replaced.without("A")).isSameAs(MacroTable.empty()),
                () -> assertThat(MacroTable.of(List.of())).isNotSameAs(MacroTable.empty()));
    }

    @Test
    @DisplayName("construction rejects null, empty, and duplicate definitions")
    void rejectsInvalidDefinitions() {
        final ObjectMacro macro = macro("A", "1");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> MacroTable.of(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> MacroTable.of(List.of(macro, null))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MacroTable.of(List.of(macro, macro))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MacroTable.empty().find("")));
    }

    @Test
    @DisplayName("summary lists at most eight names")
    void boundsSummary() {
        final ArrayList<MacroDefinition> macros = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            macros.add(macro("M" + index, "1"));
        }

        assertThat(MacroTable.of(macros).toString()).isEqualTo(
                "MacroTable[size=10, names=[M0, M1, M2, M3, M4, M5, M6, M7, ...]]");
    }

    @Test
    @DisplayName("bulk construction compares names n log n times and allocates in proportion to the definitions")
    void bulkLoadsTenThousandDefinitions() {
        final AtomicLong nameReads = new AtomicLong();
        final ArrayList<MacroDefinition> definitions = new ArrayList<>();
        for (int index = 0; index < 10_000; index++) {
            definitions.add(new CountingMacro("M" + index, nameReads));
        }
        Collections.shuffle(definitions, new Random(7L));
        final ThreadMXBean allocations = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        assertThat(MacroTable.of(definitions).size()).isEqualTo(10_000);
        nameReads.set(0L);

        final long before = allocations.getCurrentThreadAllocatedBytes();
        final MacroTable table = MacroTable.of(definitions);
        final long allocated = allocations.getCurrentThreadAllocatedBytes() - before;
        final long reads = nameReads.get();

        assertAll(
                () -> assertThat(table.size()).isEqualTo(10_000),
                // One read validates a name, two find a duplicate next to it, and each of at most 14 comparisons per
                // definition reads two names. Comparing every pair would read a hundred million.
                () -> assertThat(reads).as("name reads").isLessThanOrEqualTo(310_000L),
                // A copy of the table for every definition would allocate at least 200 MB.
                () -> assertThat(allocated).as("allocated bytes").isLessThan(1_000_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("bulk-construction CPU work scales with definition count")
    void bulkLoadsEightThousandDefinitions() {
        final List<MacroDefinition> smallerDefinitions = macros(500);
        final List<MacroDefinition> largerDefinitions = macros(8_000);
        final AtomicReference<MacroTable> smaller = new AtomicReference<>();
        final AtomicReference<MacroTable> larger = new AtomicReference<>();

        // Moving definitions within an array neither reads a name nor allocates, so only the time shows it.
        final CpuGrowth growth = CpuGrowth.measure(
                () -> smaller.set(MacroTable.of(smallerDefinitions)),
                () -> larger.set(MacroTable.of(largerDefinitions)));

        assertAll(
                () -> assertThat(smaller.get().size()).isEqualTo(500),
                () -> assertThat(larger.get().size()).isEqualTo(8_000),
                () -> assertThat(growth.ratio())
                        .as("CPU work for sixteen times as many macro definitions: %s", growth)
                        .isBetween(4.0, 64.0));
    }

    /**
     * Creates reverse-ordered numbered macro definitions.
     *
     * <p>All definitions share one body. A token buffer for each would spread the definitions over several kilobytes
     * apiece, and the time to load them from memory would hide the time to sort them.
     *
     * @param count definition count
     * @return mutable fixture list
     */
    @NotNull
    private static List<MacroDefinition> macros(final int count) {
        final TokenSlice body = TokenSlice.of(MiniCpp.tokens("1"), 0, 1);
        final ArrayList<MacroDefinition> macros = new ArrayList<>(count);
        for (int index = count - 1; index >= 0; index--) {
            macros.add(ObjectMacro.of("M" + String.format("%05d", index), body));
        }
        return macros;
    }

    /**
     * Creates one object-like fixture macro.
     *
     * @param name the exact name
     * @param body the body text
     * @return a new definition
     */
    @org.jetbrains.annotations.NotNull
    private static ObjectMacro macro(@org.jetbrains.annotations.NotNull final String name,
                                     @org.jetbrains.annotations.NotNull final String body) {
        return ObjectMacro.of(name, TokenSlice.of(MiniCpp.tokens(body), 0, 1));
    }

    /**
     * Counts how often the table reads the name of a definition.
     *
     * @param name the exact name
     * @param reads incremented by every read of a name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record CountingMacro(@NotNull String name, @NotNull AtomicLong reads) implements ProceduralMacro {

        /**
         * Counts and answers one read of the name.
         *
         * @return the exact name
         */
        @NotNull
        @Override
        public String name() {
            this.reads.incrementAndGet();
            return this.name;
        }

        /**
         * Selects object-like invocation.
         *
         * @return {@link InvocationShape#OBJECT_LIKE}
         */
        @NotNull
        @Override
        public InvocationShape shape() {
            return InvocationShape.OBJECT_LIKE;
        }

        /**
         * Rejects expansion, which building a table never asks for.
         *
         * @param invocation ignored invocation
         * @param out ignored emitter
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final MacroInvocation invocation, @NotNull final TokenEmitter out) {
            throw new AssertionError("a table expands no macro");
        }
    }
}

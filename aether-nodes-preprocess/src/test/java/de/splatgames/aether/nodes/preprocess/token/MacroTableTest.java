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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;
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
    @Timeout(60)
    @DisplayName("bulk-construction CPU work scales with definition count")
    void bulkLoadsTenThousandDefinitions() {
        final List<MacroDefinition> warmup = macros(1_000);
        final List<MacroDefinition> smallerDefinitions = macros(2_500);
        final List<MacroDefinition> largerDefinitions = macros(10_000);
        final int repetitions = 10;
        assertThat(MacroTable.of(warmup).size()).isEqualTo(1_000);
        // Both sizes run compiled before anything is measured; a first sample taken while one side is still
        // interpreted compares compilation states rather than work.
        for (int round = 0; round < 20; round++) {
            assertThat(MacroTable.of(smallerDefinitions).size()).isEqualTo(2_500);
            assertThat(MacroTable.of(largerDefinitions).size()).isEqualTo(10_000);
        }
        final AtomicReference<MacroTable> smaller = new AtomicReference<>();
        final AtomicReference<MacroTable> larger = new AtomicReference<>();

        // The least of balanced alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 100; sample++) {
            if (sample % 2 == 0) {
                smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> {
                    for (int iteration = 0; iteration < repetitions; iteration++) {
                        smaller.set(MacroTable.of(smallerDefinitions));
                    }
                }));
                largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> {
                    for (int iteration = 0; iteration < repetitions; iteration++) {
                        larger.set(MacroTable.of(largerDefinitions));
                    }
                }));
            } else {
                largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> {
                    for (int iteration = 0; iteration < repetitions; iteration++) {
                        larger.set(MacroTable.of(largerDefinitions));
                    }
                }));
                smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> {
                    for (int iteration = 0; iteration < repetitions; iteration++) {
                        smaller.set(MacroTable.of(smallerDefinitions));
                    }
                }));
            }
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertAll(
                () -> assertThat(larger.get().size()).isEqualTo(10_000),
                () -> assertThat(largerWork)
                        .as("CPU work for four times as many macro definitions")
                        .isLessThan(smallerWork * 9L));
    }

    /**
     * Creates reverse-ordered numbered macro definitions.
     *
     * @param count definition count
     * @return mutable fixture list
     */
    @NotNull
    private static List<MacroDefinition> macros(final int count) {
        final ArrayList<MacroDefinition> macros = new ArrayList<>(count);
        for (int index = count - 1; index >= 0; index--) {
            macros.add(macro("M" + String.format("%05d", index), "1"));
        }
        return macros;
    }

    /**
     * Measures current-thread CPU work without using elapsed wall time.
     *
     * @param action work to measure
     * @return consumed current-thread CPU nanoseconds of one run
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    private static long cpuNanos(@NotNull final Runnable action) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        // The CPU clock of Windows advances in steps of about 16 ms. The work repeats until it spans five steps.
        final long first = bean.getCurrentThreadCpuTime();
        long started = first;
        while (started == first) {
            started = bean.getCurrentThreadCpuTime();
        }
        final long enough = (started - first) * 5L;
        long runs = 0L;
        long spent;
        do {
            action.run();
            runs++;
            spent = bean.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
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
}

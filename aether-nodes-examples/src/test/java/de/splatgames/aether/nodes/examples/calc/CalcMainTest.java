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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies multi-source calculator composition and aggregate diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalcMainTest {

    @Test
    @DisplayName("several source units retain successful values and render failures with their unit names")
    void composesSeveralLines() {
        final CalcMain.Outcome outcome = CalcMain.run(
                List.of("1 + 2", "1 + * 2", "(4 - 1) * 3"));

        Golden.assertMatches(
                Path.of("src/test/resources/examples/calc/main/three-lines.txt"),
                outcome.rendered());
        assertAll(
                () -> assertEquals(List.of(3L, 9L), outcome.values()),
                () -> assertTrue(outcome.failed()),
                () -> assertTrue(outcome.rendered().contains("line-2.calc:1:4")),
                () -> assertEquals(1, occurrences(outcome.rendered(), "error[AN0200]")));
    }

    @Test
    @DisplayName("an empty batch has no values, diagnostics or failure")
    void emptyBatch() {
        final CalcMain.Outcome outcome = CalcMain.run(List.of());

        assertAll(
                () -> assertEquals(List.of(), outcome.values()),
                () -> assertEquals("", outcome.rendered()),
                () -> assertFalse(outcome.failed()));
    }

    @Test
    @DisplayName("batch composition rejects a null list and null elements")
    void nullInputIsRejected() {
        @Nullable final List<String> lines = null;
        final List<String> withNull = new java.util.ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertEquals("lines", assertThrows(
                        NullPointerException.class, () -> CalcMain.run(lines)).getMessage()),
                () -> assertEquals("lines[0]", assertThrows(
                        NullPointerException.class, () -> CalcMain.run(withNull)).getMessage()));
    }

    /**
     * Counts non-overlapping occurrences without regular-expression semantics.
     *
     * @param text text to inspect
     * @param needle non-empty literal to count
     * @return the number of occurrences
     */
    private static int occurrences(@org.jetbrains.annotations.NotNull final String text,
                                   @org.jetbrains.annotations.NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while (true) {
            final int found = text.indexOf(needle, offset);
            if (found < 0) {
                return count;
            }
            count++;
            offset = found + needle.length();
        }
    }
}

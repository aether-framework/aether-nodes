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

package de.splatgames.aether.nodes.benchmarks.syntax;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEdit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structural and source-text results for small edit batches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxEditorBenchmarkTest {

    @Test
    @DisplayName("one replacement finishes repeatedly through fresh editors and yields one text edit")
    void appliesOneEdit() {
        final SyntaxEditorBenchmark benchmark = benchmark(1);
        final SyntaxEdit first = benchmark.finish();
        final SyntaxEdit second = benchmark.finish();

        assertAll(
                () -> assertThat(first.newTree().textLength()).isEqualTo(4104),
                () -> assertThat(second.newTree().textLength()).isEqualTo(4104),
                () -> assertThat(benchmark.finishWithTextEdits()).hasSize(1));
    }

    @Test
    @DisplayName("eight replacements yield eight applicable source edits")
    void appliesEightEdits() {
        final String original = BenchmarkInputs.config(4096);
        final SyntaxEditorBenchmark benchmark = benchmark(8);
        final SyntaxEdit structural = benchmark.finish();
        final List<TextEdit> edits = benchmark.finishWithTextEdits();
        final StringBuilder applied = new StringBuilder(original);
        for (int index = edits.size() - 1; index >= 0; index--) {
            final TextEdit edit = edits.get(index);
            applied.replace(edit.span().range().start(), edit.span().range().end(), edit.replacement());
        }

        assertAll(
                () -> assertThat(structural.newTree().textLength()).isEqualTo(4124),
                () -> assertThat(edits).hasSize(8),
                () -> assertThat(applied.toString()).isEqualTo(structural.newTree().text()),
                () -> assertThat(countOccurrences(structural.newTree().text(), "renamed_key")).isEqualTo(8));
    }

    @Test
    @DisplayName("non-positive and unavailable edit counts are rejected during setup")
    void rejectsInvalidEditCounts() {
        final SyntaxEditorBenchmark zero = new SyntaxEditorBenchmark();
        zero.sourceChars = 4096;
        zero.edits = 0;
        final SyntaxEditorBenchmark tooMany = new SyntaxEditorBenchmark();
        tooMany.sourceChars = 4096;
        tooMany.edits = 10_000;

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(zero::setUp)
                        .withMessageContaining("0"),
                () -> assertThatIllegalStateException().isThrownBy(tooMany::setUp)
                        .withMessageContaining("10000"));
    }

    /**
     * Creates and sets up a small editor benchmark for the requested batch size.
     *
     * @param edits the positive edit count
     * @return prepared benchmark state
     */
    @NotNull
    private static SyntaxEditorBenchmark benchmark(final int edits) {
        final SyntaxEditorBenchmark benchmark = new SyntaxEditorBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.edits = edits;
        benchmark.setUp();
        return benchmark;
    }

    /**
     * Counts non-overlapping occurrences without using a regular expression.
     *
     * @param text the text to inspect
     * @param needle the non-empty substring to count
     * @return the occurrence count
     */
    private static int countOccurrences(@NotNull final String text, @NotNull final String needle) {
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

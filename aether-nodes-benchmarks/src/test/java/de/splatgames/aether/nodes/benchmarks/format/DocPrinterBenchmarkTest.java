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

package de.splatgames.aether.nodes.benchmarks.format;

import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.PrintOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the pinned code, fill and nested document output shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocPrinterBenchmarkTest {

    @Test
    @DisplayName("small code, fill and nested documents retain pinned width-100 output")
    void printsPreparedDocuments() {
        final DocPrinterBenchmark benchmark = new DocPrinterBenchmark();
        benchmark.methods = 10;
        benchmark.words = 100;
        benchmark.depth = 100;
        benchmark.setUp();
        final String code = benchmark.printCode();
        final String fill = benchmark.printFill();
        final String nested = benchmark.printNested();
        final int longestFillLine = fill.lines().mapToInt(String::length).max().orElseThrow();

        assertAll(
                () -> assertThat(code).hasSize(4110).hasLineCount(115).startsWith("""
                        public static long method0() {
                            total = total + compute(argument0, value0, "text 0");
                        """),
                () -> assertThat(fill).hasSize(686).hasLineCount(8),
                () -> assertThat(longestFillLine).isLessThanOrEqualTo(100),
                () -> assertThat(nested).hasSize(303).hasLineCount(103));
    }

    @Test
    @DisplayName("eight nested groups fit on one line without inserted whitespace")
    void printsShallowNestingFlat() {
        final DocPrinter printer = DocPrinter.create(PrintOptions.defaults().withLineWidth(100));

        assertThat(printer.print(DocPrinterBenchmark.nested(8))).isEqualTo("((((((((x))))))))");
    }

    @Test
    @DisplayName("zero methods produce an empty document")
    void handlesEmptyCode() {
        final DocPrinter printer = DocPrinter.create(PrintOptions.defaults().withLineWidth(100));

        assertThat(printer.print(DocPrinterBenchmark.code(0))).isEmpty();
    }

    @Test
    @DisplayName("document generators reject negative sizes")
    void rejectsNegativeSizes() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DocPrinterBenchmark.code(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DocPrinterBenchmark.fill(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DocPrinterBenchmark.nested(-1))
                        .withMessageContaining("-1"));
    }
}

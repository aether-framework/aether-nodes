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

package de.splatgames.aether.nodes.benchmarks.kits;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic line-kit benchmark fixtures and smoke invocations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LinesBenchmarkTest {

    @Test
    @DisplayName("materializes prepared classification lines during trial setup")
    void materializesPreparedClassificationLinesDuringTrialSetup() throws IOException {
        final MethodModel setUp = ClassFile.of().parse(benchmarkClassBytes()).methods().stream()
                .filter(method -> method.methodName().equalsString("setUp"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing trial setup method"));
        final boolean materializesPreparedText = setUp.code().orElseThrow().elementList().stream()
                .filter(InvokeInstruction.class::isInstance)
                .map(InvokeInstruction.class::cast)
                .anyMatch(instruction -> instruction.name().equalsString("text")
                        && instruction.owner().asInternalName().equals(
                                "de/splatgames/aether/nodes/kit/lines/LogicalLine"));

        assertThat(materializesPreparedText).isTrue();
    }

    @Test
    @DisplayName("splits the next assignment after every tenth physical line")
    void splitsTheNextAssignmentAfterEveryTenthLine() {
        final String input = """
                [s]
                a = 1
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                c = 3
                d = 4
                """;
        final String expectedBackslash = """
                [s]
                a = \\
                    1
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                c = \\
                    3
                d = 4
                """;
        final String expectedIndentation = """
                [s]
                a =
                    1
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                b = 2
                c =
                    3
                d = 4
                """;

        assertAll(
                () -> assertThat(LinesBenchmark.continued(input, true)).isEqualTo(expectedBackslash),
                () -> assertThat(LinesBenchmark.continued(input, false)).isEqualTo(expectedIndentation));
    }

    @Test
    @DisplayName("leaves assignment-free and empty text unchanged and preserves a missing final LF")
    void leavesTextWithoutAssignmentsAndEmptyTextUnchanged() {
        final String withoutAssignments = "# x\n[s]\n";

        assertAll(
                () -> assertThat(LinesBenchmark.continued("", true)).isEmpty(),
                () -> assertThat(LinesBenchmark.continued(withoutAssignments, true))
                        .isEqualTo(withoutAssignments),
                () -> assertThat(LinesBenchmark.continued(withoutAssignments, false))
                        .isEqualTo(withoutAssignments),
                () -> assertThat(LinesBenchmark.continued("a = 1", true))
                        .isEqualTo("a = \\\n    1"),
                () -> assertThat(LinesBenchmark.continued("a = 1", false))
                        .isEqualTo("a =\n    1"),
                () -> assertThatThrownBy(() -> LinesBenchmark.continued(null, true))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("base"));
    }

    @Test
    @DisplayName("reads and classifies the deterministic four-kibibyte fixture")
    void readsFourKibibytes() {
        final LinesBenchmark benchmark = new LinesBenchmark();
        benchmark.size = 4096;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.plainText()).hasSize(4_099),
                () -> assertThat(benchmark.plainText().chars().filter(character -> character == '\n').count())
                        .isEqualTo(319L),
                () -> assertThat(benchmark.backslashText()).hasSize(4_285),
                () -> assertThat(benchmark.backslashText().chars().filter(character -> character == '\n').count())
                        .isEqualTo(350L),
                () -> assertThat(benchmark.backslashText().chars().filter(character -> character == '\\').count())
                        .isEqualTo(31L),
                () -> assertThat(benchmark.indentationText()).hasSize(4_223),
                () -> assertThat(benchmark.indentationText().chars().filter(character -> character == '\n').count())
                        .isEqualTo(350L),
                () -> assertThat(benchmark.readNone()).isEqualTo(319),
                () -> assertThat(benchmark.readBackslash()).isEqualTo(319),
                () -> assertThat(benchmark.readIndentation()).isEqualTo(319),
                () -> assertThat(benchmark.classify()).isEqualTo(83),
                () -> assertThat(benchmark.logicalText().length()).isEqualTo(4_223),
                () -> assertThat(benchmark.logicalText().lineCount()).isEqualTo(319),
                () -> assertThat(benchmark.logicalText().hasJoins()).isTrue());
    }

    @Test
    @DisplayName("reads the empty fixture")
    void readsTheEmptyText() {
        final LinesBenchmark benchmark = new LinesBenchmark();
        benchmark.size = 0;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.plainText()).isEmpty(),
                () -> assertThat(benchmark.backslashText()).isEmpty(),
                () -> assertThat(benchmark.indentationText()).isEmpty(),
                () -> assertThat(benchmark.readNone()).isZero(),
                () -> assertThat(benchmark.readBackslash()).isZero(),
                () -> assertThat(benchmark.readIndentation()).isZero(),
                () -> assertThat(benchmark.classify()).isZero(),
                () -> assertThat(benchmark.logicalText().length()).isZero());
    }

    /**
     * Reads the benchmark class bytes to verify that setup, rather than classification, materializes line text.
     *
     * @return complete benchmark class file
     * @throws IOException if the compiled class cannot be read
     */
    @NotNull
    private static byte[] benchmarkClassBytes() throws IOException {
        try (InputStream input = Objects.requireNonNull(
                LinesBenchmark.class.getResourceAsStream("LinesBenchmark.class"),
                "benchmark class bytes are unavailable")) {
            return input.readAllBytes();
        }
    }
}

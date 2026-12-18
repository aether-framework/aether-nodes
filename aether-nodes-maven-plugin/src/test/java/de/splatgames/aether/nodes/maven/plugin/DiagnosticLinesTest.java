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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies short-format diagnostic classification across path and label traps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticLinesTest {

    /**
     * Stores the literal classification corpus in observation order.
     */
    @NotNull
    private static final List<String> LINES = List.of(
            "a.calc:3:7: error[CALC0001]: bad",
            "C:\\src\\a.calc:3:7: warning[CALC0101]: w",
            "error[AN0811]: no input files",
            "a.calc:1:1: internal error[AN0850]: boom",
            "a.calc:2:1: note: see here",
            "help: try this",
            "hint[H1]: h",
            "info: i",
            "warning: unused",
            "a.calc: error[CALC0001]: m (invalid span 3..9)",
            "<unknown source 7>: warning: m (3..5)",
            "/tmp/a: b/x.calc:1:1: warning[W]: m",
            "/tmp/error: x/a.calc:1:1: warning[W]: m",
            "a:١:٢: note: b.calc:1:1: error[E]: m",
            "a.calc:1:1: errors[X]: m",
            "error",
            "Error[X]: m",
            "  --> a.calc:1:1",
            "Größe.calc:1:1: error[E]: ü",
            "timings: scan 3 ms");

    @Test
    @DisplayName("the path and label trap corpus matches the committed log-level golden")
    void matchesGoldenCorpus() {
        final StringBuilder actual = new StringBuilder();
        for (final String line : LINES) {
            actual.append(DiagnosticLines.classify(line)).append('|').append(line).append('\n');
        }

        Golden.assertMatches(
                Path.of("src/test/resources/de/splatgames/aether/nodes/maven/plugin/log-levels.golden"),
                actual.toString());
    }

    @ParameterizedTest(name = "{0} maps to {1}")
    @CsvSource({
        "'internal error[X]: x', ERROR",
        "'error[X]: x', ERROR",
        "'warning[W]: x', WARN",
        "'info: x', INFO",
        "'hint: x', INFO",
        "'note: x', INFO",
        "'help: x', INFO"
    })
    @DisplayName("each locationless short-format label maps directly")
    void classifiesEachLocationlessLabel(@NotNull final String line,
            @NotNull final DiagnosticLines.Level expected) {
        assertThat(DiagnosticLines.classify(line)).isEqualTo(expected);
    }

    @Test
    @DisplayName("a leading empty prefix does not stop later path-label classification")
    void continuesAfterLeadingSeparator() {
        assertThat(DiagnosticLines.classify(": x: error[E]: m")).isEqualTo(DiagnosticLines.Level.ERROR);
    }

    @Test
    @DisplayName("classify rejects a null line")
    void rejectsNullLine() {
        assertThatThrownBy(() -> DiagnosticLines.classify(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("line");
    }
}

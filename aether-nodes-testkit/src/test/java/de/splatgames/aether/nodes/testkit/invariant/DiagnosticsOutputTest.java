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

package de.splatgames.aether.nodes.testkit.invariant;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.dump.TinyLanguage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies extraction and validation of diagnostic invariant inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsOutputTest {

    @Test
    @DisplayName("extracts the source map and diagnostics from a language result")
    void extractsLanguageResult() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.parse("a + ?");

        final DiagnosticsOutput output = DiagnosticsOutput.of(result);

        assertAll(
                () -> assertThat(output.sources()).isSameAs(result.sources()),
                () -> assertThat(output.diagnostics()).isSameAs(result.diagnostics()));
    }

    @Test
    @DisplayName("rejects null components and result")
    void rejectsNulls() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.parse("");

        assertThatNullPointerException()
                .isThrownBy(() -> new DiagnosticsOutput(null, result.diagnostics()))
                .withMessage("sources");
        assertThatNullPointerException()
                .isThrownBy(() -> new DiagnosticsOutput(result.sources(), null))
                .withMessage("diagnostics");
        assertThatNullPointerException()
                .isThrownBy(() -> DiagnosticsOutput.of(null))
                .withMessage("result");
    }
}

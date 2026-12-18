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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies parsed-output snapshots, bounds and the shared empty value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParsedToolOutputTest {

    @Test
    @DisplayName("rejects null diagnostics and negative unparsed counts")
    void rejectsInvalidComponents() {
        assertThatNullPointerException().isThrownBy(() -> new ParsedToolOutput(null, 0));
        assertThatNullPointerException().isThrownBy(() -> new ParsedToolOutput(
                java.util.Arrays.asList((ToolDiagnostic) null), 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new ParsedToolOutput(List.of(), -1));
    }

    @Test
    @DisplayName("copies diagnostics and exposes an unmodifiable list")
    void copiesDiagnostics() {
        final List<ToolDiagnostic> source = new ArrayList<>();
        source.add(ToolDiagnostic.of(ToolSeverity.WARNING, "warning"));
        final ParsedToolOutput output = new ParsedToolOutput(source, 2);
        source.clear();

        assertThat(output.diagnostics()).extracting(ToolDiagnostic::message).containsExactly("warning");
        assertThat(output.unparsedLines()).isEqualTo(2);
        assertThatThrownBy(() -> output.diagnostics().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("returns one shared empty result")
    void returnsSharedEmptyResult() {
        assertThat(ParsedToolOutput.empty()).isSameAs(ParsedToolOutput.empty());
        assertThat(ParsedToolOutput.empty()).isEqualTo(new ParsedToolOutput(List.of(), 0));
    }
}

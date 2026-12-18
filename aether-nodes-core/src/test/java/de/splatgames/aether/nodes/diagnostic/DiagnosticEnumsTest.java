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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeForm;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import de.splatgames.aether.nodes.diagnostic.message.ArgKind;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Freezes diagnostic enum names and declaration order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticEnumsTest {

    @Test
    @DisplayName("diagnostic enum constants retain their declared names and order")
    void freezesNamesAndOrder() {
        assertAll(
                () -> assertThat(ArgKind.values()).extracting(Enum::name).containsExactly(
                        "TEXT", "CODE", "SYMBOL", "TYPE", "KEYWORD", "PATH", "NUMBER"),
                () -> assertThat(LabelStyle.values()).extracting(Enum::name)
                        .containsExactly("PRIMARY", "SECONDARY"),
                () -> assertThat(NoteKind.values()).extracting(Enum::name).containsExactly("NOTE", "HELP"),
                () -> assertThat(Applicability.values()).extracting(Enum::name).containsExactly(
                        "MACHINE_APPLICABLE", "MAYBE_INCORRECT", "HAS_PLACEHOLDERS", "UNSPECIFIED"),
                () -> assertThat(SuggestionStyle.values()).extracting(Enum::name).containsExactly(
                        "AUTO", "INLINE", "DIFF", "MESSAGE_ONLY", "TOOL_ONLY"),
                () -> assertThat(DiagnosticTag.values()).extracting(Enum::name)
                        .containsExactly("UNNECESSARY", "DEPRECATED"),
                () -> assertThat(CodeForm.values()).extracting(Enum::name)
                        .containsExactly("NUMERIC", "IDENTIFIER"),
                () -> assertThat(MessageStyle.values()).extracting(Enum::name).containsExactly(
                        "LOWERCASE_NO_PERIOD", "SENTENCE", "UNCHECKED"),
                () -> assertThat(ExplanationRequirement.values()).extracting(Enum::name).containsExactly(
                        "NONE", "ERRORS_AND_WARNINGS", "ALL"));
    }
}

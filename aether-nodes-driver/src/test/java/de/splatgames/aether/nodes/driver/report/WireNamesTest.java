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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.LabelStyle;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.ArgKind;
import de.splatgames.aether.nodes.diagnostic.render.OriginKind;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins every enum spelling shared by diagnostic wire formats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WireNamesTest {

    @Test
    @DisplayName("all diagnostic and driver enums use their literal kebab spellings")
    void spellsAndParsesEveryConstant() {
        assertSpellings(Severity.class, Severity.values(),
                new String[]{"hint", "info", "warning", "error", "bug"});
        assertSpellings(LabelStyle.class, LabelStyle.values(),
                new String[]{"primary", "secondary"});
        assertSpellings(NoteKind.class, NoteKind.values(),
                new String[]{"note", "help"});
        assertSpellings(Applicability.class, Applicability.values(),
                new String[]{"machine-applicable", "maybe-incorrect", "has-placeholders", "unspecified"});
        assertSpellings(SuggestionStyle.class, SuggestionStyle.values(),
                new String[]{"auto", "inline", "diff", "message-only", "tool-only"});
        assertSpellings(DiagnosticTag.class, DiagnosticTag.values(),
                new String[]{"unnecessary", "deprecated"});
        assertSpellings(ArgKind.class, ArgKind.values(),
                new String[]{"text", "code", "symbol", "type", "keyword", "path", "number"});
        assertSpellings(OriginKind.class, OriginKind.values(),
                new String[]{"included", "expanded", "synthetic"});
        assertSpellings(OutputKind.class, OutputKind.values(),
                new String[]{"source", "class", "resource", "interface", "executable", "other"});
        assertSpellings(ExitCode.class, ExitCode.values(),
                new String[]{"success", "compilation-failed", "usage", "environment", "internal-error", "cancelled"});
    }

    @Test
    @DisplayName("an unknown spelling has no enum value")
    void returnsNullForUnknownSpelling() {
        assertThat(WireNames.parse(Severity.class, "ERROR")).isNull();
    }

    @Test
    @DisplayName("null spelling inputs are rejected by name")
    void rejectsNullInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WireNames.kebab(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WireNames.parse(null, "error"))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WireNames.parse(Severity.class, null))
                        .withMessage("text"));
    }

    /**
     * Pins one enum's complete spelling table and verifies the inverse for every row.
     *
     * @param type enum class
     * @param values constants in declaration order
     * @param expected literal spellings in the same order
     * @param <E> enum type
     */
    private static <E extends Enum<E>> void assertSpellings(@NotNull final Class<E> type,
            @NotNull final E[] values,
            @NotNull final String[] expected) {
        assertThat(values).hasSameSizeAs(expected);
        for (int index = 0; index < values.length; index++) {
            final int current = index;
            assertAll(
                    () -> assertThat(WireNames.kebab(values[current])).isEqualTo(expected[current]),
                    () -> assertThat(WireNames.parse(type, expected[current])).isSameAs(values[current]));
        }
    }
}

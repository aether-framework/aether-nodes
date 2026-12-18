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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies preprocessing diagnostic declarations, templates, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreprocessCodesTest {

    @Test
    @DisplayName("the preprocessing code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                PreprocessCodes.class,
                Path.of("src/test/resources/aether-codes/AN/PreprocessCodes.codes"),
                new CodeRange(400, 499, "preprocess"));

        final String[] ids = {
            "AN0400", "AN0401", "AN0402", "AN0403", "AN0404", "AN0420", "AN0421", "AN0422", "AN0423",
            "AN0424", "AN0425", "AN0426", "AN0427", "AN0428", "AN0429", "AN0430", "AN0431", "AN0432",
            "AN0433", "AN0434", "AN0435", "AN0436", "AN0440", "AN0441", "AN0442", "AN0443", "AN0444",
            "AN0445", "AN0446", "AN0447", "AN0448", "AN0449", "AN0450", "AN0451", "AN0452", "AN0453",
            "AN0460", "AN0461", "AN0462", "AN0463", "AN0464", "AN0465", "AN0466", "AN0467", "AN0468",
            "AN0469", "AN0470", "AN0471", "AN0480", "AN0481", "AN0482", "AN0483"
        };
        final String[] summaries = {
            "include not found", "include denied", "include cycle", "include depth limit reached",
            "invalid include request", "unknown directive", "conditional directive without opener",
            "conditional branch after else", "unterminated conditional", "conditional nesting too deep",
            "missing condition", "invalid condition", "division by zero in condition", "integer overflow in condition",
            "undefined identifier in condition", "malformed directive argument", "extra text after directive",
            "directive inside macro arguments", "invalid line number", "error directive", "warning directive",
            "unknown directive ignored", "macro redefined", "unterminated macro invocation",
            "wrong macro argument count", "invalid token paste", "stringize operator without parameter",
            "paste operator at body edge", "duplicate macro parameter", "unterminated substitution", "unknown macro",
            "macro refers to itself", "cannot stringize argument", "variadic name outside a variadic macro body",
            "malformed optional variadic group", "nested optional variadic group", "no pattern rule matches",
            "pattern macro local ambiguity", "metavariable used at a shallower repetition depth",
            "metavariable repetition counts differ", "repetition without repeating metavariable",
            "unknown metavariable", "fragment followed by a disallowed token", "repetition can match empty input",
            "pattern match state limit reached", "duplicate metavariable", "syntax context derivation too long",
            "macro hygiene ignored", "preprocessing step limit reached", "preprocessing output limit reached",
            "macro expansion output limit reached", "macro expansion depth limit reached"
        };
        final Severity[] severities = {
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.WARNING, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.BUG, Severity.WARNING,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR
        };
        final List<List<String>> parameters = List.of(
                List.of("request"), List.of("request", "reason"), List.of("resource"), List.of("limit"),
                List.of("request", "reason"), List.of("name"), List.of("keyword", "opener"),
                List.of("keyword", "elseKeyword"), List.of("keyword"), List.of("limit"), List.of("keyword"),
                List.of("detail"), List.of(), List.of(), List.of("name"), List.of("directive", "expected"),
                List.of("directive"), List.of("name"),
                List.of("text"), List.of("message"), List.of("message"), List.of("name"), List.of("name"),
                List.of("name"), List.of("name", "expected", "found"), List.of("left", "right"),
                List.of("operator"), List.of("operator"), List.of("name"), List.of(), List.of("name"),
                List.of("name"), List.of("name"), List.of("name"), List.of("name"), List.of("name"),
                List.of("name"), List.of("name", "detail"), List.of("name", "used", "bound"),
                List.of("name", "left", "other", "right"), List.of(), List.of("name"),
                List.of("name", "token"), List.of(), List.of("name", "limit"), List.of("name"),
                List.of("limit"), List.of("name", "detail"), List.of("limit"), List.of("limit", "unit"),
                List.of("name", "limit", "unit"), List.of("limit", "name"));
        final PreprocessCodes[] codes = PreprocessCodes.values();
        assertThat(codes).hasSize(52);
        for (int index = 0; index < codes.length; index++) {
            final PreprocessCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isSameAs(severities[current]),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)),
                    () -> assertThat(code.lint()).isEqualTo(expectedLint(code)));
        }
    }

    /**
     * Returns the one declared lint configuration.
     *
     * @param code the code under test
     * @return the self-reference lint information, or {@code null}
     */
    @Nullable
    private static LintInfo expectedLint(@NotNull final PreprocessCodes code) {
        if (code == PreprocessCodes.MACRO_SELF_REFERENCE) {
            return new LintInfo("self-reference", LintLevel.ALLOW, null);
        }
        return null;
    }
}

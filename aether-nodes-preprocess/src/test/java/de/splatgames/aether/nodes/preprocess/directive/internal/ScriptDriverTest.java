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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the driver's cached diagnostic descriptions still expose every rendering difference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptDriverTest {

    /**
     * Source with an invalid condition argument at 4..5 and else keywords at 7..11 and 13..17.
     */
    private static final String TEXT = "#if I\n#else\n#else\n";

    @Test
    @DisplayName("diagnostics that differ only in rendered primary text describe differently after caching")
    void primaryMessageDifferenceSurvivesCache() {
        final SourceUnit unit = unit();

        final List<String> first = ScriptDriver.compactDiagnostics(invalidCondition(unit, "I"));
        final List<String> second = ScriptDriver.compactDiagnostics(invalidCondition(unit, "J"));
        final List<String> repeated = ScriptDriver.compactDiagnostics(invalidCondition(unit, "I"));

        assertAll(
                () -> assertThat(first).containsExactly("AN0426@#0:4..5 invalid condition: I"),
                () -> assertThat(second).containsExactly("AN0426@#0:4..5 invalid condition: J"),
                () -> assertThat(repeated).containsExactly("AN0426@#0:4..5 invalid condition: I"));
    }

    @Test
    @DisplayName("diagnostics that differ only in secondary label text or anchor describe differently after caching")
    void secondaryAndAnchorDifferencesSurviveCache() {
        final SourceUnit unit = unit();

        final List<String> original = ScriptDriver.compactDiagnostics(
                afterElse(unit, 13, "the first else is here"));
        final List<String> relabeled = ScriptDriver.compactDiagnostics(
                afterElse(unit, 13, "the first #else is here"));
        final List<String> moved = ScriptDriver.compactDiagnostics(
                afterElse(unit, 7, "the first else is here"));

        assertAll(
                () -> assertThat(original).containsExactly(
                        "AN0422@#0:13..17 `else` after `else` [secondary #0:7..11 the first else is here]"),
                () -> assertThat(relabeled).containsExactly(
                        "AN0422@#0:13..17 `else` after `else` [secondary #0:7..11 the first #else is here]"),
                () -> assertThat(moved).containsExactly(
                        "AN0422@#0:7..11 `else` after `else` [secondary #0:7..11 the first else is here]"));
    }

    @Test
    @DisplayName("a cached description equals a fresh formatting of an equal diagnostic from another collector")
    void cachedDescriptionEqualsFreshFormatting() {
        final SourceUnit unit = unit();
        final Diagnostic cachedFirst = afterElse(unit, 13, "the first else is here").get(0);
        final String cached = ScriptDriver.compact(cachedFirst);
        final Diagnostic equal = afterElse(unit, 13, "the first else is here").get(0);

        assertAll(
                () -> assertThat(equal).isEqualTo(cachedFirst).isNotSameAs(cachedFirst),
                () -> assertThat(ScriptDriver.compact(equal)).isEqualTo(cached),
                () -> assertThat(ScriptDriver.describe(equal)).isEqualTo(cached));
    }

    /**
     * Creates the shared three-line source unit.
     *
     * @return a fresh standalone unit
     */
    @NotNull
    private static SourceUnit unit() {
        return SourceUnit.standalone(SourceText.of("script", TEXT));
    }

    /**
     * Reports one invalid-condition diagnostic on the condition argument.
     *
     * @param unit the source unit
     * @param detail the rendered detail argument
     * @return the finished diagnostics of a fresh collector
     */
    @NotNull
    private static DiagnosticList invalidCondition(@NotNull final SourceUnit unit, @NotNull final String detail) {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.error(PreprocessCodes.INVALID_CONDITION, unit.span(4, 5), Arg.text("detail", detail));
        return diagnostics.finish();
    }

    /**
     * Reports one branch-after-else diagnostic whose secondary label points at the first else.
     *
     * @param unit the source unit
     * @param anchorStart the start of the anchored else keyword
     * @param secondary the secondary label text
     * @return the finished diagnostics of a fresh collector
     */
    @NotNull
    private static DiagnosticList afterElse(@NotNull final SourceUnit unit,
            final int anchorStart,
            @NotNull final String secondary) {
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = diagnostics.build(
                        PreprocessCodes.CONDITIONAL_AFTER_ELSE,
                        unit.span(anchorStart, anchorStart + 4),
                        PreprocessCodes.CONDITIONAL_AFTER_ELSE.template().bind(
                                Arg.keyword("keyword", "else"),
                                Arg.keyword("elseKeyword", "else")))
                .secondary(unit.span(7, 11), secondary)
                .emitError();
        assertThat(proof).isNotNull();
        return diagnostics.finish();
    }
}

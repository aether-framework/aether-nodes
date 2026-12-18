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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.format.FormatCodes;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable formatter result accessors and success classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatResultTest {

    /**
     * Source unit used by edit fixtures.
     */
    @NotNull
    private static final SourceId UNIT = SourceId.of(3);

    @Test
    @DisplayName("the constructor snapshots edits and problems")
    void snapshotsListsAndExposesAccessors() {
        final List<TextEdit> edits = new ArrayList<>(List.of(
                new TextEdit(Span.of(UNIT, 0, 1), "x")));
        final List<SyntaxProblem> problems = new ArrayList<>(List.of(problem(FormatCodes.VERBATIM_ERRORS)));
        final FormatResult result = new FormatResult("x", true, edits, problems, false);
        edits.clear();
        problems.clear();

        assertAll(
                () -> assertThat(result.text()).isEqualTo("x"),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.edits()).containsExactly(
                        new TextEdit(Span.of(UNIT, 0, 1), "x")),
                () -> assertThat(result.problems()).containsExactly(problem(FormatCodes.VERBATIM_ERRORS)),
                () -> assertThat(result.succeeded()).isTrue());
    }

    @Test
    @DisplayName("detached results reject edit access even when unchanged or skipped")
    void rejectsEditsForDetachedInputs() {
        final FormatResult unchanged = new FormatResult("", false, null, List.of(), false);
        final FormatResult skipped = new FormatResult(
                "x", false, null, List.of(problem(FormatCodes.SKIPPED_ERRORS)), true);

        assertAll(
                () -> assertThatThrownBy(unchanged::edits)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("formatting edits need a source unit; the input tree is detached"),
                () -> assertThatThrownBy(skipped::edits)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("formatting edits need a source unit; the input tree is detached"));
    }

    @Test
    @DisplayName("bug problems and skipped results fail while informational problems succeed")
    void classifiesSuccess() {
        final FormatResult bug = new FormatResult(
                "x", false, List.of(), List.of(problem(FormatCodes.TOKENS_CHANGED)), false);
        final FormatResult info = new FormatResult(
                "x", false, List.of(), List.of(problem(FormatCodes.VERBATIM_ERRORS)), false);
        final FormatResult skipped = new FormatResult(
                "x", false, List.of(), List.of(problem(FormatCodes.SKIPPED_ERRORS)), true);

        assertAll(
                () -> assertThat(bug.succeeded()).isFalse(),
                () -> assertThat(info.succeeded()).isTrue(),
                () -> assertThat(skipped.succeeded()).isFalse());
    }

    @Test
    @DisplayName("returned lists are unmodifiable")
    void returnsUnmodifiableLists() {
        final FormatResult result = new FormatResult(
                "x", true, List.of(new TextEdit(Span.of(UNIT, 0, 1), "x")),
                List.of(problem(FormatCodes.VERBATIM_ERRORS)), false);

        assertAll(
                () -> assertThatThrownBy(() -> result.edits().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> result.problems().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("the summary is bounded and instances retain identity equality")
    void rendersSummaryAndRetainsIdentity() {
        final FormatResult result = new FormatResult(
                "abc", true, List.of(), List.of(problem(FormatCodes.TOKENS_CHANGED)), false);
        final FormatResult equalState = new FormatResult(
                "abc", true, List.of(), List.of(problem(FormatCodes.TOKENS_CHANGED)), false);

        assertAll(
                () -> assertThat(result.toString())
                        .isEqualTo("FormatResult[changed=true, succeeded=false, problems=1, length=3]"),
                () -> assertThat(result).isNotEqualTo(equalState));
    }

    /**
     * Builds one literal problem fixture for a format code.
     *
     * @param code format diagnostic code
     * @return problem over range zero
     */
    @NotNull
    private static SyntaxProblem problem(@NotNull final FormatCodes code) {
        return new SyntaxProblem(code, TextRange.empty(0), code.summary());
    }
}

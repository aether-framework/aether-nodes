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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable preprocessing reports and reusable builder behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreprocessReportTest {

    @Test
    @DisplayName("inactive ranges sort stably and binary lookup returns one unit slice")
    void sortsAndSelectsInactiveRanges() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit firstUnit = sources.addRoot(SourceText.of("first", "0123456789"));
        final SourceUnit secondUnit = sources.addRoot(SourceText.of("second", "0123456789"));
        final Span firstFive = firstUnit.span(5, 6);
        final Span zeroNine = firstUnit.span(9, 10);
        final Span zeroTwoShort = firstUnit.span(2, 3);
        final Span zeroTwoLong = firstUnit.span(2, 4);
        final PreprocessReport report = PreprocessReport.builder()
                .addInactiveRange(secondUnit.span(5, 6))
                .addInactiveRange(zeroNine)
                .addInactiveRange(zeroTwoShort)
                .addInactiveRange(zeroTwoLong)
                .build();

        assertAll(
                () -> assertThat(report.inactiveRanges()).containsExactly(
                        zeroTwoShort, zeroTwoLong, zeroNine, secondUnit.span(5, 6)),
                () -> assertThat(report.inactiveRanges(firstUnit.id())).containsExactly(
                        zeroTwoShort, zeroTwoLong, zeroNine),
                () -> assertThat(report.inactiveRanges(SourceId.of(7))).isEmpty(),
                () -> assertThat(firstFive).isEqualTo(firstUnit.span(5, 6)),
                () -> assertThatThrownBy(() -> report.inactiveRanges().add(firstFive))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("directives and includes retain insertion order in immutable lists")
    void retainsEventInsertionOrder() {
        final DirectiveOccurrence firstDirective = new DirectiveOccurrence(
                "a", Span.of(0, 0, 2), Span.of(0, 1, 2), true);
        final DirectiveOccurrence secondDirective = new DirectiveOccurrence(
                "b", Span.of(0, 2, 4), Span.of(0, 3, 4), false);
        final IncludeEdge firstEdge = new IncludeEdge(
                Span.of(0, 0, 2), "a", ResourceId.parse("mem:/a"), SourceId.of(1), IncludeEdgeKind.ENTERED);
        final IncludeEdge secondEdge = new IncludeEdge(
                Span.of(0, 2, 4), "b", null, null, IncludeEdgeKind.FAILED);
        final PreprocessReport report = PreprocessReport.builder()
                .addDirective(firstDirective)
                .addDirective(secondDirective)
                .addInclude(firstEdge)
                .addInclude(secondEdge)
                .build();

        assertAll(
                () -> assertThat(report.directives()).containsExactly(firstDirective, secondDirective),
                () -> assertThat(report.includes()).containsExactly(firstEdge, secondEdge),
                () -> assertThatThrownBy(() -> report.directives().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> report.includes().removeFirst())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a budget-exhausted report requires an error proof and counts are non-negative")
    void validatesBuilderState() {
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> PreprocessReport.builder().budgetExhausted(true).build())
                        .withMessage("a budget-exhausted report requires an error proof"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> PreprocessReport.builder().steps(-1L))
                        .withMessage("steps must be non-negative, got -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> PreprocessReport.builder().outputSize(-1L))
                        .withMessage("outputSize must be non-negative, got -1"));
    }

    @Test
    @DisplayName("builder collection entries and range lookup reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullReferences() {
        final PreprocessReport.Builder builder = PreprocessReport.builder();
        final PreprocessReport report = builder.build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.addInactiveRange(null))
                        .withMessage("range"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.addDirective(null))
                        .withMessage("directive"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.addInclude(null))
                        .withMessage("edge"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> report.inactiveRanges(null))
                        .withMessage("unit"));
    }

    @Test
    @DisplayName("reports compare structurally and hash proof presence rather than collector identity")
    void comparesStructurally() {
        final ErrorReported firstProof = Diagnostics.create().error("first");
        final ErrorReported secondProof = Diagnostics.create().error("second");
        final PreprocessReport first = PreprocessReport.builder()
                .errorProof(firstProof)
                .steps(12L)
                .outputSize(40L)
                .build();
        final PreprocessReport equal = PreprocessReport.builder()
                .errorProof(secondProof)
                .steps(12L)
                .outputSize(40L)
                .build();
        final PreprocessReport different = PreprocessReport.builder()
                .errorProof(secondProof)
                .steps(13L)
                .outputSize(40L)
                .build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(first.toString()).isEqualTo(
                        "PreprocessReport[inactiveRanges=0, directives=0, includes=0, steps=12, "
                                + "outputSize=40, budgetExhausted=false, failed=true]"));
    }

    @Test
    @DisplayName("repeated builds are independent snapshots and later mutations do not alter earlier reports")
    void buildsIndependentSnapshots() {
        final PreprocessReport.Builder builder = PreprocessReport.builder().steps(1L);
        final PreprocessReport first = builder.build();
        final PreprocessReport equal = builder.build();
        builder.addInactiveRange(Span.of(0, 0, 1)).steps(2L);
        final PreprocessReport changed = builder.build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal).isNotSameAs(equal),
                () -> assertThat(first.inactiveRanges()).isEqualTo(List.of()),
                () -> assertThat(first.steps()).isEqualTo(1L),
                () -> assertThat(changed.inactiveRanges()).containsExactly(Span.of(0, 0, 1)),
                () -> assertThat(changed.steps()).isEqualTo(2L));
    }
}

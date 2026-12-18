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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive-line span validation, argument selection, eager text, and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveLineTest {

    @Test
    @DisplayName("the rest-of-line factory trims only spaces and tabs")
    void trimsOnlySpacesAndTabs() {
        final SourceUnit ordinary = unit("#if\t x \t");
        final SourceUnit formFeed = unit("#if\fx");
        final SourceUnit blank = unit("#endif   ");

        final DirectiveLine ordinaryLine = DirectiveLine.of(
                ordinary, ordinary.span(0, 8), ordinary.span(1, 3));
        final DirectiveLine formFeedLine = DirectiveLine.of(
                formFeed, formFeed.span(0, 5), formFeed.span(1, 3));
        final DirectiveLine blankLine = DirectiveLine.of(
                blank, blank.span(0, 9), blank.span(1, 6));

        assertAll(
                () -> assertThat(ordinaryLine.argument()).isEqualTo(ordinary.span(5, 6)),
                () -> assertThat(ordinaryLine.argumentText()).isEqualTo("x"),
                () -> assertThat(formFeedLine.argument()).isEqualTo(formFeed.span(3, 5)),
                () -> assertThat(formFeedLine.argumentText()).isEqualTo("\fx"),
                () -> assertThat(blankLine.argument()).isEqualTo(blank.span(9, 9)),
                () -> assertThat(blankLine.argumentText()).isEmpty());
    }

    @Test
    @DisplayName("the explicit factory retains its engine-selected argument")
    void explicitFactoryRetainsArgument() {
        final SourceUnit unit = unit("#if x // c");
        final DirectiveLine line = DirectiveLine.of(
                unit, unit.span(0, 10), unit.span(1, 3), unit.span(4, 5));

        assertAll(
                () -> assertThat(line.unit()).isSameAs(unit),
                () -> assertThat(line.line()).isEqualTo(unit.span(0, 10)),
                () -> assertThat(line.nameSpan()).isEqualTo(unit.span(1, 3)),
                () -> assertThat(line.name()).isEqualTo("if"),
                () -> assertThat(line.argument()).isEqualTo(unit.span(4, 5)),
                () -> assertThat(line.argumentText()).isEqualTo("x"));
    }

    @Test
    @DisplayName("the factories reject null arguments by parameter name")
    void factoriesRejectNullArguments() {
        final SourceUnit unit = unit("#if x");
        final Span line = unit.span(0, 5);
        final Span name = unit.span(1, 3);
        final Span argument = unit.span(4, 5);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveLine.of(null, line, name))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveLine.of(unit, null, name))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveLine.of(unit, line, null))
                        .withMessage("nameSpan"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DirectiveLine.of(unit, line, name, null))
                        .withMessage("argument"),
                () -> assertThat(DirectiveLine.of(unit, line, name, argument).argument()).isEqualTo(argument));
    }

    @Test
    @DisplayName("the factories reject spans from another source unit")
    void factoriesRejectSpansFromAnotherUnit() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("one", "#if x"));
        final SourceUnit other = map.addRoot(SourceText.of("two", "#if x"));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(unit, other.span(0, 5), unit.span(1, 3)))
                        .withMessageContaining("line belongs"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(unit, unit.span(0, 5), other.span(1, 3)))
                        .withMessageContaining("nameSpan belongs"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(
                                unit, unit.span(0, 5), unit.span(1, 3), other.span(4, 5)))
                        .withMessageContaining("argument belongs"));
    }

    @Test
    @DisplayName("the factories reject spans outside the directive and unit bounds")
    void factoriesRejectInvalidBounds() {
        final SourceUnit unit = unit("#if xx");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(
                                unit, Span.of(unit.id(), 0, 7), unit.span(1, 3)))
                        .withMessageContaining("exceeds unit length"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(unit, unit.span(0, 6), unit.span(1, 1)))
                        .withMessageContaining("must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(unit, unit.span(0, 2), unit.span(1, 3)))
                        .withMessageContaining("outside line"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(
                                unit, unit.span(0, 6), unit.span(1, 3), unit.span(2, 3)))
                        .withMessageContaining("precedes name end"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DirectiveLine.of(
                                unit, unit.span(0, 5), unit.span(1, 3), unit.span(4, 6)))
                        .withMessageContaining("exceeds line end"));
    }

    @Test
    @DisplayName("the short string form is structural and literal")
    void shortStringFormIsLiteral() {
        final SourceUnit unit = unit("#if ab");
        final DirectiveLine line = DirectiveLine.of(unit, unit.span(0, 6), unit.span(1, 3));

        assertThat(line.toString())
                .isEqualTo("DirectiveLine[name=if, line=#0:0..6, argument=#0:4..6]");
    }

    @Test
    @DisplayName("the bounded string form never splits a surrogate pair")
    void boundedStringFormPreservesSurrogatePairs() {
        final String name = "a".repeat(63) + "😀" + "b".repeat(35);
        final SourceUnit unit = unit("#" + name);
        final DirectiveLine line = DirectiveLine.of(unit, unit.span(0, 101), unit.span(1, 101));

        assertThat(line.toString()).isEqualTo(
                "DirectiveLine[name=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa..., "
                        + "line=#0:0..101, argument=#0:101..101]");
    }

    @Test
    @DisplayName("the bounded string form retains exactly 64 ASCII name units")
    void boundedStringFormRetainsSixtyFourAsciiUnits() {
        final String name = "a".repeat(100);
        final SourceUnit unit = unit("#" + name);
        final DirectiveLine line = DirectiveLine.of(unit, unit.span(0, 101), unit.span(1, 101));

        assertThat(line.toString()).isEqualTo(
                "DirectiveLine[name=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa..., "
                        + "line=#0:0..101, argument=#0:101..101]");
    }

    /**
     * Creates an isolated source unit for one directive test.
     *
     * @param text the complete unit text
     * @return a new standalone unit named {@code test}
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test", text));
    }
}

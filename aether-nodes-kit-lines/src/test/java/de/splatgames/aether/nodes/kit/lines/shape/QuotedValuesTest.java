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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quote removal, escape decoding and logical-to-physical invalid-escape diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuotedValuesTest {

    @Test
    @DisplayName("surrounding quotes are removed and Java-like escapes are decoded")
    void unquotesAndDecodesValue() {
        final ClassifiedLine line = classified("k = \"a\\tb\"");
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.unquote(
                line, TextRange.of(4, 10), "\"", EscapeSyntax.javaLike(), diagnostics);
        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(value).isEqualTo("a\tb"),
                () -> assertThat(result.all()).isEmpty());
    }

    @Test
    @DisplayName("unknown escapes stay verbatim and report their physical range and label")
    void reportsUnknownEscape() {
        final ClassifiedLine line = classified("k = \"x\\qy\"");
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.unquote(
                line, TextRange.of(4, 10), "\"", EscapeSyntax.javaLike(), diagnostics);
        final DiagnosticList result = diagnostics.finish();
        final Diagnostic diagnostic = result.all().getFirst();

        assertAll(
                () -> assertThat(value).isEqualTo("x\\qy"),
                () -> assertThat(Objects.requireNonNull(diagnostic.code()).id()).isEqualTo("AN1012"),
                () -> assertThat(diagnostic.labels().getFirst().span())
                        .isEqualTo(Span.of(line.line().unit().id(), 6, 8)),
                () -> assertThat(Objects.requireNonNull(diagnostic.labels().getFirst().message()).toPlainString())
                        .isEqualTo("unknown escape"));
    }

    @Test
    @DisplayName("invalid-escape messages retain the exact source escape spelling")
    void reportsExactEscapeSpelling() {
        final ClassifiedLine line = classified("k = \"x\\qy\"");
        final Diagnostics diagnostics = Diagnostics.create();

        QuotedValues.unquote(line, TextRange.of(4, 10), "\"", EscapeSyntax.javaLike(), diagnostics);
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();

        assertThat(diagnostic.message().toPlainString()).isEqualTo("invalid escape sequence `\\q`");
    }

    @Test
    @DisplayName("unquoted values remain verbatim and emit no diagnostic")
    void leavesUnquotedValueVerbatim() {
        final ClassifiedLine line = classified("k = plain\\t");
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.unquote(
                line, TextRange.of(4, 11), "\"", EscapeSyntax.javaLike(), diagnostics);

        assertAll(
                () -> assertThat(value).isEqualTo("plain\\t"),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("a surrounded value ending in an escape reports a dangling escape")
    void reportsDanglingEscapeInsideQuotes() {
        final ClassifiedLine line = classified("k = \"a\\\"");
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.unquote(
                line, TextRange.of(4, 8), "\"", EscapeSyntax.none(), diagnostics);
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();

        assertAll(
                () -> assertThat(value).isEqualTo("a\\"),
                () -> assertThat(Objects.requireNonNull(diagnostic.code()).id()).isEqualTo("AN1012"),
                () -> assertThat(diagnostic.labels().getFirst().span())
                        .isEqualTo(Span.of(line.line().unit().id(), 6, 7)),
                () -> assertThat(Objects.requireNonNull(diagnostic.labels().getFirst().message()).toPlainString())
                        .isEqualTo("escape at end of value"));
    }

    @Test
    @DisplayName("escape problems in a joined value map through the removed physical indentation")
    void mapsJoinedEscapeProblem() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "k = \"a\n  \\qb\""));
        final LogicalLine line = LogicalLineReader.open(
                unit,
                Continuation.indentation(),
                LineLimits.defaults(),
                Diagnostics.create()).next();
        final ClassifiedLine classified = new ClassifiedLine(line, new LineShape.Entry(
                TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 11), null));
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.unquote(
                classified, TextRange.of(4, 11), "\"", EscapeSyntax.javaLike(), diagnostics);
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();

        assertAll(
                () -> assertThat(value).isEqualTo("a\n\\qb"),
                () -> assertThat(diagnostic.labels().getFirst().span())
                        .isEqualTo(Span.of(unit.id(), 9, 11)));
    }

    @Test
    @DisplayName("decode applies escapes to an unquoted range")
    void decodesUnquotedRange() {
        final ClassifiedLine line = classified("x\\ty");
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.decode(
                line, TextRange.of(0, 4), EscapeSyntax.javaLike(), diagnostics);

        assertAll(
                () -> assertThat(value).isEqualTo("x\ty"),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("an empty quote set disables unquoting")
    void acceptsEmptyQuoteSet() {
        final ClassifiedLine line = classified("\"x\\t\"");
        final Diagnostics diagnostics = Diagnostics.create();

        final String value = QuotedValues.unquote(
                line, TextRange.of(0, 5), "", EscapeSyntax.javaLike(), diagnostics);

        assertAll(
                () -> assertThat(value).isEqualTo("\"x\\t\""),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("operations reject null references and out-of-range logical ranges")
    void rejectsInvalidArguments() {
        final ClassifiedLine line = classified("x");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.unquote(
                                null, TextRange.of(0, 0), "", EscapeSyntax.none(), Diagnostics.create()))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.unquote(
                                line, null, "", EscapeSyntax.none(), Diagnostics.create()))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.unquote(
                                line, TextRange.of(0, 0), null, EscapeSyntax.none(), Diagnostics.create()))
                        .withMessage("quoteChars"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.unquote(
                                line, TextRange.of(0, 0), "", null, Diagnostics.create()))
                        .withMessage("escapes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.unquote(
                                line, TextRange.of(0, 0), "", EscapeSyntax.none(), null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.decode(
                                null, TextRange.of(0, 0), EscapeSyntax.none(), Diagnostics.create()))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.decode(
                                line, null, EscapeSyntax.none(), Diagnostics.create()))
                        .withMessage("range"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.decode(
                                line, TextRange.of(0, 0), null, Diagnostics.create()))
                        .withMessage("escapes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> QuotedValues.decode(
                                line, TextRange.of(0, 0), EscapeSyntax.none(), null))
                        .withMessage("diagnostics"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> QuotedValues.unquote(
                                line, TextRange.of(0, 2), "", EscapeSyntax.none(), Diagnostics.create())),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> QuotedValues.decode(
                                line, TextRange.of(0, 2), EscapeSyntax.none(), Diagnostics.create())));
    }

    /**
     * Creates a classified-line fixture whose shape is irrelevant to value decoding.
     *
     * @param text the single physical line
     * @return a classified line over the complete text
     */
    @NotNull
    private static ClassifiedLine classified(@NotNull final String text) {
        final LogicalLine line = LogicalLineReader.open(
                SourceUnit.standalone(SourceText.of("x.conf", text)),
                Continuation.none(),
                LineLimits.defaults(),
                Diagnostics.create()).next();
        return new ClassifiedLine(line, new LineShape.Unrecognized(TextRange.of(0, text.length())));
    }
}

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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.lines.KitLinesCodes;
import de.splatgames.aether.nodes.kit.lines.internal.LineText;
import de.splatgames.aether.nodes.lex.literal.EscapeProblem;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Removes surrounding value quotes and decodes configured escape sequences in logical coordinates.
 *
 * <p>Malformed escapes remain verbatim in returned text and emit {@code AN1012} at physical source spans obtained
 * through the classified line's offset map. Reports are synchronous and ordered by escape offset.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quotedValuesUnquote :
 * final LineFormat format = LineFormat.builder()
 *         .entries(EntrySyntax.builder().delimiter("=").quotes("\"").build())
 *         .build();
 * final SourceUnit unit = SourceUnit.standalone(
 *         SourceText.of("user.conf", "name = \"Ada\\tLovelace\"\n"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final ClassifiedLine line = format.readAll(unit, diagnostics).getFirst();
 * final LineShape.Entry entry = (LineShape.Entry) line.shape();
 * final TextRange valueRange = Objects.requireNonNull(entry.value());
 * final String value = QuotedValues.unquote(
 *         line, valueRange, "\"", EscapeSyntax.javaLike(), diagnostics);
 * final String visible = value.replace("\t", "<TAB>");
 * final int errors = diagnostics.finish().all().size();
 * // visible -> "Ada<TAB>Lovelace"
 * // errors  -> 0
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Quoting</h2>
 * A value is quoted only when it has at least two UTF-16 units, its first character occurs in the supplied quote string
 * and its last character equals the first. The classifier's independent quote-scanning escape is not available through
 * {@link EscapeSyntax}; consequently a spelling such as {@code "a\"} counts as surrounded by quotes and decoding its
 * inside reports the final escape as dangling. Unquoted values returned by {@link #unquote} are never decoded.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe. A diagnostics collector follows its own single-threaded lifecycle.
 *
 * <h2>Performance</h2>
 * Each operation scans and copies at most the selected logical range. The line text is already held by the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Escapes
 * @see EscapeSyntax
 */
public final class QuotedValues {

    /**
     * Prevents construction of the stateless utility.
     */
    private QuotedValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Removes one surrounding quote pair and decodes the text between it.
     *
     * <p>An unquoted value is returned verbatim, including any escape characters. A surrounded value is decoded with
     * {@link Escapes#decode(String, int, int, EscapeSyntax,
     * de.splatgames.aether.nodes.lex.literal.EscapeProblemSink)} and each malformed escape reports {@code AN1012}.
     *
     * @param line the classified logical line owning the range
     * @param value the logical value range
     * @param quoteChars characters accepted as matching surrounding quotes; empty disables unquoting
     * @param escapes the immutable escape syntax used inside a stripped pair
     * @param diagnostics the open collector receiving invalid-escape errors
     * @return the unquoted decoded text, or an unquoted value verbatim
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code value} lies outside {@code [0, line.line().length()]}
     * @throws IllegalStateException if the diagnostics collector is not open
     */
    @NotNull
    public static String unquote(@NotNull final ClassifiedLine line,
            @NotNull final TextRange value,
            @NotNull final String quoteChars,
            @NotNull final EscapeSyntax escapes,
            @NotNull final Diagnostics diagnostics
    ) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(quoteChars, "quoteChars");
        Objects.requireNonNull(escapes, "escapes");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final String text = line.line().text();
        Objects.checkFromToIndex(value.start(), value.end(), text.length());
        if (value.length() >= 2) {
            final char first = text.charAt(value.start());
            if (quoteChars.indexOf(first) >= 0 && text.charAt(value.end() - 1) == first) {
                return decodeRange(line, text, value.start() + 1, value.end() - 1, escapes, diagnostics);
            }
        }
        return text.substring(value.start(), value.end());
    }

    /**
     * Decodes escapes in any logical range without removing quotes.
     *
     * <p>Each malformed escape remains verbatim and reports {@code AN1012} at its mapped physical span. The operation
     * is suitable for formats that escape unquoted values.
     *
     * @param line the classified logical line owning the range
     * @param range the logical range to decode
     * @param escapes the immutable escape syntax
     * @param diagnostics the open collector receiving invalid-escape errors
     * @return the decoded text for exactly {@code range}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code range} lies outside {@code [0, line.line().length()]}
     * @throws IllegalStateException if the diagnostics collector is not open
     */
    @NotNull
    public static String decode(@NotNull final ClassifiedLine line,
            @NotNull final TextRange range,
            @NotNull final EscapeSyntax escapes,
            @NotNull final Diagnostics diagnostics
    ) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(escapes, "escapes");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final String text = line.line().text();
        Objects.checkFromToIndex(range.start(), range.end(), text.length());
        return decodeRange(line, text, range.start(), range.end(), escapes, diagnostics);
    }

    /**
     * Delegates to the core decoder and translates each escape problem into a line-kit diagnostic.
     *
     * @param line the classified logical line
     * @param text its complete logical text
     * @param start the inclusive decode start
     * @param end the exclusive decode end
     * @param escapes the escape syntax
     * @param diagnostics the open collector
     * @return the decoded text
     */
    @NotNull
    private static String decodeRange(@NotNull final ClassifiedLine line,
            @NotNull final String text,
            final int start,
            final int end,
            @NotNull final EscapeSyntax escapes,
            @NotNull final Diagnostics diagnostics
    ) {
        return Escapes.decode(text, start, end, escapes,
                (final int problemStart, final int problemEnd, @NotNull final EscapeProblem problem) -> {
                    final String sourceEscape = LineText.rawExcerpt(text, problemStart, problemEnd, 60);
                    final Message message = KitLinesCodes.INVALID_ESCAPE.template()
                            .bind(Arg.code("escape", sourceEscape));
                    final DiagnosticBuilder builder = diagnostics.build(
                            KitLinesCodes.INVALID_ESCAPE,
                            line.span(TextRange.of(problemStart, problemEnd)),
                            message);
                    consumeProof(builder.primaryLabel(primaryLabel(problem)).emitError());
                });
    }

    /**
     * Returns the stable primary-label text for one closed escape-problem kind.
     *
     * @param problem the core decoder problem
     * @return the line-kit primary label
     */
    @NotNull
    private static String primaryLabel(@NotNull final EscapeProblem problem) {
        return switch (problem) {
            case UNKNOWN_ESCAPE -> "unknown escape";
            case INCOMPLETE_ESCAPE -> "incomplete escape";
            case INVALID_HEX -> "invalid hexadecimal digit";
            case CODE_POINT_OUT_OF_RANGE -> "code point above U+10FFFF";
            case LONE_SURROGATE -> "unpaired surrogate";
            case DANGLING_ESCAPE -> "escape at end of value";
        };
    }

    /**
     * Marks a required error proof as deliberately consumed after emission.
     *
     * @param ignored the emitted diagnostic proof
     */
    private static void consumeProof(@NotNull final ErrorReported ignored) {
        // Emission is the side effect; the proof is not needed by this facade.
    }
}

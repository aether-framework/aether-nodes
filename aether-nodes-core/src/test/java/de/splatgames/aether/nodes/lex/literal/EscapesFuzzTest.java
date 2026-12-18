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

package de.splatgames.aether.nodes.lex.literal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

/**
 * Fuzzes escape decoding for range, ordering, determinism and round-trip invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EscapesFuzzTest {

    /**
     * Characters emphasized by malformed and valid structured escape generation.
     */
    private static final char[] ALPHABET = {
            '\\', '\\', '\\', 'u', 'x', 'X', '{', '}',
            '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
            'a', 'b', 'c', 'd', 'e', 'f', 'g', 'D', 'E', 'n', 't', '"', '\'',
            '\r', '\n', '\uD83D', '\uDE00', '`', 'q'
    };

    /**
     * Lower-case hexadecimal digits used by the independent round-trip encoders.
     */
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /**
     * Git-style simple escape set used among generated syntaxes.
     */
    @NotNull
    private static final EscapeSyntax GIT = EscapeSyntax.none()
            .withSimple('"', '"')
            .withSimple('\\', '\\')
            .withSimple('n', '\n')
            .withSimple('t', '\t')
            .withSimple('b', '\b');

    /**
     * Braced and four-digit Unicode syntax used by the second round-trip encoder.
     */
    @NotNull
    private static final EscapeSyntax BRACED_ROUND_TRIP = EscapeSyntax.none()
            .withUnicodeBraced()
            .withUnicode4()
            .withSimple('\\', '\\')
            .withSimple('"', '"')
            .withSimple('n', '\n')
            .withSimple('t', '\t');

    /**
     * Immutable syntax values sampled by the decoding invariant test.
     */
    @NotNull
    private static final EscapeSyntax[] SYNTAXES = {
            EscapeSyntax.javaLike(),
            EscapeSyntax.none()
                    .withUnicode4()
                    .withUnicodeBraced()
                    .withHex2()
                    .withOctal()
                    .withLineContinuation()
                    .withSimple('n', '\n')
                    .withSimple('\\', '\\'),
            EscapeSyntax.none().withUnicodeBraced(),
            EscapeSyntax.none().withHex2().withLineContinuation(),
            GIT,
            EscapeSyntax.javaLike().withEscapeCharacter('`')
    };

    @FuzzTest
    @DisplayName("escape decoding preserves range bounds ordered reports and deterministic output")
    void decodeInvariants(@NotNull final FuzzedDataProvider data) {
        final EscapeSyntax syntax = data.pickValue(SYNTAXES);
        final StringBuilder generated = new StringBuilder(Math.min(data.remainingBytes(), 256));
        while (data.remainingBytes() > 0 && generated.length() < 256) {
            generated.append(data.consumeBoolean() ? data.pickValue(ALPHABET) : data.consumeChar());
        }
        final String text = generated.toString();
        final int start = data.consumeInt(0, text.length());
        final int end = data.consumeInt(start, text.length());
        final List<Report> firstReports = new ArrayList<>();
        final List<Report> secondReports = new ArrayList<>();

        final String first = Escapes.decode(text, start, end, syntax,
                (problemStart, problemEnd, problem) ->
                        firstReports.add(new Report(problemStart, problemEnd, problem)));
        final String second = Escapes.decode(text, start, end, syntax,
                (problemStart, problemEnd, problem) ->
                        secondReports.add(new Report(problemStart, problemEnd, problem)));

        if (first.length() > end - start) {
            throw new AssertionError("decoded output exceeded its input range");
        }
        if (loneSurrogateCount(first, 0, first.length()) > loneSurrogateCount(text, start, end)) {
            throw new AssertionError("decoded output introduced a lone surrogate");
        }
        int previousEnd = start;
        for (final Report report : firstReports) {
            if (report.start() < previousEnd || report.start() < start || report.start() >= report.end()
                    || report.end() > end) {
                throw new AssertionError("problem ranges were not ascending non-overlapping sub-ranges");
            }
            if (text.charAt(report.start()) != syntax.escapeCharacter()) {
                throw new AssertionError("problem range did not begin at the escape character");
            }
            previousEnd = report.end();
        }
        if (text.indexOf(syntax.escapeCharacter(), start, end) < 0
                && (!first.equals(text.substring(start, end)) || !firstReports.isEmpty())) {
            throw new AssertionError("escape-free range changed or reported a problem");
        }
        if (!first.equals(second) || !firstReports.equals(secondReports)) {
            throw new AssertionError("repeated decoding was not deterministic");
        }
    }

    @FuzzTest
    @DisplayName("Java-like and braced Unicode encodings round-trip arbitrary Unicode scalar strings")
    void javaLikeRoundTrip(@NotNull final FuzzedDataProvider data) {
        final int codePointCount = data.consumeInt(0, 16);
        final StringBuilder originalBuilder = new StringBuilder(codePointCount);
        for (int index = 0; index < codePointCount; index++) {
            final int codePoint = switch (data.consumeInt(0, 3)) {
                case 0 -> data.consumeInt(0, 0x7F);
                case 1 -> data.consumeInt(0x80, Character.MIN_SURROGATE - 1);
                case 2 -> data.consumeInt(Character.MAX_SURROGATE + 1, Character.MAX_VALUE);
                default -> data.consumeInt(Character.MIN_SUPPLEMENTARY_CODE_POINT, Character.MAX_CODE_POINT);
            };
            originalBuilder.appendCodePoint(codePoint);
        }
        final String original = originalBuilder.toString();
        final String javaEncoded = encodeJavaLike(original);
        final String bracedEncoded = encodeBraced(original);
        final List<Report> javaProblems = new ArrayList<>();
        final List<Report> bracedProblems = new ArrayList<>();

        final String javaDecoded = Escapes.decode(javaEncoded, 0, javaEncoded.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> javaProblems.add(new Report(start, end, problem)));
        final String bracedDecoded = Escapes.decode(bracedEncoded, 0, bracedEncoded.length(), BRACED_ROUND_TRIP,
                (start, end, problem) -> bracedProblems.add(new Report(start, end, problem)));

        if (!javaDecoded.equals(original) || !javaProblems.isEmpty()) {
            throw new AssertionError("Java-like encoding did not round-trip");
        }
        if (!bracedDecoded.equals(original) || !bracedProblems.isEmpty()) {
            throw new AssertionError("braced Unicode encoding did not round-trip");
        }
    }

    /**
     * Counts unpaired surrogate code units in one independent UTF-16 range.
     *
     * @param text the text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the number of lone high and low surrogates in the range
     */
    private static int loneSurrogateCount(@NotNull final String text, final int start, final int end) {
        int loneSurrogates = 0;
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 == end || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    loneSurrogates++;
                }
            } else if (Character.isLowSurrogate(character)
                    && (index == start || !Character.isHighSurrogate(text.charAt(index - 1)))) {
                loneSurrogates++;
            }
        }
        return loneSurrogates;
    }

    /**
     * Encodes each UTF-16 code unit using Java-like simple forms or exactly four hexadecimal digits.
     *
     * @param text the Unicode scalar string to encode
     * @return a Java-like escape spelling
     */
    @NotNull
    private static String encodeJavaLike(@NotNull final String text) {
        final StringBuilder encoded = new StringBuilder(text.length() * 6);
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '\\' -> encoded.append("\\\\");
                case '"' -> encoded.append("\\\"");
                case '\n' -> encoded.append("\\n");
                case '\t' -> encoded.append("\\t");
                default -> {
                    if (character >= 0x20 && character <= 0x7E) {
                        encoded.append(character);
                    } else {
                        appendUnicode4(encoded, character);
                    }
                }
            }
        }
        return encoded.toString();
    }

    /**
     * Encodes supplementary code points with braces and BMP units with the four-digit form.
     *
     * @param text the Unicode scalar string to encode
     * @return a mixed braced and four-digit escape spelling
     */
    @NotNull
    private static String encodeBraced(@NotNull final String text) {
        final StringBuilder encoded = new StringBuilder(text.length() * 6);
        int index = 0;
        while (index < text.length()) {
            final int codePoint = text.codePointAt(index);
            if (codePoint > Character.MAX_VALUE) {
                encoded.append('\\').append('u').append('{');
                appendHexCodePoint(encoded, codePoint);
                encoded.append('}');
            } else {
                final char character = (char) codePoint;
                switch (character) {
                    case '\\' -> encoded.append("\\\\");
                    case '"' -> encoded.append("\\\"");
                    case '\n' -> encoded.append("\\n");
                    case '\t' -> encoded.append("\\t");
                    default -> {
                        if (character >= 0x20 && character <= 0x7E) {
                            encoded.append(character);
                        } else {
                            appendUnicode4(encoded, character);
                        }
                    }
                }
            }
            index += Character.charCount(codePoint);
        }
        return encoded.toString();
    }

    /**
     * Appends one exactly-four-digit Unicode escape without placing a Unicode escape in the source file itself.
     *
     * @param output the destination builder
     * @param character the UTF-16 code unit to encode
     */
    private static void appendUnicode4(@NotNull final StringBuilder output, final char character) {
        output.append('\\').append('u')
                .append(HEX[character >>> 12])
                .append(HEX[character >>> 8 & 0xF])
                .append(HEX[character >>> 4 & 0xF])
                .append(HEX[character & 0xF]);
    }

    /**
     * Appends a non-zero-padded lower-case hexadecimal code point.
     *
     * @param output the destination builder
     * @param codePoint the supplementary Unicode scalar value
     */
    private static void appendHexCodePoint(@NotNull final StringBuilder output, final int codePoint) {
        int shift = 20;
        while (shift > 0 && (codePoint >>> shift & 0xF) == 0) {
            shift -= 4;
        }
        while (shift >= 0) {
            output.append(HEX[codePoint >>> shift & 0xF]);
            shift -= 4;
        }
    }

    /**
     * Stores one sink callback for invariant checks and deterministic comparison.
     *
     * @param start the absolute inclusive range start
     * @param end the absolute exclusive range end
     * @param problem the reported problem
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Report(int start, int end, @NotNull EscapeProblem problem) {
    }
}

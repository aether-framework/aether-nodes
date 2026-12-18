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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies loss-preserving decoding for every simple and structured escape form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EscapesTest {

    @Test
    @DisplayName("unknown and dangling escapes are reported and copied verbatim")
    void preservesUnknownAndDanglingEscapes() {
        final List<String> unknownProblems = new ArrayList<>();
        final List<String> danglingProblems = new ArrayList<>();

        final String unknown = Escapes.decode("a\\qb", 0, 4, EscapeSyntax.javaLike(),
                (start, end, problem) -> unknownProblems.add(problem + " " + start + ".." + end));
        final String dangling = Escapes.decode("abc\\", 0, 4, EscapeSyntax.javaLike(),
                (start, end, problem) -> danglingProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(unknown).isEqualTo("a\\qb"),
                () -> assertThat(unknownProblems).containsExactly("UNKNOWN_ESCAPE 1..3"),
                () -> assertThat(dangling).isEqualTo("abc\\"),
                () -> assertThat(danglingProblems).containsExactly("DANGLING_ESCAPE 3..4"));
    }

    @Test
    @DisplayName("Java-like simple and octal escapes decode with JLS greediness")
    void decodesJavaLikeSimpleAndOctalEscapes() {
        final List<String> simpleProblems = new ArrayList<>();
        final List<String> octalProblems = new ArrayList<>();
        final String simpleInput = "\\b\\s\\t\\n\\f\\r\\\"\\'\\\\";
        final String octalInput = "\\0\\7\\77\\377\\400\\1234\\8";

        final String simple = Escapes.decode(simpleInput, 0, simpleInput.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> simpleProblems.add(problem + " " + start + ".." + end));
        final String octal = Escapes.decode(octalInput, 0, octalInput.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> octalProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(simple).isEqualTo("\b \t\n\f\r\"'\\"),
                () -> assertThat(simpleProblems).isEmpty(),
                () -> assertThat(octal).isEqualTo("\0\7?ÿ 0S4\\8"),
                () -> assertThat(octalProblems).containsExactly("UNKNOWN_ESCAPE 20..22"));
    }

    @Test
    @DisplayName("four-digit Unicode escapes pair adjacent surrogates and preserve lone ones")
    void decodesUnicode4Escapes() {
        final List<String> problems = new ArrayList<>();
        final String input = "\\u0041\\uD83D\\uDE00\\uDE00\\uD83D";

        final String decoded = Escapes.decode(input, 0, input.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded).isEqualTo("A😀\\uDE00\\uD83D"),
                () -> assertThat(problems).containsExactly(
                        "LONE_SURROGATE 18..24",
                        "LONE_SURROGATE 24..30"));
    }

    @Test
    @DisplayName("invalid and incomplete four-digit escapes preserve exact problem ranges")
    void preservesMalformedUnicode4Escapes() {
        final List<String> invalidProblems = new ArrayList<>();
        final List<String> incompleteProblems = new ArrayList<>();
        final List<String> repeatedMarkerProblems = new ArrayList<>();
        final List<String> highBeforeScalarProblems = new ArrayList<>();

        final String invalid = Escapes.decode("\\u12G4", 0, 6, EscapeSyntax.javaLike(),
                (start, end, problem) -> invalidProblems.add(problem + " " + start + ".." + end));
        final String incomplete = Escapes.decode("\\u12", 0, 4, EscapeSyntax.javaLike(),
                (start, end, problem) -> incompleteProblems.add(problem + " " + start + ".." + end));
        final String repeatedMarker = Escapes.decode("\\uuu0041", 0, 8, EscapeSyntax.javaLike(),
                (start, end, problem) -> repeatedMarkerProblems.add(problem + " " + start + ".." + end));
        final String highBeforeScalar = Escapes.decode("\\uD83D\\u0041", 0, 12, EscapeSyntax.javaLike(),
                (start, end, problem) -> highBeforeScalarProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(invalid).isEqualTo("\\u12G4"),
                () -> assertThat(invalidProblems).containsExactly("INVALID_HEX 0..4"),
                () -> assertThat(incomplete).isEqualTo("\\u12"),
                () -> assertThat(incompleteProblems).containsExactly("INCOMPLETE_ESCAPE 0..4"),
                () -> assertThat(repeatedMarker).isEqualTo("\\uuu0041"),
                () -> assertThat(repeatedMarkerProblems).containsExactly("INVALID_HEX 0..2"),
                () -> assertThat(highBeforeScalar).isEqualTo("\\uD83DA"),
                () -> assertThat(highBeforeScalarProblems).containsExactly("LONE_SURROGATE 0..6"));
    }

    @Test
    @DisplayName("braced Unicode escapes decode scalar values and classify every malformed shape")
    void decodesBracedUnicodeEscapes() {
        final EscapeSyntax syntax = EscapeSyntax.none().withUnicodeBraced().withSimple('n', '\n');
        final List<String> problems = new ArrayList<>();
        final String input = "\\u{41}\\u{1F600}\\u{0000041}\\u{}\\u{D800}\\u{12G}\\u0041";

        final String decoded = Escapes.decode(input, 0, input.length(), syntax,
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded)
                        .isEqualTo("A😀\\u{0000041}\\u{}\\u{D800}\\u{12G}\\u0041"),
                () -> assertThat(problems).containsExactly(
                        "INVALID_HEX 15..26",
                        "INCOMPLETE_ESCAPE 26..30",
                        "LONE_SURROGATE 30..38",
                        "INVALID_HEX 38..43",
                        "INCOMPLETE_ESCAPE 45..47"));
    }

    @Test
    @DisplayName("braced Unicode form distinguishes missing braces and values above the scalar range")
    void classifiesBracedBoundaries() {
        final EscapeSyntax syntax = EscapeSyntax.none().withUnicodeBraced().withSimple('n', '\n');
        final List<String> tooLargeProblems = new ArrayList<>();
        final List<String> missingCloseProblems = new ArrayList<>();
        final List<String> noDigitProblems = new ArrayList<>();
        final List<String> noBraceProblems = new ArrayList<>();

        final String tooLarge = Escapes.decode("\\u{110000}", 0, 10, syntax,
                (start, end, problem) -> tooLargeProblems.add(problem + " " + start + ".." + end));
        final String missingClose = Escapes.decode("\\u{41", 0, 5, syntax,
                (start, end, problem) -> missingCloseProblems.add(problem + " " + start + ".." + end));
        final String noDigit = Escapes.decode("\\u{", 0, 3, syntax,
                (start, end, problem) -> noDigitProblems.add(problem + " " + start + ".." + end));
        final String noBrace = Escapes.decode("\\u", 0, 2, syntax,
                (start, end, problem) -> noBraceProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(tooLarge).isEqualTo("\\u{110000}"),
                () -> assertThat(tooLargeProblems).containsExactly("CODE_POINT_OUT_OF_RANGE 0..10"),
                () -> assertThat(missingClose).isEqualTo("\\u{41"),
                () -> assertThat(missingCloseProblems).containsExactly("INCOMPLETE_ESCAPE 0..5"),
                () -> assertThat(noDigit).isEqualTo("\\u{"),
                () -> assertThat(noDigitProblems).containsExactly("INCOMPLETE_ESCAPE 0..3"),
                () -> assertThat(noBrace).isEqualTo("\\u"),
                () -> assertThat(noBraceProblems).containsExactly("INCOMPLETE_ESCAPE 0..2"));
    }

    @Test
    @DisplayName("braced Unicode form accepts six digits and the greatest Unicode scalar value")
    void acceptsBracedUnicodeLimits() {
        final EscapeSyntax syntax = EscapeSyntax.none().withUnicodeBraced();
        final List<String> paddedProblems = new ArrayList<>();
        final List<String> maximumProblems = new ArrayList<>();
        final String paddedInput = "\\u{000041}";
        final String maximumInput = "\\u{10FFFF}";

        final String padded = Escapes.decode(paddedInput, 0, paddedInput.length(), syntax,
                (start, end, problem) -> paddedProblems.add(problem + " " + start + ".." + end));
        final String maximum = Escapes.decode(maximumInput, 0, maximumInput.length(), syntax,
                (start, end, problem) -> maximumProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(padded).isEqualTo("A"),
                () -> assertThat(paddedProblems).isEmpty(),
                () -> assertThat(maximum).isEqualTo("􏿿"),
                () -> assertThat(maximumProblems).isEmpty());
    }

    @Test
    @DisplayName("braced form selection takes precedence while surrogate escapes never pair across forms")
    void selectsBetweenUnicodeForms() {
        final EscapeSyntax syntax = EscapeSyntax.none().withUnicode4().withUnicodeBraced();
        final List<String> problems = new ArrayList<>();
        final String input = "\\u0041\\u{42}\\uD83D\\u{DE00}";

        final String decoded = Escapes.decode(input, 0, input.length(), syntax,
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded).isEqualTo("AB\\uD83D\\u{DE00}"),
                () -> assertThat(problems).containsExactly(
                        "LONE_SURROGATE 12..18",
                        "LONE_SURROGATE 18..26"));
    }

    @Test
    @DisplayName("two-digit hexadecimal escapes decode bytes and preserve malformed tails")
    void decodesHex2Escapes() {
        final EscapeSyntax syntax = EscapeSyntax.none().withHex2();
        final List<String> problems = new ArrayList<>();
        final List<String> shortProblems = new ArrayList<>();
        final String input = "\\x41\\xff\\xFg\\x4";

        final String decoded = Escapes.decode(input, 0, input.length(), syntax,
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));
        final String shortEscape = Escapes.decode("\\x", 0, 2, syntax,
                (start, end, problem) -> shortProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded).isEqualTo("Aÿ\\xFg\\x4"),
                () -> assertThat(problems).containsExactly(
                        "INVALID_HEX 8..11",
                        "INCOMPLETE_ESCAPE 12..15"),
                () -> assertThat(shortEscape).isEqualTo("\\x"),
                () -> assertThat(shortProblems).containsExactly("INCOMPLETE_ESCAPE 0..2"));
    }

    @Test
    @DisplayName("line continuation removes LF CRLF and CR without consuming following whitespace")
    void decodesLineContinuation() {
        final EscapeSyntax syntax = EscapeSyntax.none().withLineContinuation();
        final List<String> problems = new ArrayList<>();
        final String input = "a\\\nb\\\r\nc\\\rd\\\n\ne";

        final String decoded = Escapes.decode(input, 0, input.length(), syntax,
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded).isEqualTo("abcd\ne"),
                () -> assertThat(problems).isEmpty());
    }

    @Test
    @DisplayName("raw surrogates adjacent to escapes do not produce additional lone surrogates")
    void preservesRawSurrogateSafety() {
        final List<String> escapedLowProblems = new ArrayList<>();
        final List<String> continuedPairProblems = new ArrayList<>();
        final String rawHigh = String.valueOf((char) 0xD83D);
        final String rawLow = String.valueOf((char) 0xDE00);
        final String escapedLowInput = rawHigh + "\\uDE00";
        final String continuedPairInput = rawHigh + "\\\n" + rawLow;

        final String escapedLow = Escapes.decode(escapedLowInput, 0, escapedLowInput.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> escapedLowProblems.add(problem + " " + start + ".." + end));
        final String continuedPair = Escapes.decode(continuedPairInput, 0, continuedPairInput.length(),
                EscapeSyntax.none().withLineContinuation(),
                (start, end, problem) -> continuedPairProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(escapedLow).isEqualTo(rawHigh + "\\uDE00"),
                () -> assertThat(escapedLowProblems).containsExactly("LONE_SURROGATE 1..7"),
                () -> assertThat(continuedPair).isEqualTo(rawHigh + rawLow),
                () -> assertThat(continuedPairProblems).isEmpty());
    }

    @Test
    @DisplayName("unknown escapes cover one supplementary code point after the escape character")
    void reportsUnknownSupplementaryCodePoint() {
        final String pair = "\\" + "😀";
        final String high = "\\" + "\uD83D";
        final List<String> pairProblems = new ArrayList<>();
        final List<String> highProblems = new ArrayList<>();

        final String pairDecoded = Escapes.decode(pair, 0, pair.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> pairProblems.add(problem + " " + start + ".." + end));
        final String highDecoded = Escapes.decode(high, 0, high.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> highProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(pairDecoded).isEqualTo(pair),
                () -> assertThat(pairProblems).containsExactly("UNKNOWN_ESCAPE 0..3"),
                () -> assertThat(highDecoded).isEqualTo(high),
                () -> assertThat(highProblems).containsExactly("UNKNOWN_ESCAPE 0..2"));
    }

    @Test
    @DisplayName("custom simple mappings and a changed escape character retain unknown sequences")
    void decodesCustomSyntaxes() {
        final EscapeSyntax git = EscapeSyntax.none()
                .withSimple('"', '"')
                .withSimple('\\', '\\')
                .withSimple('n', '\n')
                .withSimple('t', '\t')
                .withSimple('b', '\b');
        final EscapeSyntax backtick = EscapeSyntax.javaLike().withEscapeCharacter('`');
        final List<String> gitProblems = new ArrayList<>();
        final List<String> backtickProblems = new ArrayList<>();
        final String gitInput = "a\\tb\\x\\\"";

        final String gitDecoded = Escapes.decode(gitInput, 0, gitInput.length(), git,
                (start, end, problem) -> gitProblems.add(problem + " " + start + ".." + end));
        final String backtickDecoded = Escapes.decode("`n``\\n", 0, 6, backtick,
                (start, end, problem) -> backtickProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(gitDecoded).isEqualTo("a\tb\\x\""),
                () -> assertThat(gitProblems).containsExactly("UNKNOWN_ESCAPE 4..6"),
                () -> assertThat(backtickDecoded).isEqualTo("\n``\\n"),
                () -> assertThat(backtickProblems).containsExactly("UNKNOWN_ESCAPE 2..4"));
    }

    @Test
    @DisplayName("ranges decode independently without reading adjacent characters")
    void decodesSubRanges() {
        final List<String> contentProblems = new ArrayList<>();
        final List<String> danglingProblems = new ArrayList<>();
        final List<String> splitPairProblems = new ArrayList<>();
        final List<String> continuationProblems = new ArrayList<>();
        final String content = "x = \"a\\n\\q\" ;";
        final String splitPair = "\\uD83D\\uDE00";

        final String decodedContent = Escapes.decode(content, 5, 10, EscapeSyntax.javaLike(),
                (start, end, problem) -> contentProblems.add(problem + " " + start + ".." + end));
        final String dangling = Escapes.decode("a\\nb", 0, 2, EscapeSyntax.javaLike(),
                (start, end, problem) -> danglingProblems.add(problem + " " + start + ".." + end));
        final String split = Escapes.decode(splitPair, 0, 10, EscapeSyntax.javaLike(),
                (start, end, problem) -> splitPairProblems.add(problem + " " + start + ".." + end));
        final String continuation = Escapes.decode("\\\r\n", 0, 2,
                EscapeSyntax.none().withLineContinuation(),
                (start, end, problem) -> continuationProblems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decodedContent).isEqualTo("a\n\\q"),
                () -> assertThat(contentProblems).containsExactly("UNKNOWN_ESCAPE 8..10"),
                () -> assertThat(dangling).isEqualTo("a\\"),
                () -> assertThat(danglingProblems).containsExactly("DANGLING_ESCAPE 1..2"),
                () -> assertThat(split).isEqualTo("\\uD83D\\uDE"),
                () -> assertThat(splitPairProblems).containsExactly(
                        "LONE_SURROGATE 0..6",
                        "INCOMPLETE_ESCAPE 6..10"),
                () -> assertThat(continuation).isEmpty(),
                () -> assertThat(continuationProblems).isEmpty());
    }

    @Test
    @DisplayName("octal escapes stop before an octal digit outside the decode range")
    void boundsOctalEscapeAtRangeEnd() {
        final List<String> problems = new ArrayList<>();

        final String decoded = Escapes.decode("\\377", 0, 3, EscapeSyntax.javaLike(),
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded).isEqualTo(""),
                () -> assertThat(problems).isEmpty());
    }

    @Test
    @DisplayName("unknown escapes do not include a low surrogate outside the decode range")
    void boundsUnknownSupplementaryEscapeAtRangeEnd() {
        final String input = "\\" + "😀";
        final List<String> problems = new ArrayList<>();

        final String decoded = Escapes.decode(input, 0, 2, EscapeSyntax.javaLike(),
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(decoded).isEqualTo("\\" + "\uD83D"),
                () -> assertThat(problems).containsExactly("UNKNOWN_ESCAPE 0..2"));
    }

    @Test
    @DisplayName("ranges without escape characters produce their substring and no report")
    void returnsPlainRanges() {
        final List<String> problems = new ArrayList<>();

        final String plain = Escapes.decode("xno escapesy", 1, 11, EscapeSyntax.javaLike(),
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));
        final String empty = Escapes.decode("abc", 2, 2, EscapeSyntax.javaLike(),
                (start, end, problem) -> problems.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(plain).isEqualTo("no escapes"),
                () -> assertThat(empty).isEmpty(),
                () -> assertThat(problems).isEmpty());
    }

    @Test
    @DisplayName("nulls are rejected in parameter order before range validation")
    void validatesNullArgumentsInOrder() {
        final EscapeProblemSink sink = (start, end, problem) -> {
        };

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Escapes.decode(null, -1, 2, null, null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Escapes.decode("x", -1, 2, null, null))
                        .withMessage("syntax"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Escapes.decode("x", -1, 2, EscapeSyntax.none(), null))
                        .withMessage("problems"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Escapes.decode("x", 1, 0, EscapeSyntax.none(), sink))
                        .withMessage("Range [1, 0) out of bounds for length 1"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> Escapes.decode("x", 0, 2, EscapeSyntax.none(), sink))
                        .withMessage("Range [0, 2) out of bounds for length 1"));
    }
}

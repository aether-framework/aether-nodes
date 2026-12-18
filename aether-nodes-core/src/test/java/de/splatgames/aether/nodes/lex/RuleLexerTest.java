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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies rule dispatch, maximal munch, diagnostics, limits and concurrent reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuleLexerTest {

    @Test
    @DisplayName("an empty range contains only EOF and invokes no rule")
    void skipsRulesForEmptyRange() {
        final AtomicInteger calls = new AtomicInteger();
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .custom(CharClass.ASCII_LETTER, cx -> {
                    calls.incrementAndGet();
                    cx.advance();
                    return RuleKind.kind(RuleKind.IDENT);
                })
                .build();

        final TokenBuffer tokens = Tokenizer.tokenize(
                RuleKind.unit(""), RuleKind.KINDS.vocabulary(), lexer);

        assertAll(
                () -> assertThat(tokens.dump()).isEqualTo("EOF@0..0 \"\" [AT_LINE_START]\n"),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("punctuation trie applies maximal munch and backtracks to its last accepting prefix")
    void scansPunctuationWithMaximalMunch() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .punctuation()
                .build();

        final TokenBuffer tokens = tokenize("a--b <<= <<x <x", lexer);

        assertThat(tokens.dump()).isEqualTo("""
                IDENT@0..1 "a" [JOINT_WITH_NEXT,AT_LINE_START]
                MINUS_MINUS@1..3 "--" [JOINT_WITH_NEXT]
                IDENT@3..4 "b"
                WHITESPACE@4..5 " "
                SHL_EQ@5..8 "<<="
                WHITESPACE@8..9 " "
                SHL@9..11 "<<" [JOINT_WITH_NEXT]
                IDENT@11..12 "x"
                WHITESPACE@12..13 " "
                LT@13..14 "<" [JOINT_WITH_NEXT]
                IDENT@14..15 "x" [JOINT_WITH_NEXT]
                EOF@15..15 ""
                """);
    }

    @Test
    @DisplayName("identifiers resolve reserved keywords but not prefixes or contextual keywords")
    void resolvesReservedKeywordsOnly() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .build();

        final TokenBuffer tokens = tokenize("let or orchid as", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.LET, RuleKind.WHITESPACE, RuleKind.OR,
                        RuleKind.WHITESPACE, RuleKind.IDENT, RuleKind.WHITESPACE, RuleKind.IDENT, RuleKind.EOF),
                () -> assertThat(tokens.text(4)).isEqualTo("orchid"),
                () -> assertThat(tokens.text(6)).isEqualTo("as"));
    }

    @Test
    @DisplayName("a word-shaped fixed token ties according to built-in registration order")
    void ordersWordShapedFixedTokenTies() {
        final Lexer identifiersFirst = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .punctuation()
                .build();
        final Lexer punctuationFirst = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .build();

        assertAll(
                () -> assertKinds(tokenize("when", identifiersFirst), RuleKind.IDENT, RuleKind.EOF),
                () -> assertKinds(tokenize("when", punctuationFirst), RuleKind.WHEN, RuleKind.EOF));
    }

    @Test
    @DisplayName("whitespace consumes maximal runs and CRLF is one newline token")
    void scansWhitespaceAndNewlines() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .build();

        final TokenBuffer tokens = tokenize("a \t\r\nb\n\rc", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.IDENT, RuleKind.WHITESPACE, RuleKind.NEWLINE,
                        RuleKind.IDENT, RuleKind.NEWLINE, RuleKind.NEWLINE, RuleKind.IDENT, RuleKind.EOF),
                () -> assertThat(tokens.text(1)).isEqualTo(" \t"),
                () -> assertThat(tokens.text(2)).isEqualTo("\r\n"),
                () -> assertThat(tokens.flags(3) & TokenFlags.PRECEDED_BY_NEWLINE).isNotZero(),
                () -> assertThat(tokens.flags(3) & TokenFlags.AT_LINE_START).isNotZero());
    }

    @Test
    @DisplayName("pattern whitespace alone consumes line ends while the driver derives line flags")
    void scansLineEndsAsWhitespace() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .whitespace(CharClass.PATTERN_WHITE_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .build();

        final TokenBuffer tokens = tokenize("a \n\tb", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.IDENT, RuleKind.WHITESPACE, RuleKind.IDENT, RuleKind.EOF),
                () -> assertThat(tokens.text(1)).isEqualTo(" \n\t"),
                () -> assertThat(tokens.flags(2) & TokenFlags.PRECEDED_BY_NEWLINE).isNotZero(),
                () -> assertThat(tokens.flags(2) & TokenFlags.AT_LINE_START).isNotZero());
    }

    @Test
    @DisplayName("line comments stop before every line terminator")
    void scansLineComments() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .build();

        final TokenBuffer tokens = tokenize("// first\r\n// second", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.LINE_COMMENT, RuleKind.NEWLINE,
                        RuleKind.LINE_COMMENT, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo("// first"),
                () -> assertThat(tokens.text(2)).isEqualTo("// second"),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a partial line-comment prefix remains in one surrounding unknown run")
    void keepsFailedCommentCandidateInUnknownRun() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT))
                .build();

        final TokenBuffer tokens = tokenize("?/?!", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.ERROR_TOKEN, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo("?/?!"),
                () -> assertDiagnosticCodes(tokens, LexCodes.UNEXPECTED_CHARACTER));
    }

    @Test
    @DisplayName("non-nesting block comments close at the first closing delimiter")
    void scansNonNestingBlockComments() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .blockComment("/*", "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .build();

        final TokenBuffer tokens = tokenize("/* /* */", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.BLOCK_COMMENT, RuleKind.EOF),
                () -> assertThat(tokens.end(0)).isEqualTo(8),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isZero(),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("nesting block comments retain unmatched depth and report one anchored diagnostic")
    void diagnosesNestingBlockComment() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .blockComment("/*", "*/", true, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .build();

        final TokenBuffer tokens = tokenize("/* /* */", lexer);
        final Diagnostic diagnostic = tokens.diagnostics().getFirst();

        assertAll(
                () -> assertKinds(tokens, RuleKind.BLOCK_COMMENT, RuleKind.EOF),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertDiagnosticCodes(tokens, LexCodes.UNTERMINATED),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("unterminated block comment"),
                () -> assertThat(diagnostic.labels()).hasSize(2),
                () -> assertThat(diagnostic.labels().get(0).span().start()).isZero(),
                () -> assertThat(diagnostic.labels().get(0).span().end()).isEqualTo(2),
                () -> assertThat(diagnostic.labels().get(1).span().start()).isEqualTo(8),
                () -> assertThat(diagnostic.labels().get(1).span().end()).isEqualTo(8));
    }

    @Test
    @DisplayName("overlapping block delimiters test closure before another opening")
    void handlesOverlappingBlockDelimiters() {
        final Lexer flat = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .blockComment("/*", "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .build();
        final Lexer nested = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .blockComment("/*", "*/", true, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .build();

        final TokenBuffer shortFlat = tokenize("/*/", flat);
        final TokenBuffer repeatedNested = tokenize("/*/*/", nested);

        assertAll(
                () -> assertThat(shortFlat.flags(0) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertDiagnosticCodes(shortFlat, LexCodes.UNTERMINATED),
                () -> assertThat(repeatedNested.flags(0) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertDiagnosticCodes(repeatedNested, LexCodes.UNTERMINATED));
    }

    @Test
    @DisplayName("supplementary block delimiters dispatch and close on complete code points")
    void scansSupplementaryBlockDelimiters() {
        final String open = Character.toString(0x1F600);
        final String close = Character.toString(0x1F6D1);
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .blockComment(open, close, false, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .build();

        final TokenBuffer tokens = tokenize(open + "body" + close, lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.BLOCK_COMMENT, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo(open + "body" + close),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isZero(),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("quoted literals consume escaped quotes and escaped escapes")
    void scansQuotedEscapes() {
        final Lexer lexer = quoted(false, '\\');

        final TokenBuffer escapedQuote = tokenize("\"a\\\"b\"", lexer);
        final TokenBuffer escapedEscape = tokenize("\"a\\\\\"", lexer);

        assertAll(
                () -> assertKinds(escapedQuote, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(escapedQuote.text(0)).isEqualTo("\"a\\\"b\""),
                () -> assertKinds(escapedEscape, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(escapedEscape.text(0)).isEqualTo("\"a\\\\\""),
                () -> assertThat(escapedQuote.diagnostics()).isEmpty(),
                () -> assertThat(escapedEscape.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("disabled escape handling treats a backslash as an ordinary unit")
    void scansWithoutEscapeCharacter() {
        final Lexer lexer = quoted(false, -1);

        final TokenBuffer tokens = tokenize("\"a\\\"", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo("\"a\\\""),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isZero());
    }

    @Test
    @DisplayName("an escape at range end produces one unterminated quoted token")
    void diagnosesEscapeAtEnd() {
        final Lexer lexer = quoted(false, '\\');

        final TokenBuffer tokens = tokenize("\"ab\\", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo("\"ab\\"),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertDiagnosticCodes(tokens, LexCodes.UNTERMINATED));
    }

    @Test
    @DisplayName("an unterminated quoted literal carries literal opening and ending label spans")
    void anchorsUnterminatedQuotedLiteral() {
        final Lexer lexer = quoted(false, '\\');

        final TokenBuffer tokens = tokenize("\"abc", lexer);
        final Diagnostic diagnostic = tokens.diagnostics().getFirst();

        assertAll(
                () -> assertThat(tokens.text(0)).isEqualTo("\"abc"),
                () -> assertThat(tokens.flags(0)).isEqualTo(TokenFlags.UNTERMINATED
                        | TokenFlags.JOINT_WITH_NEXT | TokenFlags.AT_LINE_START),
                () -> assertThat(diagnostic.code()).isSameAs(LexCodes.UNTERMINATED),
                () -> assertThat(diagnostic.labels()).hasSize(2),
                () -> assertThat(diagnostic.labels().get(0).span().start()).isZero(),
                () -> assertThat(diagnostic.labels().get(0).span().end()).isEqualTo(1),
                () -> assertThat(diagnostic.labels().get(1).span().start()).isEqualTo(4),
                () -> assertThat(diagnostic.labels().get(1).span().end()).isEqualTo(4),
                () -> assertThat(diagnostic.labels().get(1).message().toPlainString()).isEqualTo("reached end here"));
    }

    @Test
    @DisplayName("a non-multiline quote stops before CRLF and preserves later source")
    void stopsQuotedLiteralBeforeLineTerminator() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .build();

        final TokenBuffer tokens = tokenize("\"ab\r\ncd\"", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.STRING, RuleKind.NEWLINE, RuleKind.IDENT,
                        RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(tokens.start(1)).isEqualTo(3),
                () -> assertThat(tokens.end(1)).isEqualTo(5),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertThat(tokens.flags(3) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertDiagnosticCodes(tokens, LexCodes.UNTERMINATED, LexCodes.UNTERMINATED));
    }

    @Test
    @DisplayName("a non-multiline quote escape consumes its following line terminator unit")
    void consumesEscapedLineTerminatorInNonMultilineQuotedLiteral() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .build();

        final TokenBuffer escapedLf = tokenize("\"a\\\nb\"", lexer);
        final TokenBuffer escapedCrLf = tokenize("\"a\\\r\nb\"", lexer);

        assertAll(
                () -> assertKinds(escapedLf, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(escapedLf.text(0)).isEqualTo("\"a\\\nb\""),
                () -> assertThat(escapedLf.end(0)).isEqualTo(6),
                () -> assertThat(escapedLf.diagnostics()).isEmpty(),
                () -> assertKinds(escapedCrLf, RuleKind.STRING, RuleKind.NEWLINE, RuleKind.IDENT,
                        RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(escapedCrLf.text(0)).isEqualTo("\"a\\\r"),
                () -> assertThat(escapedCrLf.start(1)).isEqualTo(4),
                () -> assertThat(escapedCrLf.end(1)).isEqualTo(5),
                () -> assertDiagnosticCodes(escapedCrLf, LexCodes.UNTERMINATED, LexCodes.UNTERMINATED));
    }

    @Test
    @DisplayName("a multiline quote treats line terminators as ordinary body units")
    void scansMultilineQuotedLiteral() {
        final Lexer lexer = quoted(true, '\\');

        final TokenBuffer tokens = tokenize("\"a\r\nb\"", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo("\"a\r\nb\""),
                () -> assertThat(tokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a configured range makes closure relative to the range end")
    void respectsRangeEndInsideQuotedLiteral() {
        final Lexer lexer = quoted(false, '\\');
        final LexOptions options = LexOptions.defaults().withRange(0, 4);

        final TokenBuffer tokens = Tokenizer.tokenize(
                RuleKind.unit("\"abc\"tail"), RuleKind.KINDS.vocabulary(), lexer, options);
        final Diagnostic diagnostic = tokens.diagnostics().getFirst();

        assertAll(
                () -> assertThat(tokens.endOffset()).isEqualTo(4),
                () -> assertThat(tokens.text(0)).isEqualTo("\"abc"),
                () -> assertThat(tokens.flags(0) & TokenFlags.UNTERMINATED).isNotZero(),
                () -> assertThat(diagnostic.labels().get(1).span().start()).isEqualTo(4));
    }

    @Test
    @DisplayName("number rules implement every decimal, prefix, separator and suffix extent case")
    void scansNumberShapeTable() {
        final NumberShape decimal = NumberShape.decimalInteger();
        final NumberShape fraction = decimal.withFraction();
        final NumberShape exponent = decimal.withExponent();
        final NumberShape prefixes = decimal.withRadixPrefixes();
        final NumberShape separated = decimal.withSeparator('_');
        final NumberShape suffixed = decimal.withSuffixes("L", "u8");

        assertAll(
                () -> assertNumber("42", decimal, "42", false),
                () -> assertNumber("42.5", decimal, "42", false),
                () -> assertNumber("42.5", fraction, "42.5", false),
                () -> assertNumber("1..2", fraction, "1", false),
                () -> assertNumber("1.", fraction, "1", false),
                () -> assertNumber("1e5", exponent, "1e5", false),
                () -> assertNumber("1e", exponent, "1e", true),
                () -> assertNumber("1e+", exponent, "1e+", true),
                () -> assertNumber("1e5", decimal, "1e5", true),
                () -> assertNumber("0xFF", prefixes, "0xFF", false),
                () -> assertNumber("0x", prefixes, "0x", true),
                () -> assertNumber("0b12", prefixes, "0b12", true),
                () -> assertNumber("0xFFg", prefixes, "0xFFg", true),
                () -> assertNumber("0x10", decimal, "0x10", true),
                () -> assertNumber("1_000", separated, "1_000", false),
                () -> assertNumber("1__0", separated, "1__0", true),
                () -> assertNumber("1_", separated, "1_", true),
                () -> assertNumber("42u8", suffixed, "42u8", false),
                () -> assertNumber("42u", decimal.withSuffixes("L"), "42u", true));
    }

    @Test
    @DisplayName("fraction lookahead preserves range and member-access punctuation")
    void preservesDotsThatDoNotBeginFractions() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .number(NumberShape.decimalInteger().withFraction(), RuleKind.kind(RuleKind.NUMBER))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .punctuation()
                .build();

        final TokenBuffer tokens = tokenize("1..2 1.method", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.NUMBER, RuleKind.DOT_DOT, RuleKind.NUMBER,
                        RuleKind.ERROR_TOKEN, RuleKind.NUMBER, RuleKind.DOT, RuleKind.IDENT, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo("1"),
                () -> assertThat(tokens.text(1)).isEqualTo(".."),
                () -> assertThat(tokens.text(4)).isEqualTo("1"));
    }

    @Test
    @DisplayName("one malformed number reports AN0104 once over its complete extent")
    void diagnosesMalformedNumberOnce() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .number(NumberShape.decimalInteger().withRadixPrefixes(), RuleKind.kind(RuleKind.NUMBER))
                .build();

        final TokenBuffer tokens = tokenize("0b12", lexer);
        final Diagnostic diagnostic = tokens.diagnostics().getFirst();

        assertAll(
                () -> assertThat(tokens.flags(0) & TokenFlags.MALFORMED).isNotZero(),
                () -> assertDiagnosticCodes(tokens, LexCodes.MALFORMED_NUMBER),
                () -> assertThat(diagnostic.anchorSpan().start()).isZero(),
                () -> assertThat(diagnostic.anchorSpan().end()).isEqualTo(4),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("malformed number literal"));
    }

    @Test
    @DisplayName("unknown Unicode, control and surrogate text is lossless and grouped maximally")
    void groupsUnknownCodePoints() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .build();
        final String supplementary = Character.toString(0x1F600);
        final String loneHigh = Character.toString((char) 0xD800);
        final String text = supplementary + loneHigh + '\0' + '￿';

        final TokenBuffer tokens = tokenize(text, lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.ERROR_TOKEN, RuleKind.EOF),
                () -> assertThat(tokens.text(0)).isEqualTo(text),
                () -> assertThat(tokens.start(0)).isZero(),
                () -> assertThat(tokens.end(0)).isEqualTo(5),
                () -> assertDiagnosticCodes(tokens, LexCodes.UNEXPECTED_CHARACTER));
    }

    @Test
    @DisplayName("an unknown supplementary code point at range end reports one visible-code diagnostic")
    void diagnosesUnknownSupplementaryCodePoint() {
        final String text = Character.toString(0x1F600);
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .build();

        final TokenBuffer tokens = tokenize(text, lexer);

        assertAll(
                () -> assertThat(tokens.end(0)).isEqualTo(2),
                () -> assertThat(tokens.diagnostics()).hasSize(1),
                () -> assertThat(tokens.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("unexpected character `😀`"));
    }

    @Test
    @DisplayName("an unknown control code point is rendered as an upper-case padded Unicode value")
    void rendersUnknownControlCodePoint() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .build();

        final TokenBuffer tokens = tokenize("\0", lexer);

        assertThat(tokens.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("unexpected character `U+0000`");
    }

    @Test
    @DisplayName("a matching custom scanner wins before a longer built-in punctuation match")
    void givesCustomRulesPrecedence() {
        final AtomicInteger calls = new AtomicInteger();
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .custom(CharClass.of("+"), cx -> {
                    calls.incrementAndGet();
                    cx.advance();
                    return RuleKind.kind(RuleKind.STRING);
                })
                .build();

        final TokenBuffer tokens = tokenize("++", lexer);

        assertAll(
                () -> assertKinds(tokens, RuleKind.STRING, RuleKind.STRING, RuleKind.EOF),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("custom scanners may report their own diagnostics without builder invocation")
    void preservesCustomDiagnostics() {
        final AtomicInteger calls = new AtomicInteger();
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .custom(CharClass.of("@"), cx -> {
                    calls.incrementAndGet();
                    cx.advance();
                    cx.error(LexCodes.MALFORMED_NUMBER, Message.text("custom problem"));
                    return RuleKind.kind(RuleKind.ERROR_TOKEN);
                })
                .build();

        assertThat(calls).hasValue(0);
        final TokenBuffer tokens = tokenize("@", lexer);

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(tokens.diagnostics()).hasSize(1),
                () -> assertThat(tokens.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("custom problem"));
    }

    @Test
    @DisplayName("custom scanner contract violations propagate through the driver unchanged")
    void delegatesCustomContractValidation() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .custom(CharClass.of("@"), cx -> RuleKind.kind(RuleKind.IDENT))
                .build();
        final LexOptions options = LexOptions.defaults().withContractPolicy(GrammarBugPolicy.THROW);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                RuleKind.unit("@"), RuleKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(LexerContractException.class)
                .hasMessageContaining("made no progress");
    }

    @Test
    @DisplayName("custom scanners may update modes and default restartability observes the starting stack")
    void preservesCustomModeUpdates() {
        final ModeStack base = TestLexers.baseModes();
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .custom(CharClass.of("{"), cx -> {
                    cx.advance();
                    cx.push(new TestLexers.Interpolation(cx.modes().depth()));
                    return RuleKind.kind(RuleKind.PLUS);
                })
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .build();
        final LexOptions options = LexOptions.defaults().withInitialModes(base);
        final TokenStream stream = Tokenizer.stream(
                RuleKind.unit("{x"), RuleKind.KINDS.vocabulary(), lexer, options);

        assertThat(stream.advance()).isTrue();
        assertThat(stream.isRestartable()).isTrue();
        assertThat(stream.advance()).isTrue();
        assertAll(
                () -> assertThat(stream.kind()).isSameAs(RuleKind.kind(RuleKind.IDENT)),
                () -> assertThat(stream.modes().depth()).isEqualTo(2),
                () -> assertThat(stream.isRestartable()).isFalse());
    }

    @Test
    @DisplayName("token budgets retain driver fallback behavior over mixed rule output")
    void respectsTokenLimit() {
        final Lexer lexer = completeLexer();
        final LexOptions options = LexOptions.defaults().withMaxTokens(3);

        final TokenBuffer tokens = Tokenizer.tokenize(
                RuleKind.unit("let + 42 more"), RuleKind.KINDS.vocabulary(), lexer, options);

        assertAll(
                () -> assertThat(tokens.size()).isEqualTo(5),
                () -> assertThat(tokens.kind(tokens.size() - 2)).isSameAs(RuleKind.kind(RuleKind.ERROR_TOKEN)),
                () -> assertThat(tokens.text(tokens.size() - 2)).isEqualTo(" 42 more"),
                () -> assertThat(tokens.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0106"));
    }

    @Test
    @DisplayName("punctuation and identifier lookahead remain bounded by their scanned candidates")
    void boundsRecordedLookahead() {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .punctuation()
                .build();
        final TokenBuffer tokens = Tokenizer.tokenize(
                RuleKind.unit("<<=abc+x"), RuleKind.KINDS.vocabulary(), lexer,
                LexOptions.defaults().withLookahead(true));

        for (int index = 0; index < tokens.size() - 1; index++) {
            final int maximum = Math.min(tokens.endOffset() + 1, tokens.end(index) + 3);
            assertThat(tokens.lookaheadEnd(index)).isLessThanOrEqualTo(maximum);
        }
        assertAll(
                () -> assertThat(tokens.lookaheadEnd(0)).isLessThanOrEqualTo(3),
                () -> assertThat(tokens.lookaheadEnd(1)).isLessThanOrEqualTo(tokens.end(1) + 1));
    }

    @Test
    @DisplayName("two runs produce identical token columns and diagnostics")
    void isDeterministic() {
        final Lexer lexer = completeLexer();
        final LexOptions options = LexOptions.defaults().withLookahead(true);
        final String text = "let value = 0xFG; // comment\r\n\"open";

        final TokenBuffer first = Tokenizer.tokenize(
                RuleKind.unit(text), RuleKind.KINDS.vocabulary(), lexer, options);
        final TokenBuffer second = Tokenizer.tokenize(
                RuleKind.unit(text), RuleKind.KINDS.vocabulary(), lexer, options);

        TokenizerFuzzTest.assertEquivalent(first, second);
    }

    @Test
    @DisplayName("one built lexer can scan concurrently without shared mutable state")
    void supportsConcurrentRuns() throws Exception {
        final Lexer lexer = completeLexer();
        final String text = "let value = 42; // comment\n\"ok\"";
        final ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            final List<Callable<String>> tasks = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                tasks.add(() -> tokenize(text, lexer).dump());
            }
            final List<Future<String>> futures = executor.invokeAll(tasks);
            final String expected = futures.getFirst().get();
            assertThat(futures).allSatisfy(future -> assertThat(future.get()).isEqualTo(expected));
        } finally {
            executor.close();
        }
    }

    @Test
    @DisplayName("a long all-unknown run observes cancellation within one scan interval")
    void cancelsUnknownRun() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .build();
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                RuleKind.unit("?".repeat(200_000)), RuleKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("a failed-candidate alternation observes cancellation during one unknown run")
    void cancelsPathologicalUnknownRun() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .lineComment("/!", RuleKind.kind(RuleKind.LINE_COMMENT))
                .build();
        final String input = "/".repeat(200_001);
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertKinds(tokenize(input, lexer), RuleKind.ERROR_TOKEN, RuleKind.EOF);
        assertThatThrownBy(() -> Tokenizer.tokenize(
                RuleKind.unit(input), RuleKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("a nesting block comment polls while every body unit starts a failed delimiter")
    void cancelsNestedBlockCommentWithoutBulkSkip() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .blockComment("/*", "*/", true, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .build();
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                RuleKind.unit("/*" + "/*".repeat(100_000)), RuleKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("a quoted escape chain polls when no body text reaches bulk scanning")
    void cancelsQuotedEscapeChainWithoutBulkSkip() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final Lexer lexer = quoted(false, '\\');
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                RuleKind.unit("\"" + "\\a".repeat(100_000)), RuleKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("a malformed number tail polls when no digit run reaches bulk scanning")
    void cancelsMalformedNumberTailWithoutBulkSkip() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER))
                .build();
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                RuleKind.unit("1" + "a".repeat(200_000)), RuleKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("enum and syntax-kind builders produce identical token buffers")
    void enumBuilderLexesLikeKindBuilder() {
        final Lexer kindLexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER))
                .lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT))
                .quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING))
                .punctuation()
                .build();
        final Lexer enumLexer = RuleLexer.builder(RuleKind.KINDS)
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.WHITESPACE)
                .newlines(RuleKind.NEWLINE)
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, RuleKind.IDENT)
                .number(NumberShape.decimalInteger(), RuleKind.NUMBER)
                .lineComment("//", RuleKind.LINE_COMMENT)
                .quoted('"', '\\', false, RuleKind.STRING)
                .punctuation()
                .build();
        final String input = "name 12 + // note\n\"value\"";
        final TokenBuffer kindTokens = tokenize(input, kindLexer);
        final TokenBuffer enumTokens = tokenize(input, enumLexer);

        assertAll(
                () -> assertThat(enumTokens.dump()).isEqualTo(kindTokens.dump()),
                () -> assertThat(enumTokens.diagnostics()).isEmpty(),
                () -> assertThat(kindTokens.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("builder and built lexer summaries retain deterministic registration order")
    void rendersRuleOrder() {
        final RuleLexer.Builder builder = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .punctuation()
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER));

        assertThat(builder.toString()).isEqualTo(
                "RuleLexer.Builder[rules=punctuation, identifiers, number, built=false]");
        final Lexer lexer = builder.build();
        assertAll(
                () -> assertThat(builder.toString()).isEqualTo(
                        "RuleLexer.Builder[rules=punctuation, identifiers, number, built=true]"),
                () -> assertThat(lexer.toString()).isEqualTo(
                        "RuleLexer[rules=punctuation, identifiers, number]"));
    }

    /**
     * Creates a quoted-only lexer for literal extent tests.
     *
     * @param multiline whether line terminators are accepted
     * @param escape the escape unit or {@code -1}
     * @return a new immutable lexer
     */
    @NotNull
    private static Lexer quoted(final boolean multiline, final int escape) {
        return RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .quoted('"', escape, multiline, RuleKind.kind(RuleKind.STRING))
                .build();
    }

    /**
     * Creates a representative lexer containing every built-in rule category.
     *
     * @return a new immutable lexer
     */
    @NotNull
    private static Lexer completeLexer() {
        return RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT))
                .blockComment("/*", "*/", true, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                .quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING))
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT))
                .number(NumberShape.decimalInteger().withRadixPrefixes(), RuleKind.kind(RuleKind.NUMBER))
                .punctuation()
                .build();
    }

    /**
     * Tokenizes complete text with default options and the shared vocabulary.
     *
     * @param text the complete source
     * @param lexer the lexer under test
     * @return the completed token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text, @NotNull final Lexer lexer) {
        return Tokenizer.tokenize(RuleKind.unit(text), RuleKind.KINDS.vocabulary(), lexer);
    }

    /**
     * Asserts one number rule's first token extent, malformed flag and diagnostic count.
     *
     * @param input the complete source
     * @param shape the selected number shape
     * @param expectedText the literal expected first-token text
     * @param malformed whether the first token is malformed
     */
    private static void assertNumber(@NotNull final String input, @NotNull final NumberShape shape,
                                     @NotNull final String expectedText, final boolean malformed) {
        final Lexer lexer = RuleLexer.builder(RuleKind.KINDS.vocabulary())
                .number(shape, RuleKind.kind(RuleKind.NUMBER))
                .punctuation()
                .build();
        final TokenBuffer tokens = tokenize(input, lexer);

        assertThat(tokens.kind(0)).isSameAs(RuleKind.kind(RuleKind.NUMBER));
        assertThat(tokens.text(0)).isEqualTo(expectedText);
        assertThat((tokens.flags(0) & TokenFlags.MALFORMED) != 0).isEqualTo(malformed);
        if (malformed) {
            assertDiagnosticCodes(tokens, LexCodes.MALFORMED_NUMBER);
        } else {
            assertThat(tokens.diagnostics()).isEmpty();
        }
    }

    /**
     * Asserts exact token kinds through EOF.
     *
     * @param tokens the completed buffer
     * @param expected the expected declaration sequence
     */
    private static void assertKinds(@NotNull final TokenBuffer tokens, @NotNull final RuleKind... expected) {
        assertThat(tokens).satisfies(buffer -> {
            assertThat(buffer.size()).isEqualTo(expected.length);
            for (int index = 0; index < expected.length; index++) {
                assertThat(buffer.kind(index)).isSameAs(RuleKind.kind(expected[index]));
            }
        });
    }

    /**
     * Asserts exact diagnostic-code identity and order.
     *
     * @param tokens the completed buffer
     * @param expected the expected code sequence
     */
    private static void assertDiagnosticCodes(@NotNull final TokenBuffer tokens,
                                              @NotNull final LexCodes... expected) {
        assertThat(tokens.diagnostics()).extracting(Diagnostic::code).containsExactly(expected);
    }
}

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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies MiniC preprocessing-token recognition, diagnostics and losslessness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniCLexerTest {

    @Test
    @DisplayName("distinguishes keywords from identifiers and keeps preprocessing numbers whole")
    void scansIdentifiersKeywordsAndNumbers() {
        final String input = "int intx return import _a1 1.5e+3";
        final TokenBuffer tokens = tokenize(input);

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.KW_INT, MiniCKind.WHITESPACE,
                                MiniCKind.IDENT, MiniCKind.WHITESPACE,
                                MiniCKind.KW_RETURN, MiniCKind.WHITESPACE,
                                MiniCKind.KW_IMPORT, MiniCKind.WHITESPACE,
                                MiniCKind.IDENT, MiniCKind.WHITESPACE,
                                MiniCKind.NUMBER, MiniCKind.EOF), kinds(tokens)),
                () -> assertEquals("1.5e+3", tokens.text(tokens.size() - 2)),
                () -> assertEquals(input, tokens.unit().text().asString()),
                () -> assertEquals(List.of(), tokens.diagnostics()));
    }

    @Test
    @DisplayName("recognizes punctuators longest first")
    void scansPunctuatorsLongestFirst() {
        final String input = "... ## <= >= == != && || # .";
        final TokenBuffer tokens = tokenize(input);

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.ELLIPSIS, MiniCKind.WHITESPACE,
                                MiniCKind.HASH_HASH, MiniCKind.WHITESPACE,
                                MiniCKind.LESS_EQUAL, MiniCKind.WHITESPACE,
                                MiniCKind.GREATER_EQUAL, MiniCKind.WHITESPACE,
                                MiniCKind.EQUAL_EQUAL, MiniCKind.WHITESPACE,
                                MiniCKind.NOT_EQUAL, MiniCKind.WHITESPACE,
                                MiniCKind.AND_AND, MiniCKind.WHITESPACE,
                                MiniCKind.OR_OR, MiniCKind.WHITESPACE,
                                MiniCKind.HASH, MiniCKind.WHITESPACE,
                                MiniCKind.DOT, MiniCKind.EOF), kinds(tokens)),
                () -> assertEquals(input, tokens.unit().text().asString()));
    }

    @Test
    @DisplayName("keeps CRLF and a CRLF splice as single trivia tokens")
    void scansCrLfAndSplices() {
        final String input = "a\r\nb\\\r\nc";
        final TokenBuffer tokens = tokenize(input);

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.IDENT, MiniCKind.NEWLINE, MiniCKind.IDENT,
                                MiniCKind.SPLICE, MiniCKind.IDENT, MiniCKind.EOF), kinds(tokens)),
                () -> assertEquals("\r\n", tokens.text(1)),
                () -> assertEquals("\\\r\n", tokens.text(3)),
                () -> assertEquals(input, tokens.unit().text().asString()));
    }

    @Test
    @DisplayName("reports unterminated block comments and quoted tokens without consuming the next line")
    void reportsUnterminatedConstructs() {
        final TokenBuffer comment = tokenize("/* open");
        final TokenBuffer quoted = tokenize("\"abc\nint");

        assertAll(
                () -> assertEquals(List.of("AN0101"), codes(comment)),
                () -> assertEquals(List.of("AN0101"), codes(quoted)),
                () -> assertEquals(MiniCKind.NEWLINE, MiniCKind.KINDS.constant(quoted.kind(1))),
                () -> assertEquals(MiniCKind.KW_INT, MiniCKind.KINDS.constant(quoted.kind(2))),
                () -> assertEquals("\"abc\nint", quoted.unit().text().asString()));
    }

    @Test
    @DisplayName("reports unexpected ASCII and supplementary code points as one token each")
    void reportsUnexpectedCodePoints() {
        final TokenBuffer ascii = tokenize("@");
        final TokenBuffer supplementary = tokenize("😀");

        assertAll(
                () -> assertEquals(List.of(MiniCKind.OTHER, MiniCKind.EOF), kinds(ascii)),
                () -> assertEquals(List.of("AN0100"), codes(ascii)),
                () -> assertEquals(List.of(MiniCKind.OTHER, MiniCKind.EOF), kinds(supplementary)),
                () -> assertEquals(0, supplementary.start(0)),
                () -> assertEquals(2, supplementary.end(0)),
                () -> assertEquals(List.of("AN0100"), codes(supplementary)),
                () -> assertEquals("😀", supplementary.unit().text().asString()));
    }

    @Test
    @DisplayName("keeps escaped quotes and supplementary text inside quoted tokens")
    void scansQuotedEscapesAndSupplementaryText() {
        final String input = "\"a\\\"b😀\" '\\''";
        final TokenBuffer tokens = tokenize(input);

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.STRING, MiniCKind.WHITESPACE, MiniCKind.CHAR, MiniCKind.EOF),
                        kinds(tokens)),
                () -> assertEquals("\"a\\\"b😀\"", tokens.text(0)),
                () -> assertEquals("'\\''", tokens.text(2)),
                () -> assertEquals(input, tokens.unit().text().asString()),
                () -> assertEquals(List.of(), tokens.diagnostics()));
    }

    @Test
    @DisplayName("keeps CR terminators and CR splices distinct from adjacent tokens")
    void scansCrTerminatorsAndSplices() {
        final String input = "a\rb\\\rc";
        final TokenBuffer tokens = tokenize(input);

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.IDENT, MiniCKind.NEWLINE, MiniCKind.IDENT,
                                MiniCKind.SPLICE, MiniCKind.IDENT, MiniCKind.EOF), kinds(tokens)),
                () -> assertEquals("\r", tokens.text(1)),
                () -> assertEquals("\\\r", tokens.text(3)),
                () -> assertEquals(input, tokens.unit().text().asString()));
    }

    @Test
    @DisplayName("recognizes dot numbers without consuming standalone and ellipsis punctuators")
    void scansDotNumbersAndPunctuators() {
        final TokenBuffer tokens = tokenize(".5 ... .");

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.NUMBER, MiniCKind.WHITESPACE, MiniCKind.ELLIPSIS,
                                MiniCKind.WHITESPACE, MiniCKind.DOT, MiniCKind.EOF), kinds(tokens)),
                () -> assertEquals(".5", tokens.text(0)),
                () -> assertEquals("...", tokens.text(2)),
                () -> assertEquals(".", tokens.text(4)));
    }

    @Test
    @DisplayName("reports and flags an unterminated character token without consuming its newline")
    void flagsUnterminatedCharacterTokens() {
        final TokenBuffer tokens = tokenize("'x\r\nint");

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.CHAR, MiniCKind.NEWLINE, MiniCKind.KW_INT, MiniCKind.EOF), kinds(tokens)),
                () -> assertEquals(TokenFlags.UNTERMINATED, tokens.flags(0) & TokenFlags.UNTERMINATED),
                () -> assertEquals(List.of("AN0101"), codes(tokens)),
                () -> assertEquals(
                        "unterminated quoted token", tokens.diagnostics().getFirst().message().toPlainString()),
                () -> assertEquals("'x\r\nint", tokens.unit().text().asString()));
    }

    @Test
    @DisplayName("stops a line comment before a CRLF terminator")
    void stopsLineCommentsBeforeCrLf() {
        final TokenBuffer tokens = tokenize("// note\r\nint");

        assertAll(
                () -> assertEquals(List.of(
                                MiniCKind.LINE_COMMENT, MiniCKind.NEWLINE, MiniCKind.KW_INT, MiniCKind.EOF),
                        kinds(tokens)),
                () -> assertEquals("// note", tokens.text(0)),
                () -> assertEquals("\r\n", tokens.text(1)));
    }

    /**
     * Tokenizes one standalone MiniC fixture.
     *
     * @param input complete source text
     * @return lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String input) {
        return Tokenizer.tokenize(
                SourceText.of("test.c", input), MiniCKind.KINDS.vocabulary(), MiniCLexer.LEXER);
    }

    /**
     * Converts registry-owned token kinds to MiniC declarations.
     *
     * @param tokens token buffer including EOF
     * @return immutable declaration list
     */
    @NotNull
    private static List<MiniCKind> kinds(@NotNull final TokenBuffer tokens) {
        final ArrayList<MiniCKind> result = new ArrayList<>(tokens.size());
        for (int index = 0; index < tokens.size(); index++) {
            result.add(Objects.requireNonNull(MiniCKind.KINDS.constant(tokens.kind(index)), "kind"));
        }
        return List.copyOf(result);
    }

    /**
     * Extracts diagnostic ids in emission order.
     *
     * @param tokens token buffer
     * @return immutable code-id list
     */
    @NotNull
    private static List<String> codes(@NotNull final TokenBuffer tokens) {
        return tokens.diagnostics().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "code").id())
                .toList();
    }
}

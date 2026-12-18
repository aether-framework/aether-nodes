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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies modal lexing, recovering parsing and facade registration for the configuration language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfLanguageTest {

    @Test
    @DisplayName("value text excludes trailing blanks but retains interior blanks")
    void valueStopsBeforeTrailingBlanks() {
        final LanguageResult<SyntaxTree> first = parse("host   =   x   \n");
        final LanguageResult<SyntaxTree> second = parse("k = v w  \n");
        final LanguageResult<SyntaxTree> empty = parse("k =\n");
        final LanguageResult<SyntaxTree> finalValue = parse("k = v");

        assertAll(
                () -> assertEquals(
                        List.of(
                                ConfKind.KEY, ConfKind.WHITESPACE, ConfKind.EQ, ConfKind.WHITESPACE,
                                ConfKind.VALUE_TEXT, ConfKind.WHITESPACE, ConfKind.NEWLINE, ConfKind.EOF),
                        kinds(first)),
                () -> assertEquals(List.of("host", "   ", "=", "   ", "x", "   ", "\n", ""),
                        tokenTexts(first)),
                () -> assertEquals("v w", tokenText(second, ConfKind.VALUE_TEXT)),
                () -> assertEquals(List.of(ConfKind.KEY, ConfKind.WHITESPACE, ConfKind.EQ,
                        ConfKind.NEWLINE, ConfKind.EOF), kinds(empty)),
                () -> assertEquals("v", tokenText(finalValue, ConfKind.VALUE_TEXT)));
    }

    @Test
    @DisplayName("value mode ends at every physical line terminator")
    void valueModeEndsAtLineEnd() {
        final LanguageResult<SyntaxTree> result = parse("a =\n[b]\n");
        final LanguageResult<SyntaxTree> bracketValue = parse("[=]");

        assertAll(
                () -> assertEquals(List.of("Entry", "Header"), itemNames(result)),
                () -> assertEquals(List.of(
                                ConfKind.L_BRACKET, ConfKind.EQ, ConfKind.VALUE_TEXT, ConfKind.EOF),
                        kinds(bracketValue)),
                () -> assertEquals("]", tokenText(bracketValue, ConfKind.VALUE_TEXT)));
    }

    @Test
    @DisplayName("CRLF is one token while adjacent LF and CR remain separate")
    void lineEndsAreSingleTokens() {
        final LanguageResult<SyntaxTree> result = parse("\r\n\n\r");
        final List<String> newlines = tokenTexts(result).stream().filter(text -> !text.isEmpty()).toList();

        assertEquals(List.of("\r\n", "\n", "\r"), newlines);
    }

    @Test
    @DisplayName("a hash character inside a value remains value text")
    void hashInsideValueIsText() {
        final LanguageResult<SyntaxTree> result = parse("port = 80 # web\n# comment\n");

        assertAll(
                () -> assertEquals("80 # web", tokenText(result, ConfKind.VALUE_TEXT)),
                () -> assertEquals("# comment", tokenText(result, ConfKind.COMMENT)));
    }

    @Test
    @DisplayName("file recovery consumes stray closing tokens and retains later items")
    void recoversAfterStrayCloser() {
        final LanguageResult<SyntaxTree> result = parse("] x = 1\n= 2\n[a]\nb = 3\n");

        assertAll(
                () -> assertEquals(List.of("Entry", "Header", "Entry"), itemNames(result)),
                () -> assertEquals(List.of("AN0201", "AN0201"), codes(result)),
                () -> assertEquals("] x = 1\n= 2\n[a]\nb = 3\n", Objects.requireNonNull(result.value()).text()));
    }

    @Test
    @DisplayName("the malformed walkthrough stays lossless and reports diagnostics in phase order")
    void resilienceWalkthrough() {
        final String text = "[server\nport 80\nhost = x";
        final LanguageResult<SyntaxTree> result = parse(text);

        assertAll(
                () -> assertEquals(List.of("AN0100", "AN0100", "AN0200", "AN0200"), codes(result)),
                () -> assertEquals(text, Objects.requireNonNull(result.value()).text()));
    }

    @Test
    @DisplayName("empty input is classified as empty")
    void emptyInputIsEmpty() {
        final LanguageResult<SyntaxTree> result = parse("");

        assertAll(
                () -> assertEquals(InputStatus.EMPTY, result.status()),
                () -> assertEquals("", Objects.requireNonNull(result.value()).text()),
                () -> assertTrue(result.diagnostics().isEmpty()));
    }

    @Test
    @DisplayName("a byte-order mark in the string entry point is ordinary malformed input")
    void byteOrderMarkIsReported() {
        final LanguageResult<SyntaxTree> result = parse("﻿[a]\n");

        assertEquals(List.of("AN0100", "AN0201"), codes(result));
    }

    @Test
    @DisplayName("bidi controls in comments and values report one warning per token")
    void warnsAboutTextFlowControls() {
        final String control = Character.toString(0x202E);
        final LanguageResult<SyntaxTree> result = parse("# " + control + "\n[a]\nk = x" + control + "y\n");

        assertEquals(List.of("AN0105", "AN0105"), codes(result));
    }

    @Test
    @DisplayName("the facade registry knows language, preprocessing and kit codes")
    void registryKnowsFrameworkAndKitCodes() {
        assertAll(
                () -> assertEquals("CF0001", ConfLanguage.LANGUAGE.codes().find("CF0001").id()),
                () -> assertEquals("AN0448", ConfLanguage.LANGUAGE.codes().find("AN0448").id()),
                () -> assertEquals("AN1040", ConfLanguage.LANGUAGE.codes().find("AN1040").id()),
                () -> assertEquals("AN1009", ConfLanguage.LANGUAGE.codes().find("AN1009").id()),
                () -> assertEquals("AN1040", ConfLanguage.LANGUAGE.codes().find("an1040").id()),
                () -> assertNull(ConfLanguage.LANGUAGE.codes().find("XX1")),
                () -> assertSame(ConfCodes.SPACE, ConfLanguage.LANGUAGE.codeSpace()));
    }

    /**
     * Parses source under the stable example name.
     *
     * @param text complete physical source
     * @return finished tree result
     */
    @NotNull
    private static LanguageResult<SyntaxTree> parse(@NotNull final String text) {
        return ConfLanguage.LANGUAGE.parse("app.conf", text);
    }

    /**
     * Returns token declarations in buffer order, including EOF.
     *
     * @param result finished parse result
     * @return immutable declaration list
     */
    @NotNull
    private static List<ConfKind> kinds(@NotNull final LanguageResult<SyntaxTree> result) {
        final TokenBuffer tokens = Objects.requireNonNull(result.tokens());
        final List<ConfKind> kinds = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            kinds.add(ConfKind.KINDS.require(tokens.kind(index)));
        }
        return List.copyOf(kinds);
    }

    /**
     * Returns exact token spellings in buffer order.
     *
     * @param result finished parse result
     * @return immutable spelling list
     */
    @NotNull
    private static List<String> tokenTexts(@NotNull final LanguageResult<SyntaxTree> result) {
        final TokenBuffer tokens = Objects.requireNonNull(result.tokens());
        final List<String> texts = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            texts.add(tokens.text(index));
        }
        return List.copyOf(texts);
    }

    /**
     * Finds the spelling of the first token with one declaration.
     *
     * @param result finished parse result
     * @param kind declaration to find
     * @return exact token spelling
     * @throws AssertionError if no token has the declaration
     */
    @NotNull
    private static String tokenText(@NotNull final LanguageResult<SyntaxTree> result, @NotNull final ConfKind kind) {
        final TokenBuffer tokens = Objects.requireNonNull(result.tokens());
        for (int index = 0; index < tokens.size(); index++) {
            if (ConfKind.KINDS.require(tokens.kind(index)) == kind) {
                return tokens.text(index);
            }
        }
        throw new AssertionError("missing token kind: " + kind);
    }

    /**
     * Returns typed item record names in source order.
     *
     * @param result finished parse result
     * @return immutable item-name list
     */
    @NotNull
    private static List<String> itemNames(@NotNull final LanguageResult<SyntaxTree> result) {
        final SyntaxTree tree = Objects.requireNonNull(result.value());
        return ConfViews.ConfFile.TYPE.require(tree.root()).items().stream()
                .map(item -> item.getClass().getSimpleName())
                .toList();
    }

    /**
     * Returns diagnostic ids in stable result order.
     *
     * @param result finished parse result
     * @return immutable code-id list preserving duplicates
     */
    @NotNull
    private static List<String> codes(@NotNull final LanguageResult<?> result) {
        return result.diagnostics().stream()
                .map(Diagnostic::code)
                .map(Objects::requireNonNull)
                .map(code -> code.id())
                .toList();
    }
}

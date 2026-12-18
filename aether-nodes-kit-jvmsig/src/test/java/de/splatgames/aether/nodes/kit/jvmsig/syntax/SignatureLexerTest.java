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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies deterministic Java-like signature tokenization and malformed-input recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureLexerTest {

    @Test
    @DisplayName("a method signature has the expected lossless token dump")
    void dumpsMethodTokens() {
        final TokenBuffer tokens = tokens("void foo(String s, int[] a)");
        assertThat(tokens.dump()).isEqualTo("""
                VOID@0..4 "void" [AT_LINE_START]
                WHITESPACE@4..5 " "
                IDENT@5..8 "foo" [JOINT_WITH_NEXT]
                L_PAREN@8..9 "(" [JOINT_WITH_NEXT]
                IDENT@9..15 "String"
                WHITESPACE@15..16 " "
                IDENT@16..17 "s" [JOINT_WITH_NEXT]
                COMMA@17..18 ","
                WHITESPACE@18..19 " "
                INT@19..22 "int" [JOINT_WITH_NEXT]
                L_BRACKET@22..23 "[" [JOINT_WITH_NEXT]
                R_BRACKET@23..24 "]"
                WHITESPACE@24..25 " "
                IDENT@25..26 "a" [JOINT_WITH_NEXT]
                R_PAREN@26..27 ")" [JOINT_WITH_NEXT]
                EOF@27..27 ""
                """);
    }

    @Test
    @DisplayName("dollar signs and supplementary Java identifier characters stay in one token")
    void scansUnicodeIdentifiersByCodePoint() {
        final String mathematicalA = new String(Character.toChars(0x1D400));
        final TokenBuffer tokens = tokens("Map$Entry p.Été " + mathematicalA);
        assertThat(kindNames(tokens)).containsExactly(
                "IDENT", "WHITESPACE", "IDENT", "DOT", "IDENT", "WHITESPACE", "IDENT", "EOF");
        assertThat(tokens.start(6)).isEqualTo(16);
        assertThat(tokens.end(6)).isEqualTo(18);
        assertThat(tokens.text(0)).isEqualTo("Map$Entry");
        assertThat(tokens.text(4)).isEqualTo("Été");
    }

    @Test
    @DisplayName("identifier-ignorables lone surrogates and non-Java spaces become error tokens")
    void reportsUnsupportedCodePoints() {
        final String input = "Str﻿ing\uD800 ";
        final TokenBuffer tokens = tokens(input);
        assertThat(kindNames(tokens)).containsExactly(
                "IDENT", "ERROR_TOKEN", "IDENT", "ERROR_TOKEN", "ERROR_TOKEN", "EOF");
        assertThat(tokens.start(1)).isEqualTo(3);
        assertThat(tokens.end(1)).isEqualTo(4);
        assertThat(tokens.start(3)).isEqualTo(7);
        assertThat(tokens.end(3)).isEqualTo(8);
        assertThat(tokens.diagnostics()).hasSize(3);
        assertThat(tokens.diagnostics().stream().map(SignatureLexerTest::codeId))
                .containsExactly("AN0100", "AN0100", "AN0100");
    }

    @Test
    @DisplayName("ellipsis dots modifiers reserved words and restricted identifiers are distinguished")
    void classifiesSpecialWordsAndDots() {
        final TokenBuffer tokens = tokens(
                "... .. . non-sealed nonsealed non-sealedX _ __ sealed record var true false null");
        assertThat(kindNames(tokens)).containsExactly(
                "ELLIPSIS", "WHITESPACE", "DOT", "DOT", "WHITESPACE", "DOT", "WHITESPACE", "MODIFIER",
                "WHITESPACE", "IDENT", "WHITESPACE", "IDENT", "ERROR_TOKEN", "IDENT", "WHITESPACE",
                "RESERVED", "WHITESPACE", "IDENT", "WHITESPACE", "IDENT", "WHITESPACE", "IDENT",
                "WHITESPACE", "IDENT", "WHITESPACE", "RESERVED", "WHITESPACE", "RESERVED", "WHITESPACE",
                "RESERVED", "EOF");
        assertThat(tokens.text(7)).isEqualTo("non-sealed");
        assertThat(tokens.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(codeId(diagnostic)).isEqualTo("AN0100"));
    }

    @Test
    @DisplayName("annotation literals and punctuation remain balanced-skip tokens")
    void scansAnnotationPayload() {
        final TokenBuffer tokens = tokens("@Size(max = \")\") 'a' 1.5e3");
        assertThat(kindNames(tokens)).containsExactly(
                "AT", "IDENT", "L_PAREN", "IDENT", "WHITESPACE", "PUNCT", "WHITESPACE", "STRING",
                "R_PAREN", "WHITESPACE", "CHAR_LITERAL", "WHITESPACE", "NUMBER", "EOF");
        assertThat(tokens.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("unterminated literals stop at a line terminator and report AN0101")
    void reportsUnterminatedLiterals() {
        final TokenBuffer stringTokens = tokens("\"unterminated\nnext");
        final TokenBuffer charTokens = tokens("'");
        assertThat(kindNames(stringTokens)).containsExactly("STRING", "WHITESPACE", "IDENT", "EOF");
        assertThat(stringTokens.text(0)).isEqualTo("\"unterminated");
        assertThat(stringTokens.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(codeId(diagnostic)).isEqualTo("AN0101"));
        assertThat(kindNames(charTokens)).containsExactly("CHAR_LITERAL", "EOF");
        assertThat(charTokens.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(codeId(diagnostic)).isEqualTo("AN0101"));
    }

    @Test
    @DisplayName("adjacent Java whitespace including CRLF forms one trivia token")
    void scansWhitespaceAsOneRun() {
        final TokenBuffer tokens = tokens(" \t\f\r\n\r\n");
        assertThat(kindNames(tokens)).containsExactly("WHITESPACE", "EOF");
        assertThat(tokens.start(0)).isZero();
        assertThat(tokens.end(0)).isEqualTo(7);
    }

    @Test
    @DisplayName("comments backslashes and hyphens are not silently interpreted")
    void reportsUnsupportedSourceSyntax() {
        final TokenBuffer tokens = tokens("/* \\ -");
        assertThat(kindNames(tokens)).containsExactly(
                "ERROR_TOKEN", "ERROR_TOKEN", "WHITESPACE", "ERROR_TOKEN", "WHITESPACE", "ERROR_TOKEN", "EOF");
        assertThat(tokens.diagnostics()).hasSize(4);
    }

    @Test
    @DisplayName("text-flow controls in string literals report AN0105 without changing the token kind")
    void reportsTextFlowControl() {
        final String override = Character.toString(0x202E);
        final TokenBuffer tokens = tokens("\"a" + override + "b\"");
        assertThat(kindNames(tokens)).containsExactly("STRING", "EOF");
        assertThat(tokens.diagnostics()).singleElement().satisfies(
                diagnostic -> assertThat(codeId(diagnostic)).isEqualTo("AN0105"));
    }

    @Test
    @DisplayName("empty and whitespace-only texts end deterministically in EOF")
    void scansEmptyInputs() {
        assertThat(kindNames(tokens(""))).containsExactly("EOF");
        assertThat(kindNames(tokens("   "))).containsExactly("WHITESPACE", "EOF");
    }

    @Test
    @DisplayName("identifier validation exactly follows the lexer identifier rule")
    void validatesIdentifiers() {
        assertThat(List.of("a", "$", "Été", "sealed", "var"))
                .allMatch(SignatureLexer::isIdentifier);
        assertThat(List.of(
                "", "int", "_", "goto", "static", "true", "false", "null", "non-sealed", "a.b", "\uD800"))
                .noneMatch(SignatureLexer::isIdentifier);
        assertThatNullPointerException().isThrownBy(() -> SignatureLexer.isIdentifier(null))
                .withMessage("text");
    }

    @Test
    @DisplayName("the lexer is shared named and rejects null convenience arguments")
    void exposesSharedInstanceAndRejectsNull() {
        assertThat(SignatureLexer.instance()).isSameAs(SignatureLexer.instance());
        assertThat(SignatureLexer.instance().toString()).isEqualTo("SignatureLexer");
        assertThatNullPointerException().isThrownBy(() -> SignatureLexer.tokenize((SourceText) null))
                .withMessageContaining("text");
        assertThatNullPointerException().isThrownBy(
                () -> SignatureLexer.tokenize((SourceUnit) null, LexOptions.defaults()))
                .withMessageContaining("unit");
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("<signature>", "int"));
        assertThatNullPointerException().isThrownBy(() -> SignatureLexer.tokenize(unit, null))
                .withMessageContaining("options");
    }

    /**
     * Tokenizes one standalone fixture.
     *
     * @param text the fixture text
     * @return its immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        return SignatureLexer.tokenize(SourceText.of("<signature>", text));
    }

    /**
     * Extracts kind names in token order for compact lexical assertions.
     *
     * @param tokens the token buffer
     * @return a new mutable list of names including EOF
     */
    @NotNull
    private static List<String> kindNames(@NotNull final TokenBuffer tokens) {
        final List<String> names = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            names.add(tokens.kind(index).name());
        }
        return names;
    }

    /**
     * Extracts the required framework code id from a lexer diagnostic.
     *
     * @param diagnostic the diagnostic to inspect
     * @return its non-null wire id
     */
    @NotNull
    private static String codeId(@NotNull final Diagnostic diagnostic) {
        return Objects.requireNonNull(diagnostic.code(), "diagnostic code").id();
    }
}

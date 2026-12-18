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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies level-one lossless tree parsing, diagnostics and text edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageParseTest {

    /**
     * Literal ASCII rendering for one unexpected source character.
     */
    private static final String EXPECTED_ERROR = """
            error[AN0100]: unexpected character ?
             --> <input>:1:1
              |
            1 | ?
              | ^

            error: aborting due to 1 previous error
            """;

    @Test
    @DisplayName("clean tree parse returns every level-one artifact")
    void parsesCleanTree() {
        final Language language = LanguageTestSupport.language();

        final LanguageResult<SyntaxTree> result = language.parse("a + b");

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.errorProof()).isNull(),
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("a + b"),
                () -> assertThat(result.unit()).isNotNull(),
                () -> assertThat(result.unit().name()).isEqualTo("<input>"),
                () -> assertThat(result.sources().size()).isEqualTo(1),
                () -> assertThat(result.tokens()).isNotNull(),
                () -> assertThat(result.render()).isEmpty());
    }

    @Test
    @DisplayName("named text retains its exact display name")
    void retainsName() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("cfg", "a");

        assertThat(result.unit().name()).isEqualTo("cfg");
    }

    @Test
    @DisplayName("empty input produces an empty lossless tree")
    void parsesEmptyInput() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("");

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.EMPTY),
                () -> assertThat(result.valueOrThrow().text()).isEmpty(),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.render()).isEmpty());
    }

    @Test
    @DisplayName("trivia-only input remains lossless and classifies as empty")
    void parsesTriviaOnlyInput() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("   \n");

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.EMPTY),
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("   \n"),
                () -> assertThat(result.hasErrors()).isFalse());
    }

    @Test
    @DisplayName("CRLF, lone CR and mixed line terminators round trip exactly")
    void preservesLineTerminators() {
        final Language language = LanguageTestSupport.language();
        final List<String> inputs = List.of("a\r\nb", "a\rb", "a\n\rb");

        for (final String input : inputs) {
            assertThat(language.parse(input).valueOrThrow().text()).isEqualTo(input);
        }
    }

    @Test
    @DisplayName("in-memory byte-order mark remains ordinary lossless text")
    void preservesByteOrderMark() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("﻿a");

        assertThat(result.value().text()).isEqualTo("﻿a");
    }

    @Test
    @DisplayName("lone surrogate remains lossless malformed input instead of throwing")
    void preservesLoneSurrogate() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("\uD800");

        assertAll(
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.value().text()).isEqualTo("\uD800"),
                () -> assertThat(result.hasErrors()).isTrue());
    }

    @Test
    @DisplayName("malformed input returns an invalid result and deterministic ASCII rendering")
    void rendersMalformedInput() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("?");

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.errorProof()).isNotNull(),
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.value().text()).isEqualTo("?"),
                () -> assertThat(result.render()).isEqualTo(EXPECTED_ERROR));
    }

    @Test
    @DisplayName("parser forwards one lexer diagnostic exactly once")
    void forwardsLexerDiagnosticOnce() {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parse("\"unterminated");

        assertThat(result.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code() == LexCodes.UNTERMINATED))
                .hasSize(1);
    }

    @Test
    @DisplayName("lexer diagnostics precede parser diagnostics")
    void ordersLexerBeforeParserDiagnostics() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .tree(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.ROOT),
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::fileThenExpectPlus)
                .build();

        final LanguageResult<SyntaxTree> result = language.parse("?");

        assertThat(result.diagnostics().stream()
                .map(diagnostic -> diagnostic.code() == null ? "<none>" : diagnostic.code().id()))
                .containsExactly(LexCodes.UNEXPECTED_CHARACTER.id(), ParseCodes.EXPECTED_TOKEN.id());
    }

    @Test
    @DisplayName("default grammar bug policy returns an invalid fallback tree")
    void reportsGrammarBugWithFallbackTree() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .tree(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.ROOT),
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::bug)
                .build();

        final LanguageResult<SyntaxTree> result = language.parse("a b");

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.errorProof()).isNotNull(),
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.value().text()).isEqualTo("a b"),
                () -> assertThat(SyntaxDump.indented(result.value().root())).isEqualTo("""
                        ROOT@0..3
                          ERROR@0..3
                            IDENT@0..1 "a"
                            WHITESPACE@1..2 " "
                            IDENT@2..3 "b"
                          EOF@3..3 ""
                        """));
    }

    @Test
    @DisplayName("tree replay uses the parser-relexed replacement token buffer")
    void replaysRelexedBuffer() {
        final Lexer replacement = context -> {
            context.advance();
            return LanguageTestSupport.kind(LanguageTestSupport.TinyKind.IDENT);
        };
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .parseOptions(ParseOptions.tree().withRelexing(true))
                .tree(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.ROOT),
                        parser -> parser,
                        parser -> {
                            parser.relexFrom(LexOptions.defaults().initialModes(), replacement);
                            while (!parser.atEof()) {
                                parser.bump();
                            }
                        })
                .build();

        final LanguageResult<SyntaxTree> result = language.parse("ab");

        assertAll(
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("ab"),
                () -> assertThat(result.tokens().size()).isEqualTo(3));
    }

    @Test
    @DisplayName("invalid trivia policy split propagates its sink contract failure")
    void propagatesInvalidTriviaSplit() {
        final Language language = LanguageTestSupport.builder()
                .triviaPolicy(run -> run.length() + 1)
                .build();

        assertThatIllegalStateException()
                .isThrownBy(() -> language.parse("a b"))
                .withMessageContaining("trivia policy");
    }

    @Test
    @DisplayName("tree entry exceptions propagate unchanged")
    void propagatesTreeEntryException() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .tree(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.ROOT), parser -> parser,
                        parser -> {
                            throw new IllegalStateException("boom-tree");
                        })
                .build();

        assertThatIllegalStateException()
                .isThrownBy(() -> language.parse("a"))
                .withMessage("boom-tree");
    }

    @Test
    @DisplayName("tree parse requires a configured tree entry")
    void requiresTreeEntry() {
        final Language language = LanguageTestSupport.valueLanguage();

        assertThatIllegalStateException()
                .isThrownBy(() -> language.parse("x"))
                .withMessage("this language has no tree entry; use parseValue or Language.Builder.tree");
    }

    @Test
    @DisplayName("equal input produces equal rendering and tree dumps on repetition")
    void repeatsDeterministically() {
        final Language language = LanguageTestSupport.language();

        final LanguageResult<SyntaxTree> first = language.parse("a + ?");
        final LanguageResult<SyntaxTree> second = language.parse("a + ?");

        assertAll(
                () -> assertThat(first.render()).isEqualTo(second.render()),
                () -> assertThat(SyntaxDump.indented(first.value().root()))
                        .isEqualTo(SyntaxDump.indented(second.value().root())));
    }

    @Test
    @DisplayName("valueOrThrow returns a clean tree and preserves diagnostic failure")
    void convertsResultFailures() {
        final Language language = LanguageTestSupport.language();
        final LanguageResult<SyntaxTree> clean = language.parse("a");
        final LanguageResult<SyntaxTree> invalid = language.parse("?");

        assertAll(
                () -> assertThat(clean.valueOrThrow()).isSameAs(clean.value()),
                () -> assertThatThrownBy(invalid::valueOrThrow)
                        .isInstanceOfSatisfying(DiagnosticException.class,
                                exception -> assertThat(exception.diagnostics())
                                        .isSameAs(invalid.diagnostics())));
    }

    @Test
    @DisplayName("tree parse overloads reject null arguments")
    void rejectsNullArguments() {
        final Language language = LanguageTestSupport.language();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse((String) null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse(null, "text"))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse("name", null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> language.parse((SourceText) null))
                        .withMessage("text"));
    }
}

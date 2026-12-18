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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.parse.TestParsers.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser-directed suffix relexing and deferred lexer-diagnostic emission.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserRelexTest {

    /**
     * Base mode used by every stateless test lexer.
     */
    @NotNull
    private static final ModeStack BASE_MODES = ModeStack.of(new BaseMode());

    /**
     * Lexer producing identifiers and a division-like STAR token.
     */
    @NotNull
    private static final Lexer ORIGINAL_LEXER = context -> {
        if (CharClass.ASCII_IDENT_START.contains(context.peekCodePoint())) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(ParseKind.IDENT);
        }
        context.advanceCodePoint();
        return kind(ParseKind.STAR);
    };

    /**
     * Lexer reclassifying one slash as NUMBER while preserving following identifiers.
     */
    @NotNull
    private static final Lexer CONTEXTUAL_LEXER = context -> {
        if (CharClass.ASCII_IDENT_START.contains(context.peekCodePoint())) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(ParseKind.IDENT);
        }
        context.advanceCodePoint();
        return kind(ParseKind.NUMBER);
    };

    @Test
    @DisplayName("parser relexing is identical to relexing the same raw suffix up front")
    void matchesUpFrontDifferential() {
        final TokenBuffer original = tokenize("a/b", ORIGINAL_LEXER);
        final TokenBuffer expectedTokens = Tokenizer.relexFrom(
                original, 1, BASE_MODES, CONTEXTUAL_LEXER, LexOptions.defaults());
        final Parser parser = TestParsers.parser(original, ParseOptions.tree().withRelexing(true));
        final Marker root = parser.open();
        parser.bump();
        parser.relexFrom(BASE_MODES, CONTEXTUAL_LEXER);
        assertThat(parser.current()).isSameAs(kind(ParseKind.NUMBER));
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(ParseKind.ROOT));
        final ParseEvents actual = parser.finish();
        final ParseEvents expected = TestParsers.flatEvents(expectedTokens);

        assertAll(
                () -> assertThat(actual.dump()).isEqualTo(expected.dump()),
                () -> assertThat(actual.dump()).isEqualTo("""
                        ROOT@0..3
                          IDENT@0..1 "a"
                          NUMBER@1..2 "/"
                          IDENT@2..3 "b"
                          EOF@3..3 ""
                        """));
    }

    @Test
    @DisplayName("restart advances past unconsumed tokens sharing a consumed virtual token offset")
    void preservesEqualOffsetPrefix() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("relex.virtual", "a"));
        final TokenBuffer original = TokenBuffer.builder(unit, ParseKind.KINDS.vocabulary())
                .add(kind(ParseKind.VIRTUAL), 0, 0)
                .add(kind(ParseKind.VIRTUAL), 0, 0)
                .add(kind(ParseKind.IDENT), 0, 0)
                .build(1);
        final Parser parser = TestParsers.parser(original, ParseOptions.tree().withRelexing(true));
        final Marker root = parser.open();
        parser.bump();

        parser.relexFrom(BASE_MODES, CONTEXTUAL_LEXER);

        assertThat(parser.current()).isSameAs(kind(ParseKind.VIRTUAL));
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(ParseKind.ROOT));
        assertThat(parser.finish().dump()).isEqualTo("""
                ROOT@0..1
                  VIRTUAL@0..0 ""
                  VIRTUAL@0..0 ""
                  IDENT@0..1 "a"
                  EOF@1..1 ""
                """);
    }

    @Test
    @DisplayName("a diagnostic in a discarded suffix is never submitted")
    void discardsStaleSuffixDiagnostics() {
        final Diagnostic stale = Diagnostic.builder(Severity.ERROR, Message.text("stale suffix")).build();
        final TokenBuffer original = attachedDiagnosticBuffer(stale);
        final ParseResult<String> result = relexAndConsume(original, CONTEXTUAL_LEXER, true);

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.tokens()).isNotSameAs(original),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE));
    }

    @Test
    @DisplayName("a replacement suffix diagnostic is submitted exactly once")
    void emitsReplacementDiagnosticsOnce() {
        final Diagnostic stale = Diagnostic.builder(Severity.ERROR, Message.text("stale suffix")).build();
        final TokenBuffer original = attachedDiagnosticBuffer(stale);
        final Lexer replacement = context -> {
            context.advanceCodePoint();
            context.error(LexCodes.MALFORMED_NUMBER, Message.text("replacement suffix"));
            return kind(ParseKind.IDENT);
        };
        final ParseResult<String> result = relexAndConsume(original, replacement, true);

        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().getFirst().code()).isSameAs(LexCodes.MALFORMED_NUMBER),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("replacement suffix"));
    }

    @Test
    @DisplayName("disabling lexer diagnostics suppresses both stale and replacement suffix diagnostics")
    void honorsDisabledLexDiagnostics() {
        final Diagnostic stale = Diagnostic.builder(Severity.ERROR, Message.text("stale suffix")).build();
        final TokenBuffer original = attachedDiagnosticBuffer(stale);
        final Lexer replacement = context -> {
            context.advanceCodePoint();
            context.error(LexCodes.MALFORMED_NUMBER, Message.text("replacement suffix"));
            return kind(ParseKind.IDENT);
        };
        final ParseResult<String> result = relexAndConsume(original, replacement, false);

        assertThat(result.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("finish submits unreached lexer diagnostics before trailing-input diagnostics")
    void flushesUnreachedDiagnosticsInTokenOrder() {
        final Diagnostic lexerDiagnostic = Diagnostic.builder(
                Severity.ERROR, Message.text("unreached lexer diagnostic")).build();
        final TokenBuffer tokens = attachedDiagnosticBuffer(lexerDiagnostic);
        final ParseResult<String> result = Parsing.parse(tokens,
                ParseOptions.defaults().withRelexing(true), Diagnostics.create(),
                parser -> parser, parser -> "value");

        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code() == null
                        ? diagnostic.message().toPlainString() : diagnostic.code().id())
                .containsExactly("unreached lexer diagnostic", "AN0203");
    }

    @Test
    @DisplayName("an abort flushes unreached lexer diagnostics in relexing mode")
    void flushesUnreachedDiagnosticsWhenAborted() {
        final Diagnostic lexerDiagnostic = Diagnostic.builder(
                Severity.ERROR, Message.text("unreached lexer diagnostic")).build();
        final TokenBuffer tokens = attachedDiagnosticBuffer(lexerDiagnostic);
        final ParseOptions options = ParseOptions.defaults().withRelexing(true)
                .withGrammarBugPolicy(GrammarBugPolicy.REPORT);

        final ParseResult<String> result = Parsing.parse(tokens, options, Diagnostics.create(), parser -> parser,
                parser -> {
                    parser.bump();
                    parser.open().complete(kind(ParseKind.IDENT));
                    return "unreachable";
                });

        assertAll(
                () -> assertThat(result.aborted()).isTrue(),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code() == null
                                ? diagnostic.message().toPlainString() : diagnostic.code().id())
                        .containsExactly("unreached lexer diagnostic", "AN0292"));
    }

    @Test
    @DisplayName("relexing preserves diagnostics when a parser error follows full consumption")
    void preservesDiagnosticsWhenParserErrorFollowsConsumption() {
        final Diagnostic lexerDiagnostic = Diagnostic.builder(
                Severity.ERROR, Message.text("lexer diagnostic")).build();
        final TokenBuffer tokens = attachedDiagnosticBuffer(lexerDiagnostic);
        final ParseResult<String> immediate = consumeThenExpect(tokens, ParseOptions.defaults());
        final ParseResult<String> deferred = consumeThenExpect(tokens,
                ParseOptions.defaults().withRelexing(true));

        assertThat(deferred.diagnostics()).isEqualTo(immediate.diagnostics());
    }

    @Test
    @DisplayName("relexing interleaves an earlier parser error by token consumption")
    void interleavesEarlierParserErrorByTokenConsumption() {
        final Diagnostic lexerDiagnostic = Diagnostic.builder(
                Severity.ERROR, Message.text("lexer diagnostic")).build();
        final TokenBuffer tokens = attachedDiagnosticBuffer(lexerDiagnostic);
        final ParseResult<String> immediate = errorThenConsume(tokens, ParseOptions.defaults());
        final ParseResult<String> deferred = errorThenConsume(tokens,
                ParseOptions.defaults().withRelexing(true));

        assertAll(
                () -> assertThat(diagnosticNames(immediate)).containsExactly("lexer diagnostic", "AN0201"),
                () -> assertThat(diagnosticNames(deferred)).containsExactly("AN0201", "lexer diagnostic"));
    }

    @Test
    @DisplayName("relexFrom enforces mode, input, checkpoint, lifecycle and null preconditions")
    void validatesPreconditions() {
        final TokenBuffer buffer = tokenize("a", ORIGINAL_LEXER);
        final Parser disabled = TestParsers.parser(buffer, ParseOptions.defaults());
        final Parser nonBuffer = Parser.create(new DelegatingInput(buffer),
                ParseOptions.defaults().withRelexing(true), Diagnostics.create());
        final Parser speculative = TestParsers.parser(buffer, ParseOptions.defaults().withRelexing(true));
        final Checkpoint checkpoint = speculative.checkpoint();
        final Parser finished = TestParsers.parser(buffer, ParseOptions.defaults().withRelexing(true));
        finished.bump();
        finished.finish();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> disabled.relexFrom(BASE_MODES, ORIGINAL_LEXER))
                        .withMessageContaining("relexing is disabled"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> nonBuffer.relexFrom(BASE_MODES, ORIGINAL_LEXER))
                        .withMessageContaining("requires TokenBuffer input"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> speculative.relexFrom(BASE_MODES, ORIGINAL_LEXER))
                        .withMessage("a checkpoint is open"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> finished.relexFrom(BASE_MODES, ORIGINAL_LEXER))
                        .withMessage("parser already finished"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> disabled.relexFrom(null, ORIGINAL_LEXER)).withMessage("modes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> disabled.relexFrom(BASE_MODES, null)).withMessage("lexer"));
        checkpoint.close();
    }

    /**
     * Tokenizes one source with a stateless fixture lexer.
     *
     * @param text the complete source text
     * @param lexer the lexer callback
     * @return the resulting token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text, @NotNull final Lexer lexer) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("relex.test", text));
        return Tokenizer.tokenize(unit, ParseKind.KINDS.vocabulary(), lexer);
    }

    /**
     * Builds two identifier tokens with a diagnostic attached to the second.
     *
     * @param diagnostic the suffix diagnostic
     * @return the diagnostic-bearing token buffer
     */
    @NotNull
    private static TokenBuffer attachedDiagnosticBuffer(@NotNull final Diagnostic diagnostic) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("relex.diagnostic", "ab"));
        return TokenBuffer.builder(unit, ParseKind.KINDS.vocabulary())
                .add(kind(ParseKind.IDENT), 0, 0)
                .add(kind(ParseKind.IDENT), 1, 0)
                .diagnostic(diagnostic)
                .build(2);
    }

    /**
     * Consumes a prefix, replaces the suffix and consumes the replacement.
     *
     * @param original the original diagnostic-bearing tokens
     * @param replacement the replacement lexer
     * @param emitDiagnostics whether lexer diagnostics are submitted
     * @return the completed value parse
     */
    @NotNull
    private static ParseResult<String> relexAndConsume(@NotNull final TokenBuffer original,
                                                        @NotNull final Lexer replacement,
                                                        final boolean emitDiagnostics) {
        final ParseOptions options = ParseOptions.defaults().withRelexing(true)
                .withLexDiagnostics(emitDiagnostics);
        return Parsing.parse(original, options, Diagnostics.create(), parser -> parser, parser -> {
            parser.bump();
            parser.relexFrom(BASE_MODES, replacement);
            while (!parser.atEof()) {
                parser.bump();
            }
            return "value";
        });
    }

    /**
     * Records a parser failure before consuming the complete diagnostic-bearing input.
     *
     * @param tokens the diagnostic-bearing token buffer
     * @param options the parser settings
     * @return the completed value parse
     */
    @NotNull
    private static ParseResult<String> errorThenConsume(@NotNull final TokenBuffer tokens,
                                                         @NotNull final ParseOptions options) {
        return Parsing.parse(tokens, options, Diagnostics.create(), parser -> parser, parser -> {
            parser.error("parser error");
            while (!parser.atEof()) {
                parser.bump();
            }
            return "value";
        });
    }

    /**
     * Returns diagnostic identifiers while preserving the supplied order.
     *
     * @param result the completed parse result
     * @return code identifiers or plain messages for uncoded diagnostics
     */
    @NotNull
    private static List<String> diagnosticNames(@NotNull final ParseResult<?> result) {
        return result.diagnostics().stream().map(diagnostic -> diagnostic.code() == null
                ? diagnostic.message().toPlainString() : diagnostic.code().id()).toList();
    }

    /**
     * Consumes all input and records one parser expectation failure at EOF.
     *
     * @param tokens the diagnostic-bearing token buffer
     * @param options the parser settings
     * @return the completed value parse
     */
    @NotNull
    private static ParseResult<String> consumeThenExpect(@NotNull final TokenBuffer tokens,
                                                          @NotNull final ParseOptions options) {
        return Parsing.parse(tokens, options, Diagnostics.create(), parser -> parser, parser -> {
            while (!parser.atEof()) {
                parser.bump();
            }
            parser.expect(kind(ParseKind.R_PAREN));
            return "value";
        });
    }

    /**
     * Supplies the immutable stateless lexer mode used by relexing tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BaseMode() implements LexMode {
    }

    /**
     * Hides a token buffer's concrete type while preserving every input value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DelegatingInput implements TokenInput {

        /**
         * Concrete storage hidden from parser precondition checks.
         */
        @NotNull
        private final TokenBuffer delegate;

        /**
         * Wraps one immutable token buffer.
         *
         * @param delegate the wrapped buffer
         */
        private DelegatingInput(@NotNull final TokenBuffer delegate) {
            this.delegate = delegate;
        }

        /**
         * Returns the wrapped vocabulary.
         *
         * @return the delegate vocabulary
         */
        @NotNull
        @Override
        public Vocabulary vocabulary() {
            return this.delegate.vocabulary();
        }

        /**
         * Returns the wrapped token count.
         *
         * @return the delegate token count
         */
        @Override
        public int size() {
            return this.delegate.size();
        }

        /**
         * Returns one wrapped kind.
         *
         * @param index the raw token index
         * @return the delegate kind
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int index) {
            return this.delegate.kind(index);
        }

        /**
         * Returns one wrapped flag combination.
         *
         * @param index the raw token index
         * @return the delegate flags
         */
        @Override
        public int flags(final int index) {
            return this.delegate.flags(index);
        }

        /**
         * Returns one wrapped unit id.
         *
         * @param index the raw token index
         * @return the delegate unit id
         */
        @Override
        public int unitId(final int index) {
            return this.delegate.unitId(index);
        }

        /**
         * Returns one wrapped start offset.
         *
         * @param index the raw token index
         * @return the delegate start offset
         */
        @Override
        public int start(final int index) {
            return this.delegate.start(index);
        }

        /**
         * Returns one wrapped end offset.
         *
         * @param index the raw token index
         * @return the delegate end offset
         */
        @Override
        public int end(final int index) {
            return this.delegate.end(index);
        }

        /**
         * Returns one wrapped spelling.
         *
         * @param index the raw token index
         * @return the delegate text
         */
        @NotNull
        @Override
        public String text(final int index) {
            return this.delegate.text(index);
        }

        /**
         * Returns every wrapped diagnostic.
         *
         * @return the delegate diagnostic list
         */
        @NotNull
        @Override
        public List<Diagnostic> diagnostics() {
            return this.delegate.diagnostics();
        }
    }
}

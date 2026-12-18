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
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.parse.TestParsers.buffer;
import static de.splatgames.aether.nodes.parse.TestParsers.kind;
import static de.splatgames.aether.nodes.parse.TestParsers.piece;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed parser input-completeness classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputStatusTest {

    @Test
    @DisplayName("the frozen status set retains its documented order")
    void retainsFrozenOrder() {
        assertThat(InputStatus.values()).containsExactly(
                InputStatus.COMPLETE,
                InputStatus.INCOMPLETE,
                InputStatus.INVALID,
                InputStatus.EMPTY);
    }

    @Test
    @DisplayName("clean significant and empty inputs classify separately")
    void classifiesCleanInputs() {
        final ParseResult<String> complete = Parsing.parse(
                buffer(piece(ParseKind.IDENT, "x")), parser -> parser, parser -> {
                    parser.bump();
                    return "value";
                });
        final ParseResult<String> empty = Parsing.parse(buffer(), parser -> parser, parser -> "value");

        assertAll(
                () -> assertThat(complete.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(empty.status()).isEqualTo(InputStatus.EMPTY));
    }

    @Test
    @DisplayName("only parser errors recorded at EOF classify as incomplete")
    void classifiesParserErrorsByPosition() {
        final ParseResult<String> incomplete = Parsing.parse(
                buffer(piece(ParseKind.IDENT, "x")), parser -> parser, parser -> {
                    parser.bump();
                    parser.expect(kind(ParseKind.R_PAREN));
                    return "value";
                });
        final ParseResult<String> invalid = Parsing.parse(
                buffer(piece(ParseKind.IDENT, "x")), parser -> parser, parser -> {
                    parser.expect(kind(ParseKind.NUMBER));
                    return "value";
                });

        assertAll(
                () -> assertThat(incomplete.status()).isEqualTo(InputStatus.INCOMPLETE),
                () -> assertThat(incomplete.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0200"),
                () -> assertThat(invalid.status()).isEqualTo(InputStatus.INVALID));
    }

    @Test
    @DisplayName("a nesting overflow at EOF is invalid rather than incomplete")
    void treatsNestingOverflowAsInvalid() {
        final ParseOptions options = ParseOptions.defaults().withMaxNesting(1);
        final ParseResult<String> result = Parsing.parse(buffer(), options, Diagnostics.create(),
                parser -> parser, parser -> {
                    try (NestingScope outer = parser.nest(); NestingScope overflow = parser.nest()) {
                        assertThat(outer.overflowed()).isFalse();
                        assertThat(overflow.overflowed()).isTrue();
                    }
                    return "value";
                });

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0202"));
    }

    @Test
    @DisplayName("only an unterminated token ending at the TokenBuffer input end is incomplete")
    void classifiesLexerDiagnosticsByAttachment() {
        final Diagnostic atEndDiagnostic = error("unterminated at end");
        final TokenBuffer atEnd = diagnosticBuffer("x", atEndDiagnostic, false);
        final Diagnostic beforeEndDiagnostic = error("unterminated before end");
        final TokenBuffer beforeEnd = diagnosticBuffer("x+", beforeEndDiagnostic, true);
        final ParseResult<String> incomplete = consumeAll(atEnd);
        final ParseResult<String> invalid = consumeAll(beforeEnd);

        assertAll(
                () -> assertThat(incomplete.status()).isEqualTo(InputStatus.INCOMPLETE),
                () -> assertThat(invalid.status()).isEqualTo(InputStatus.INVALID));
    }

    @Test
    @DisplayName("a non-TokenBuffer cannot prove that a lexer diagnostic is at EOF")
    void requiresTokenBufferForLexerIncompleteStatus() {
        final Diagnostic diagnostic = error("unterminated at end");
        final TokenBuffer buffer = diagnosticBuffer("x", diagnostic, false);
        final ParseResult<String> result = Parsing.parse(new DelegatingInput(buffer), parser -> parser, parser -> {
            parser.bump();
            return "value";
        });

        assertThat(result.status()).isEqualTo(InputStatus.INVALID);
    }

    /**
     * Parses every significant token from a diagnostic-bearing fixture.
     *
     * @param tokens the token buffer
     * @return the completed parse result
     */
    @NotNull
    private static ParseResult<String> consumeAll(@NotNull final TokenBuffer tokens) {
        return Parsing.parse(tokens, parser -> parser, parser -> {
            while (!parser.atEof()) {
                parser.bump();
            }
            return "value";
        });
    }

    /**
     * Builds one unterminated token with an optional following token.
     *
     * @param text the complete source text
     * @param diagnostic the diagnostic attached to the unterminated token
     * @param following whether a plus token follows the unterminated token
     * @return a diagnostic-bearing buffer
     */
    @NotNull
    private static TokenBuffer diagnosticBuffer(@NotNull final String text,
                                                @NotNull final Diagnostic diagnostic,
                                                final boolean following) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("status.test", text));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, ParseKind.KINDS.vocabulary())
                .add(kind(ParseKind.IDENT), 0, TokenFlags.UNTERMINATED)
                .diagnostic(diagnostic);
        if (following) {
            builder.add(kind(ParseKind.PLUS), 1, 0);
        }
        return builder.build(text.length());
    }

    /**
     * Creates one locationless error diagnostic for token attachment.
     *
     * @param text the literal message
     * @return a new immutable error diagnostic
     */
    @NotNull
    private static Diagnostic error(@NotNull final String text) {
        return Diagnostic.builder(Severity.ERROR, Message.text(text)).build();
    }

    /**
     * Hides a token buffer's concrete type while preserving every input value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DelegatingInput implements TokenInput {

        /**
         * Concrete storage hidden from status classification.
         */
        @NotNull
        private final TokenBuffer delegate;

        /**
         * Wraps one immutable token buffer.
         *
         * @param delegate the buffer to expose through the interface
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
         * Returns one wrapped token kind.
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
         * Returns one wrapped token's flags.
         *
         * @param index the raw token index
         * @return the delegate flags
         */
        @Override
        public int flags(final int index) {
            return this.delegate.flags(index);
        }

        /**
         * Returns one wrapped token's unit id.
         *
         * @param index the raw token index
         * @return the delegate unit id
         */
        @Override
        public int unitId(final int index) {
            return this.delegate.unitId(index);
        }

        /**
         * Returns one wrapped token's start offset.
         *
         * @param index the raw token index
         * @return the delegate start offset
         */
        @Override
        public int start(final int index) {
            return this.delegate.start(index);
        }

        /**
         * Returns one wrapped token's end offset.
         *
         * @param index the raw token index
         * @return the delegate end offset
         */
        @Override
        public int end(final int index) {
            return this.delegate.end(index);
        }

        /**
         * Returns one wrapped token's source text.
         *
         * @param index the raw token index
         * @return the delegate token text
         */
        @NotNull
        @Override
        public String text(final int index) {
            return this.delegate.text(index);
        }

        /**
         * Returns every wrapped token diagnostic.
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

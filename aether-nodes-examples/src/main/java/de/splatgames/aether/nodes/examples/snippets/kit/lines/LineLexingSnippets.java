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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.lexing.LineLexing;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provides the compiled lossless-route example for {@link LineLexing}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LineLexingSnippets {

    /**
     * Kinds used by the lossless example lexer.
     */
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Prevents instantiation of the snippet holder.
     *
     * @throws AssertionError always
     */
    private LineLexingSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Tokenizes physical text while retaining continuation markers and terminators as trivia.
     *
     * @return the token kinds and original physical text named by the result comments
     */
    @NotNull
    public static Result lineLexingLossless() {
        // @formatter:off
        // @start region="lineLexingLossless"
        final BackslashContinuation continuation = Continuation.backslash();
        final Lexer lexer = Lexer.of(KINDS, (@NotNull final LexContext context) -> {
            if (context.atEnd()) {
                return Kind.EOF;
            }
            if (LineLexing.eatContinuation(context, continuation)) {
                return Kind.CONT;
            }
            if (LineLexing.eatTerminator(context)) {
                return Kind.NEWLINE;
            }
            final int current = context.peek();
            if (current == ' ' || current == '\t') {
                do {
                    context.advance();
                } while (context.peek() == ' ' || context.peek() == '\t');
                return Kind.WS;
            }
            context.advance();
            if (current == '=') {
                return Kind.EQ;
            }
            return Character.isLetterOrDigit(current) ? Kind.IDENT : Kind.OTHER;
        });
        final SourceUnit physical = SourceUnit.standalone(SourceText.of("app.conf", "k = a\\\n  b\n"));
        final TokenBuffer tokens = Tokenizer.tokenize(physical, KINDS.vocabulary(), lexer);
        final List<Kind> kinds = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            kinds.add(KINDS.require(tokens.kind(index)));
        }
        // kinds -> [IDENT, WS, EQ, WS, IDENT, CONT, WS, IDENT, NEWLINE, EOF]
        // tokens.unit().text() -> "k = a\\\n  b\n"
        // @end
        // @formatter:on
        return new Result(kinds, tokens.unit().text().asString());
    }

    /**
     * Values asserted by the compiled lossless-route snippet test.
     *
     * @param kinds the emitted token kinds in order
     * @param physicalText the unchanged physical source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Result(@NotNull @Unmodifiable List<Kind> kinds, @NotNull String physicalText) {

        /**
         * Validates the text and copies the kind list so the result remains immutable.
         *
         * @throws NullPointerException if a component or kind is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Result {
            kinds = List.copyOf(Objects.requireNonNull(kinds, "kinds"));
            Objects.requireNonNull(physicalText, "physicalText");
        }
    }

    /**
     * Kinds emitted by the lossless example lexer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    public enum Kind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Equals punctuation.
         */
        EQ(KindSpec.fixed("=")),

        /**
         * Continuation marker trivia.
         */
        CONT(KindSpec.trivia()),

        /**
         * Space and tab trivia.
         */
        WS(KindSpec.trivia()),

        /**
         * Physical terminator trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Other physical token.
         */
        OTHER(KindSpec.token()),

        /**
         * Required lexer error token.
         */
        ERROR(KindSpec.errorToken()),

        /**
         * Required syntax error node.
         */
        ERROR_NODE(KindSpec.errorNode()),

        /**
         * End-of-input token.
         */
        EOF(KindSpec.eof());

        /**
         * Registry metadata for the kind.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Associates a kind with its registry metadata.
         *
         * @param spec the kind metadata
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the registry metadata.
         *
         * @return the kind metadata
         */
        @Override
        @NotNull
        public KindSpec spec() {
            return this.spec;
        }
    }
}

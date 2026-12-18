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

package de.splatgames.aether.nodes.kit.lines.lexing;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Shares the small vocabulary and lexers used by line-lexing tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LexingTestSupport {

    /**
     * Registered test kinds and their vocabulary.
     */
    static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    /**
     * Vocabulary used by every test lexer.
     */
    static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Prevents instantiation of the test fixture class.
     *
     * @throws AssertionError always
     */
    private LexingTestSupport() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a standalone source unit with a stable test name.
     *
     * @param text the physical source text
     * @return the standalone unit
     */
    @NotNull
    static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.lines", text));
    }

    /**
     * Creates a lexer that recognizes continuations, terminators and one-unit fallback tokens.
     *
     * @param strategy the continuation strategy
     * @return the lexer
     */
    @NotNull
    static Lexer continuationLexer(@NotNull final BackslashContinuation strategy) {
        return Lexer.of(KINDS, (@NotNull final LexContext context) -> {
            if (context.atEnd()) {
                return TestKind.EOF;
            }
            if (LineLexing.eatContinuation(context, strategy)) {
                return TestKind.CONT;
            }
            if (LineLexing.eatTerminator(context)) {
                return TestKind.NEWLINE;
            }
            final int current = context.peek();
            if (current == ' ' || current == '\t') {
                do {
                    context.advance();
                } while (context.peek() == ' ' || context.peek() == '\t');
                return TestKind.WS;
            }
            if (Character.isLetterOrDigit(current)) {
                do {
                    context.advance();
                } while (Character.isLetterOrDigit(context.peek()));
                return TestKind.IDENT;
            }
            context.advance();
            if (current == '=') {
                return TestKind.EQ;
            }
            return TestKind.OTHER;
        });
    }

    /**
     * Converts a token buffer to its test enum constants.
     *
     * @param tokens the token buffer
     * @return the constants in token order
     */
    @NotNull
    static List<TestKind> constants(@NotNull final TokenBuffer tokens) {
        final List<TestKind> result = new ArrayList<>(tokens.size());
        for (int index = 0; index < tokens.size(); index++) {
            result.add(KINDS.require(tokens.kind(index)));
        }
        return List.copyOf(result);
    }

    /**
     * Kinds emitted by the shared test lexers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TestKind implements KindDeclaration {

        /**
         * Ordinary identifier unit.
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
         * Space or tab trivia.
         */
        WS(KindSpec.trivia()),

        /**
         * Physical line terminator trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Unclassified one-unit token.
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
         * Flat scenario-test root node.
         */
        ROOT(KindSpec.node()),

        /**
         * End-of-input token.
         */
        EOF(KindSpec.eof());

        /**
         * Declaration metadata registered for the kind.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Associates a test kind with its registry metadata.
         *
         * @param spec the kind metadata
         */
        TestKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the registry metadata for this kind.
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

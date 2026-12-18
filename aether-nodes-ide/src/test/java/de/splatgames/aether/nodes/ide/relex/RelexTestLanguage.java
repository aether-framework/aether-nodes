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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the stateful string and interpolation language shared by incremental-relex tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RelexTestLanguage {

    /**
     * Registered declarations and vocabulary.
     */
    @NotNull
    static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    /**
     * Lexer whose legal restart points are base-mode token starts.
     */
    @NotNull
    static final Lexer BASE_RESTART = new TestLexer(false);

    /**
     * Lexer that accepts every mode stack as a restart point.
     */
    @NotNull
    static final Lexer ALL_RESTART = new TestLexer(true);

    /**
     * Prevents construction of the fixture container.
     */
    private RelexTestLanguage() {
    }

    /**
     * Configures complete-unit state and lookahead recording with one table.
     *
     * @param table the mode-state table
     * @return fresh incremental lexer options
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static LexOptions options(@NotNull final ModeTable table) {
        return LexOptions.defaults().withStates(Objects.requireNonNull(table, "table")).withLookahead(true);
    }

    /**
     * Creates a fresh mode table containing the default base stack.
     *
     * @return a new bounded mode table
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static ModeTable table() {
        return ModeTable.create(LexOptions.defaults().initialModes());
    }

    /**
     * Creates a standalone test source unit.
     *
     * @param text the complete text
     * @return a fresh unit named {@code relex}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("relex", text));
    }

    /**
     * Declares token, virtual and node kinds for the test language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TestKind implements KindDeclaration {

        /**
         * ASCII identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * ASCII number token.
         */
        NUM(KindSpec.token()),

        /**
         * Addition operator.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Opening brace.
         */
        LBRACE(KindSpec.fixed("{")),

        /**
         * Closing brace.
         */
        RBRACE(KindSpec.fixed("}")),

        /**
         * Horizontal whitespace trivia.
         */
        WS(KindSpec.trivia()),

        /**
         * Newline trivia.
         */
        NL(KindSpec.trivia()),

        /**
         * Block comment.
         */
        COMMENT(KindSpec.comment()),

        /**
         * Opening string quote.
         */
        STR_START(KindSpec.token()),

        /**
         * String text.
         */
        STR_TEXT(KindSpec.token()),

        /**
         * Closing string quote.
         */
        STR_END(KindSpec.token()),

        /**
         * Interpolation introducer.
         */
        INTERP_START(KindSpec.fixed("${")),

        /**
         * Virtual indentation marker.
         */
        INDENT(KindSpec.virtual()),

        /**
         * Virtual recovery marker for an unterminated string.
         */
        STR_CLOSE(KindSpec.virtual()),

        /**
         * Error token for an unrecognized code point.
         */
        ERR(KindSpec.errorToken()),

        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),

        /**
         * Root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable properties
         */
        TestKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the declaration properties.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Marks string-literal scanning mode.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Str() implements LexMode {
    }

    /**
     * Marks interpolation scanning mode and its nested brace depth.
     *
     * @param depth the number of unmatched nested braces
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Interp(int depth) implements LexMode {
    }

    /**
     * Implements the test language without retaining source-dependent state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestLexer implements Lexer {

        /**
         * Whether every mode stack is accepted for restart.
         */
        private final boolean allRestartable;

        /**
         * Creates one restart-policy variant.
         *
         * @param allRestartable whether every stack can restart
         */
        TestLexer(final boolean allRestartable) {
            this.allRestartable = allRestartable;
        }

        /**
         * Scans one token according to the top mode frame.
         *
         * @param cx the active lexer context
         * @return the consumed token kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            Objects.requireNonNull(cx, "cx");
            if (cx.mode() instanceof Str) {
                return scanString(cx);
            }
            if (cx.mode() instanceof Interp interpolation) {
                if (cx.eat('}')) {
                    if (interpolation.depth() == 0) {
                        cx.pop();
                    } else {
                        cx.replace(new Interp(interpolation.depth() - 1));
                    }
                    return KINDS.kind(TestKind.RBRACE);
                }
                if (cx.eat('{')) {
                    cx.replace(new Interp(interpolation.depth() + 1));
                    return KINDS.kind(TestKind.LBRACE);
                }
            }
            return scanBase(cx);
        }

        /**
         * Emits one recovery marker and diagnostic when a nested mode reaches EOF.
         *
         * @param cx the completed lexer context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            Objects.requireNonNull(cx, "cx");
            if (!cx.modes().isBase()) {
                cx.emitVirtual(KINDS.kind(TestKind.STR_CLOSE));
                cx.error(LexCodes.UNTERMINATED,
                        LexCodes.UNTERMINATED.template().bind(Arg.text("construct", "string")));
            }
        }

        /**
         * Applies the selected restart policy without mutating lexer state.
         *
         * @param modes the candidate mode stack
         * @return {@code true} for all stacks in the permissive variant or only a base stack otherwise
         */
        @Override
        @Contract(pure = true)
        public boolean isRestartable(@NotNull final ModeStack modes) {
            Objects.requireNonNull(modes, "modes");
            return this.allRestartable || modes.isBase();
        }

        /**
         * Scans a quote, interpolation opener or run of string text.
         *
         * @param cx the active string-mode context
         * @return the consumed string token kind
         */
        @NotNull
        private static SyntaxKind scanString(@NotNull final LexContext cx) {
            if (cx.eat('"')) {
                cx.pop();
                return KINDS.kind(TestKind.STR_END);
            }
            if (cx.eat("${")) {
                cx.push(new Interp(0));
                return KINDS.kind(TestKind.INTERP_START);
            }
            do {
                cx.advance();
            } while (!cx.atEnd() && cx.peek() != '"' && !(cx.peek() == '$' && cx.peek(1) == '{'));
            return KINDS.kind(TestKind.STR_TEXT);
        }

        /**
         * Scans one base-language token and reports malformed comments as values.
         *
         * @param cx the active context
         * @return the consumed token kind
         */
        @NotNull
        private static SyntaxKind scanBase(@NotNull final LexContext cx) {
            if (cx.eat('"')) {
                cx.push(new Str());
                return KINDS.kind(TestKind.STR_START);
            }
            if (cx.eat('\n')) {
                if (cx.peek() == ' ') {
                    cx.emitVirtual(KINDS.kind(TestKind.INDENT));
                }
                return KINDS.kind(TestKind.NL);
            }
            if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
                cx.eatWhile(CharClass.HORIZONTAL_SPACE);
                return KINDS.kind(TestKind.WS);
            }
            if (cx.eat("/*")) {
                if (!cx.eatThrough("*/")) {
                    cx.error(LexCodes.UNTERMINATED,
                            LexCodes.UNTERMINATED.template().bind(Arg.text("construct", "comment")));
                }
                return KINDS.kind(TestKind.COMMENT);
            }
            if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
                cx.eatWhile(CharClass.ASCII_IDENT_PART);
                return KINDS.kind(TestKind.IDENT);
            }
            if (cx.eatIf(CharClass.ASCII_DIGIT)) {
                cx.eatWhile(CharClass.ASCII_DIGIT);
                return KINDS.kind(TestKind.NUM);
            }
            if (cx.eat('+')) {
                return KINDS.kind(TestKind.PLUS);
            }
            if (cx.eat('{')) {
                return KINDS.kind(TestKind.LBRACE);
            }
            if (cx.eat('}')) {
                return KINDS.kind(TestKind.RBRACE);
            }
            cx.advanceCodePoint();
            return KINDS.kind(TestKind.ERR);
        }
    }
}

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

package de.splatgames.aether.nodes.examples.mote.hello;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Implements the smallest runnable Mote expression evaluator in value mode.
 *
 * <p>The example recognizes decimal integers, addition and multiplication. It demonstrates the language facade without
 * constructing a syntax tree: a Pratt reduction returns the final {@code long} directly. Malformed text remains a
 * result with rendered diagnostics and a recovered value.
 *
 * <h2>Thread safety</h2>
 * The language, operator table and arithmetic callback are immutable and shared safely. Each evaluation owns its parser
 * and diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HelloMote {

    // @formatter:off
    // @start region="helloMoteKinds"
    /**
     * Declares the tokens and recovery nodes of the quickstart evaluator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum Kind implements KindDeclaration {
        /**
         * Decimal integer literal.
         */
        NUMBER(KindSpec.token().withDisplay("number")),
        /**
         * Addition token.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Multiplication token.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Ignored whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Token retaining malformed source text.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),
        /**
         * Binary reduction node used if tree mode is selected later.
         */
        BINARY(KindSpec.node()),
        /**
         * Required recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Enum-to-kind binding and vocabulary.
         */
        @NotNull
        static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);
        /**
         * Immutable declaration properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one quickstart kind.
         *
         * @param spec the immutable kind properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable kind specification.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="helloMoteLanguage"
    /**
     * Arithmetic precedence used by the quickstart grammar.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
            .infixLeft(1, Kind.BINARY, Kind.PLUS)
            .infixLeft(2, Kind.BINARY, Kind.STAR)
            .operandLabel("number")
            .build();

    /**
     * Reusable lexer and value-mode language configuration.
     */
    @NotNull
    static final Language HELLO = Language.builder(
                    "hello-mote",
                    Kind.KINDS,
                    RuleLexer.builder(Kind.KINDS)
                            .whitespace(CharClass.PATTERN_WHITE_SPACE, Kind.WHITESPACE)
                            .number(NumberShape.decimalInteger(), Kind.NUMBER)
                            .punctuation()
                            .build())
            .build();

    /**
     * Applies quickstart arithmetic and uses zero for a missing operand.
     */
    @NotNull
    private static final PrattValues<Long> ARITHMETIC = new PrattValues<>() {
        /**
         * Applies addition or multiplication.
         *
         * @param operator the registered operator kind
         * @param left the left value, or {@code null} after recovery
         * @param right the right value, or {@code null} after recovery
         * @return the recovered arithmetic value
         * @throws IllegalStateException if an undeclared operator reaches the callback
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            final long leftValue = left == null ? 0L : left;
            final long rightValue = right == null ? 0L : right;
            return switch (Kind.KINDS.require(operator)) {
                case PLUS -> leftValue + rightValue;
                case STAR -> leftValue * rightValue;
                default -> throw new IllegalStateException("not an infix operator: " + operator);
            };
        }
    };

    /**
     * Prevents construction of the quickstart container.
     */
    private HelloMote() {
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="helloMoteGrammar"
    /**
     * Evaluates one expression for one facade invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Grammar extends ParserBase<Kind> {
        /**
         * Creates one quickstart grammar.
         *
         * @param parser the single-use parser cursor
         */
        Grammar(@NotNull final Parser parser) {
            super(parser, Kind.KINDS);
        }

        /**
         * Evaluates one complete sum and reports a missing number.
         *
         * @return the recovered value, or {@code null} when no number began
         */
        @Nullable
        Long sum() {
            final Long result = Pratt.evaluate(this.parser(), OPERATORS, this::number, ARITHMETIC);
            if (result == null) {
                this.parser().errorExpected();
            }
            return result;
        }

        /**
         * Takes the next decimal integer for Pratt evaluation.
         *
         * @param parser the active Pratt parser
         * @return a number, or {@code null} when absent
         */
        @Nullable
        private Long number(@NotNull final Parser parser) {
            if (!this.at(Kind.NUMBER)) {
                return null;
            }
            if ((this.parser().currentFlags() & TokenFlags.MALFORMED) != 0) {
                this.bump();
                return 0L;
            }
            return this.takeLong(Kind.NUMBER);
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="helloMoteMain"
    /**
     * Evaluates one complete quickstart expression.
     *
     * @param text the source expression
     * @return the recovered value and diagnostics
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static LanguageResult<Long> evaluate(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return HELLO.parseValue(text, Grammar::new, Grammar::sum);
    }

    /**
     * Evaluates command-line fragments or {@code 1 + 2 * 3}.
     *
     * @param args optional expression fragments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        final String text = args.length == 0 ? "1 + 2 * 3" : String.join(" ", args);
        final LanguageResult<Long> result = evaluate(text);
        if (result.hasErrors()) {
            System.err.print(result.render());
            System.exit(1);
            return;
        }
        System.out.println(result.value());
    }
    // @end
    // @formatter:on
}

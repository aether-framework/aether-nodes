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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies expression kinds, tokenization, operator tables and arithmetic callbacks for combinator tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpressionFixture {

    /**
     * Stateless scanner for the expression fixture language.
     */
    @NotNull
    private static final Lexer LEXER = ExpressionFixture::scan;

    /**
     * Complete calculator operator table shared by expression tests.
     */
    @NotNull
    static final OperatorTable TABLE = OperatorTable.builder(EK.KINDS)
            .ternary(1, EK.TERNARY, EK.QUESTION, EK.COLON)
            .infixLeft(2, EK.BINARY, EK.PLUS, EK.MINUS)
            .infixLeft(3, EK.BINARY, EK.STAR, EK.SLASH)
            .infixRight(4, EK.BINARY, EK.CARET)
            .prefix(5, EK.PREFIX, EK.MINUS, EK.BANG)
            .postfix(6, EK.POSTFIX, EK.BANG)
            .build();

    /**
     * Prevents fixture construction.
     */
    private ExpressionFixture() {
    }

    /**
     * Resolves one declaration through the fixture mapping.
     *
     * @param declaration the kind declaration
     * @return the interned syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final EK declaration) {
        return EK.KINDS.kind(declaration);
    }

    /**
     * Returns the fixture vocabulary with all declared bracket pairs.
     *
     * @return the immutable vocabulary
     */
    @NotNull
    static Vocabulary vocabulary() {
        return EK.KINDS.vocabulary();
    }

    /**
     * Tokenizes complete fixture text losslessly.
     *
     * @param text the source contents
     * @return an immutable token buffer ending in EOF
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("expression.test", text));
        return Tokenizer.tokenize(unit, vocabulary(), LEXER);
    }

    /**
     * Builds the recursive calculator grammar used by value and depth tests.
     *
     * @return a fresh immutable grammar
     */
    @NotNull
    static Grammar<Long> calculator() {
        final SyntaxRef<Long> expression = Combinators.ref("expr");
        final Syntax<Long> number = Combinators.text(kind(EK.NUMBER)).map(Long::parseLong);
        final Syntax<Long> group = Combinators.token(kind(EK.LP)).then(expression)
                .followedBy(Combinators.token(kind(EK.RP)));
        expression.set(Combinators.expression(TABLE, Combinators.anyOf(number, group), new LongValues()));
        return Grammar.of(vocabulary(), expression);
    }

    /**
     * Scans one expression token.
     *
     * @param context the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext context) {
        final int current = context.peekCodePoint();
        if (CharClass.ASCII_LETTER.contains(current) || current == '_') {
            context.advance();
            while (CharClass.ASCII_LETTER.contains(context.peekCodePoint())
                    || CharClass.ASCII_DIGIT.contains(context.peekCodePoint())
                    || context.peekCodePoint() == '_') {
                context.advance();
            }
            return kind(EK.IDENT);
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            context.eatWhile(CharClass.ASCII_DIGIT);
            return kind(EK.NUMBER);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current) || current == '\n' || current == '\r') {
            context.advance();
            while (CharClass.HORIZONTAL_SPACE.contains(context.peekCodePoint())
                    || context.peekCodePoint() == '\n' || context.peekCodePoint() == '\r') {
                context.advance();
            }
            return kind(EK.WS);
        }
        context.advance();
        return switch (current) {
            case '.' -> kind(EK.DOT);
            case ',' -> kind(EK.COMMA);
            case ';' -> kind(EK.SEMI);
            case '(' -> kind(EK.LP);
            case ')' -> kind(EK.RP);
            case '[' -> kind(EK.L_BRACKET);
            case ']' -> kind(EK.R_BRACKET);
            case '{' -> kind(EK.L_BRACE);
            case '}' -> kind(EK.R_BRACE);
            case '<' -> kind(EK.LT);
            case '>' -> kind(EK.GT);
            case '+' -> kind(EK.PLUS);
            case '-' -> kind(EK.MINUS);
            case '*' -> kind(EK.STAR);
            case '/' -> kind(EK.SLASH);
            case '^' -> kind(EK.CARET);
            case '!' -> kind(EK.BANG);
            case '?' -> kind(EK.QUESTION);
            case ':' -> kind(EK.COLON);
            case '=' -> kind(EK.EQ);
            default -> kind(EK.ERR);
        };
    }

    /**
     * Declares the complete expression fixture vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum EK implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token().withDisplay("identifier")),
        /**
         * Decimal number token.
         */
        NUMBER(KindSpec.token().withDisplay("number")),
        /**
         * Dot punctuation.
         */
        DOT(KindSpec.fixed(".")),
        /**
         * Comma punctuation.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Semicolon punctuation.
         */
        SEMI(KindSpec.fixed(";")),
        /**
         * Opening parenthesis.
         */
        LP(KindSpec.fixed("(")),
        /**
         * Closing parenthesis.
         */
        RP(KindSpec.fixed(")")),
        /**
         * Opening bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),
        /**
         * Closing bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),
        /**
         * Opening brace.
         */
        L_BRACE(KindSpec.fixed("{")),
        /**
         * Closing brace.
         */
        R_BRACE(KindSpec.fixed("}")),
        /**
         * Less-than token.
         */
        LT(KindSpec.fixed("<")),
        /**
         * Greater-than token.
         */
        GT(KindSpec.fixed(">")),
        /**
         * Addition token.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Subtraction and negation token.
         */
        MINUS(KindSpec.fixed("-")),
        /**
         * Multiplication token.
         */
        STAR(KindSpec.fixed("*")),
        /**
         * Division token.
         */
        SLASH(KindSpec.fixed("/")),
        /**
         * Exponentiation token.
         */
        CARET(KindSpec.fixed("^")),
        /**
         * Prefix and postfix bang token.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Ternary question token.
         */
        QUESTION(KindSpec.fixed("?")),
        /**
         * Ternary separator token.
         */
        COLON(KindSpec.fixed(":")),
        /**
         * Assignment token.
         */
        EQ(KindSpec.fixed("=")),
        /**
         * Contextual end token.
         */
        END(KindSpec.contextual("end")),
        /**
         * Contextual get token.
         */
        GET(KindSpec.contextual("get")),
        /**
         * Whitespace trivia.
         */
        WS(KindSpec.trivia()),
        /**
         * Required error token.
         */
        ERR(KindSpec.errorToken()),
        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),
        /**
         * Complete parse root.
         */
        ROOT(KindSpec.node()),
        /**
         * Binary operator node.
         */
        BINARY(KindSpec.node()),
        /**
         * Prefix operator node.
         */
        PREFIX(KindSpec.node()),
        /**
         * Postfix operator node.
         */
        POSTFIX(KindSpec.node()),
        /**
         * Ternary operator node.
         */
        TERNARY(KindSpec.node()),
        /**
         * Index operator node.
         */
        INDEX(KindSpec.node()),
        /**
         * Literal node.
         */
        LITERAL(KindSpec.node()),
        /**
         * Call node.
         */
        CALL(KindSpec.node()),
        /**
         * List node.
         */
        LIST(KindSpec.node()),
        /**
         * Group node.
         */
        GROUP(KindSpec.node()),
        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Shared declaration mapping and vocabulary.
         */
        @NotNull
        static final EnumKinds<EK> KINDS = EnumKinds.of(EK.class);

        /**
         * Immutable kind properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration constant.
         *
         * @param spec the immutable kind properties
         */
        EK(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable properties copied at registration.
         *
         * @return the kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Supplies arithmetic values for all roles in {@link #TABLE}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class LongValues implements PrattValues<Long> {

        /**
         * Applies one arithmetic binary operator with zero for a missing operand.
         *
         * @param operator the reduced operator
         * @param left the left operand
         * @param right the right operand
         * @return the arithmetic result
         */
        @NotNull
        @Override
        public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                          @Nullable final Long right) {
            final long lhs = recover(left);
            final long rhs = recover(right);
            if (operator.id() == kind(EK.PLUS).id()) {
                return lhs + rhs;
            }
            if (operator.id() == kind(EK.MINUS).id()) {
                return lhs - rhs;
            }
            if (operator.id() == kind(EK.STAR).id()) {
                return lhs * rhs;
            }
            if (operator.id() == kind(EK.SLASH).id()) {
                return rhs == 0 ? 0L : lhs / rhs;
            }
            if (operator.id() == kind(EK.CARET).id()) {
                long result = 1;
                for (long count = 0; count < rhs; count++) {
                    result *= lhs;
                }
                return result;
            }
            if (operator.id() == kind(EK.LT).id()) {
                return lhs < rhs ? 1L : 0L;
            }
            return lhs + rhs;
        }

        /**
         * Applies arithmetic negation or logical not.
         *
         * @param operator the prefix operator
         * @param operand the right operand
         * @return the prefix result
         */
        @NotNull
        @Override
        public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            final long value = recover(operand);
            return operator.id() == kind(EK.BANG).id() ? value == 0 ? 1L : 0L : -value;
        }

        /**
         * Computes a small factorial for the postfix bang fixture.
         *
         * @param operator the postfix operator
         * @param operand the left operand
         * @return the factorial, or one for a missing operand
         */
        @NotNull
        @Override
        public Long postfix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
            final long value = recover(operand);
            long result = 1;
            for (long factor = 2; factor <= value; factor++) {
                result *= factor;
            }
            return result;
        }

        /**
         * Selects one ternary branch.
         *
         * @param condition the condition operand
         * @param whenTrue the middle operand
         * @param whenFalse the right operand
         * @return the selected operand
         */
        @NotNull
        @Override
        public Long ternary(@Nullable final Long condition, @Nullable final Long whenTrue,
                            @Nullable final Long whenFalse) {
            return recover(condition) == 0 ? recover(whenFalse) : recover(whenTrue);
        }

        /**
         * Converts a missing core operand into a deterministic recovery value.
         *
         * @param value the operand
         * @return the operand or zero
         */
        private static long recover(@Nullable final Long value) {
            return value == null ? 0L : value;
        }
    }

    /**
     * Declares a second registry for foreign-table validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum ForeignKind implements KindDeclaration {

        /**
         * Foreign operator token.
         */
        OP(KindSpec.fixed("@")),
        /**
         * Foreign required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),
        /**
         * Foreign required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Foreign operator node.
         */
        NODE(KindSpec.node()),
        /**
         * Foreign required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Independent kind mapping.
         */
        @NotNull
        static final EnumKinds<ForeignKind> KINDS = EnumKinds.of(ForeignKind.class);

        /**
         * Immutable kind properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one foreign declaration.
         *
         * @param spec the immutable kind properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable kind properties.
         *
         * @return the kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}

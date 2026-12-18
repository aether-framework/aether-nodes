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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Groups immutable typed views over Mote syntax nodes.
 *
 * <p>View descriptors construct records only for their matching node kind. Accessors remain total over recovered
 * syntax: missing children or tokens are {@code null}, while lists omit recovery nodes and direct tokens. Lists follow
 * source order and are unmodifiable. The records intentionally have no public validation constructor because the
 * example uses their descriptors as the only construction path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MoteSyntax {

    /**
     * Prevents construction of the view namespace.
     */
    private MoteSyntax() {
    }

    /**
     * Resolves one Mote declaration without colliding with {@link AstView#kind()}.
     *
     * @param kind the declaration constant
     * @return its registered syntax kind
     */
    @NotNull
    private static SyntaxKind of(@NotNull final MoteKind kind) {
        return MoteKind.KINDS.kind(kind);
    }

    // @formatter:off
    // @start region="moteViewUnions"
    /**
     * Represents the closed set of file and block items.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Item extends AstView permits Function, Let, ExprStmt, Expr {
        /**
         * Union descriptor accepting every item node.
         */
        @NotNull
        ViewType<Item> TYPE = ViewType.union(Function.TYPE, Let.TYPE, ExprStmt.TYPE, Expr.TYPE);
    }

    /**
     * Represents the closed set of expression nodes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Expr extends Item
            permits Literal, Name, Paren, Prefix, Binary, Assign, Call, Block, If, While {
        /**
         * Union descriptor accepting every expression node.
         */
        @NotNull
        ViewType<Expr> TYPE = ViewType.union(
                Literal.TYPE, Name.TYPE, Paren.TYPE, Prefix.TYPE, Binary.TYPE,
                Assign.TYPE, Call.TYPE, Block.TYPE, If.TYPE, While.TYPE);
    }
    // @end
    // @formatter:on

    /**
     * Wraps a complete Mote file root.
     *
     * @param syntax the wrapped file node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record File(@NotNull SyntaxNode syntax) implements AstView {
        /**
         * Descriptor accepting complete-file nodes.
         */
        @NotNull
        static final ViewType<File> TYPE = ViewType.of(of(MoteKind.FILE), File::new);

        /**
         * Returns direct file items in source order.
         *
         * @return a new unmodifiable list of typed items
         */
        @NotNull
        public @Unmodifiable List<Item> items() {
            return this.children(Item.TYPE);
        }

        /**
         * Returns direct top-level function declarations in source order.
         *
         * @return a new unmodifiable list of functions
         */
        @NotNull
        public @Unmodifiable List<Function> functions() {
            return this.children(Function.TYPE);
        }
    }

    // @formatter:off
    // @start region="moteViewFunction"
    /**
     * Wraps a function declaration.
     *
     * @param syntax the wrapped function node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Function(@NotNull SyntaxNode syntax) implements Item {
        /**
         * Descriptor accepting function-declaration nodes.
         */
        @NotNull
        static final ViewType<Function> TYPE = ViewType.of(of(MoteKind.FUNCTION), Function::new);

        /**
         * Returns the declared function name.
         *
         * @return the identifier token, or {@code null} when malformed input omitted it
         */
        @Nullable
        public SyntaxToken name() {
            return this.token(of(MoteKind.IDENT));
        }

        /**
         * Returns declared parameters in source order.
         *
         * @return a new unmodifiable list of parameters
         */
        @NotNull
        public @Unmodifiable List<Param> params() {
            return this.children(Param.TYPE);
        }

        /**
         * Returns the function body.
         *
         * @return the body, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Block body() {
            return this.child(Block.TYPE);
        }
    }
    // @end
    // @formatter:on

    /**
     * Wraps a function parameter.
     *
     * @param syntax the wrapped parameter node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Param(@NotNull SyntaxNode syntax) implements AstView {
        /**
         * Descriptor accepting parameter nodes.
         */
        @NotNull
        static final ViewType<Param> TYPE = ViewType.of(of(MoteKind.PARAM), Param::new);

        /**
         * Returns the parameter name.
         *
         * @return the identifier token, or {@code null} when malformed input omitted it
         */
        @Nullable
        public SyntaxToken name() {
            return this.token(of(MoteKind.IDENT));
        }
    }

    /**
     * Wraps an immutable or mutable binding statement.
     *
     * @param syntax the wrapped binding node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Let(@NotNull SyntaxNode syntax) implements Item {
        /**
         * Descriptor accepting binding-statement nodes.
         */
        @NotNull
        static final ViewType<Let> TYPE = ViewType.of(of(MoteKind.LET_STMT), Let::new);

        /**
         * Reports whether the declaration uses {@code var}.
         *
         * @return {@code true} for a mutable binding
         */
        public boolean mutable() {
            return this.token(of(MoteKind.VAR)) != null;
        }

        /**
         * Returns the bound name.
         *
         * @return the identifier token, or {@code null} when malformed input omitted it
         */
        @Nullable
        public SyntaxToken name() {
            return this.token(of(MoteKind.IDENT));
        }

        /**
         * Returns the initializer expression.
         *
         * @return the expression, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Expr value() {
            return this.child(Expr.TYPE);
        }
    }

    /**
     * Wraps a semicolon-terminated expression statement.
     *
     * @param syntax the wrapped statement node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ExprStmt(@NotNull SyntaxNode syntax) implements Item {
        /**
         * Descriptor accepting expression-statement nodes.
         */
        @NotNull
        static final ViewType<ExprStmt> TYPE = ViewType.of(of(MoteKind.EXPR_STMT), ExprStmt::new);

        /**
         * Returns the statement expression.
         *
         * @return the expression, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Expr expression() {
            return this.child(Expr.TYPE);
        }
    }

    /**
     * Wraps an integer, Boolean or string literal.
     *
     * @param syntax the wrapped literal node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Literal(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting literal-expression nodes.
         */
        @NotNull
        static final ViewType<Literal> TYPE = ViewType.of(of(MoteKind.LITERAL), Literal::new);

        /**
         * Returns the literal token.
         *
         * @return the first token, or {@code null} for a tokenless recovered node
         */
        @Nullable
        public SyntaxToken token() {
            return this.syntax.firstToken();
        }
    }

    /**
     * Wraps a name expression.
     *
     * @param syntax the wrapped name node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Name(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting name-expression nodes.
         */
        @NotNull
        static final ViewType<Name> TYPE = ViewType.of(of(MoteKind.NAME), Name::new);

        /**
         * Returns the identifier spelling, or the empty string after recovery.
         *
         * @return the identifier spelling
         */
        @NotNull
        public String name() {
            return this.tokenText(of(MoteKind.IDENT));
        }
    }

    /**
     * Wraps a parenthesized expression.
     *
     * @param syntax the wrapped parenthesized node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Paren(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting parenthesized-expression nodes.
         */
        @NotNull
        static final ViewType<Paren> TYPE = ViewType.of(of(MoteKind.PAREN), Paren::new);

        /**
         * Returns the enclosed expression.
         *
         * @return the expression, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Expr inner() {
            return this.child(Expr.TYPE);
        }
    }

    /**
     * Wraps a prefix expression.
     *
     * @param syntax the wrapped prefix node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Prefix(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting prefix-expression nodes.
         */
        @NotNull
        static final ViewType<Prefix> TYPE = ViewType.of(of(MoteKind.PREFIX), Prefix::new);

        /**
         * Returns the prefix operator.
         *
         * @return the first token, or {@code null} for a tokenless recovered node
         */
        @Nullable
        public SyntaxToken operator() {
            return this.syntax.firstToken();
        }

        /**
         * Returns the operand expression.
         *
         * @return the operand, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Expr operand() {
            return this.child(Expr.TYPE);
        }
    }

    // @formatter:off
    // @start region="moteViewBinary"
    /**
     * Wraps a binary expression.
     *
     * @param syntax the wrapped binary node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Binary(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting binary-expression nodes.
         */
        @NotNull
        static final ViewType<Binary> TYPE = ViewType.of(of(MoteKind.BINARY), Binary::new);

        /**
         * Returns the left operand.
         *
         * @return the left operand, or {@code null} when omitted
         */
        @Nullable
        public Expr left() {
            return this.nthChild(Expr.TYPE, 0);
        }

        /**
         * Returns the operator token.
         *
         * @return the operator token, or {@code null} when omitted
         */
        @Nullable
        public SyntaxToken operator() {
            return this.token(MoteParser.OPERATORS.operatorTokens());
        }

        /**
         * Returns the right operand.
         *
         * @return the right operand, or {@code null} when omitted
         */
        @Nullable
        public Expr right() {
            return this.nthChild(Expr.TYPE, 1);
        }
    }
    // @end
    // @formatter:on

    /**
     * Wraps an assignment expression.
     *
     * @param syntax the wrapped assignment node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Assign(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting assignment-expression nodes.
         */
        @NotNull
        static final ViewType<Assign> TYPE = ViewType.of(of(MoteKind.ASSIGN), Assign::new);

        /**
         * Returns the assignment target.
         *
         * @return the target, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Expr target() {
            return this.nthChild(Expr.TYPE, 0);
        }

        /**
         * Returns the assigned value.
         *
         * @return the value, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Expr value() {
            return this.nthChild(Expr.TYPE, 1);
        }
    }

    // @formatter:off
    // @start region="moteViewCall"
    /**
     * Wraps a function call.
     *
     * @param syntax the wrapped call node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Call(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting call-expression nodes.
         */
        @NotNull
        static final ViewType<Call> TYPE = ViewType.of(of(MoteKind.CALL), Call::new);

        /**
         * Returns the callee expression.
         *
         * @return the callee expression, or {@code null} when omitted
         */
        @Nullable
        public Expr callee() {
            return this.nthChild(Expr.TYPE, 0);
        }

        /**
         * Returns the argument expressions in source order.
         *
         * @return a new unmodifiable list of argument expressions
         */
        @NotNull
        public @Unmodifiable List<Expr> arguments() {
            final List<Expr> expressions = this.children(Expr.TYPE);
            return expressions.isEmpty()
                    ? List.of()
                    : List.copyOf(expressions.subList(1, expressions.size()));
        }
    }
    // @end
    // @formatter:on

    /**
     * Wraps a braced block expression.
     *
     * @param syntax the wrapped block node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Block(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting block-expression nodes.
         */
        @NotNull
        static final ViewType<Block> TYPE = ViewType.of(of(MoteKind.BLOCK), Block::new);

        /**
         * Returns direct block items in source order.
         *
         * @return a new unmodifiable list of typed items
         */
        @NotNull
        public @Unmodifiable List<Item> items() {
            return this.children(Item.TYPE);
        }
    }

    /**
     * Wraps a conditional expression.
     *
     * @param syntax the wrapped conditional node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record If(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting conditional-expression nodes.
         */
        @NotNull
        static final ViewType<If> TYPE = ViewType.of(of(MoteKind.IF_EXPR), If::new);

        /**
         * Returns the condition expression.
         *
         * @return the condition, or {@code null} when omitted
         */
        @Nullable
        public Expr condition() {
            return this.nthChild(Expr.TYPE, 0);
        }

        /**
         * Returns the branch selected by a true condition.
         *
         * @return the true branch, or {@code null} when omitted
         */
        @Nullable
        public Expr thenBranch() {
            return this.nthChild(Expr.TYPE, 1);
        }

        /**
         * Returns the branch selected by a false condition.
         *
         * @return the false branch, or {@code null} when absent
         */
        @Nullable
        public Expr elseBranch() {
            return this.nthChild(Expr.TYPE, 2);
        }
    }

    /**
     * Wraps a while-loop expression.
     *
     * @param syntax the wrapped loop node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record While(@NotNull SyntaxNode syntax) implements Expr {
        /**
         * Descriptor accepting loop-expression nodes.
         */
        @NotNull
        static final ViewType<While> TYPE = ViewType.of(of(MoteKind.WHILE_EXPR), While::new);

        /**
         * Returns the loop condition.
         *
         * @return the loop condition, or {@code null} when omitted
         */
        @Nullable
        public Expr condition() {
            return this.nthChild(Expr.TYPE, 0);
        }

        /**
         * Returns the loop body after the condition, including when the condition is a block.
         *
         * @return the loop body, or {@code null} when omitted or recovered with another expression kind
         */
        @Nullable
        public Block body() {
            return this.nthChild(Expr.TYPE, 1) instanceof final Block block ? block : null;
        }
    }
}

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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Stores one validated operator registration in its parsing-ready form.
 *
 * <p>Binding powers and glued-token tails are precomputed once when a table is built. Arrays remain private to the
 * grammar package and are never mutated after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Operator {

    /**
     * Distinguishes the reduction performed by the Pratt driver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Role {

        /**
         * Combines a left and right operand.
         */
        INFIX,

        /**
         * Wraps the already parsed left operand.
         */
        POSTFIX,

        /**
         * Wraps a left operand and a delimited inner grammar.
         */
        DELIMITED,

        /**
         * Combines a condition, middle operand and right operand.
         */
        TERNARY,

        /**
         * Wraps the operand parsed to its right.
         */
        PREFIX
    }

    /**
     * Reduction category selected by the driver.
     */
    @NotNull
    final Role role;

    /**
     * Recorded operator token, or the synthetic glued kind.
     */
    @NotNull
    final SyntaxKind operator;

    /**
     * Node kind completed for tree-mode reductions.
     */
    @NotNull
    final SyntaxKind node;

    /**
     * User-facing precedence level.
     */
    final int level;

    /**
     * Left binding power, or zero for prefix operators.
     */
    final int lbp;

    /**
     * Right binding power, or zero for postfix operators.
     */
    final int rbp;

    /**
     * Whether another matching left reduction forms an invalid chain.
     */
    final boolean nonAssociative;

    /**
     * Closing token for a delimited postfix, otherwise {@code null}.
     */
    @Nullable
    final SyntaxKind close;

    /**
     * Inner grammar for a delimited postfix, otherwise {@code null}.
     */
    @Nullable
    final Rule inner;

    /**
     * Separator token for a ternary operator, otherwise {@code null}.
     */
    @Nullable
    final SyntaxKind colon;

    /**
     * First raw component of a glued operator, otherwise {@code null}.
     */
    @Nullable
    final SyntaxKind gluedFirst;

    /**
     * Remaining raw components of a glued operator, otherwise {@code null}.
     */
    @Nullable
    final SyntaxKind[] gluedRest;

    /**
     * Number of raw glued components, or zero for an ordinary token.
     */
    final int gluedCount;

    /**
     * Creates one immutable parsing-ready operator.
     *
     * @param role the reduction category
     * @param operator the ordinary or synthetic operator token
     * @param node the completed tree node kind
     * @param level the precedence level
     * @param lbp the left binding power, or zero when unused
     * @param rbp the right binding power, or zero when unused
     * @param nonAssociative whether a matching unparenthesized chain is invalid
     * @param close the optional closing delimiter
     * @param inner the optional inner grammar
     * @param colon the optional ternary separator
     * @param gluedFirst the optional first raw glued component
     * @param gluedRest the optional precomputed glued tail
     * @param gluedCount the raw glued arity, or zero
     */
    Operator(@NotNull final Role role, @NotNull final SyntaxKind operator, @NotNull final SyntaxKind node,
             final int level, final int lbp, final int rbp, final boolean nonAssociative,
             @Nullable final SyntaxKind close, @Nullable final Rule inner, @Nullable final SyntaxKind colon,
             @Nullable final SyntaxKind gluedFirst, @Nullable final SyntaxKind[] gluedRest, final int gluedCount) {
        this.role = role;
        this.operator = operator;
        this.node = node;
        this.level = level;
        this.lbp = lbp;
        this.rbp = rbp;
        this.nonAssociative = nonAssociative;
        this.close = close;
        this.inner = inner;
        this.colon = colon;
        this.gluedFirst = gluedFirst;
        this.gluedRest = gluedRest;
        this.gluedCount = gluedCount;
    }

    /**
     * Returns a bounded role, spelling, level and binding-power summary.
     *
     * @return a single-line summary that never enumerates operands or table contents
     */
    @NotNull
    @Override
    public String toString() {
        return "Operator[" + this.role + " " + this.operator.display() + " level=" + this.level
                + " lbp=" + this.lbp + " rbp=" + this.rbp + "]";
    }
}

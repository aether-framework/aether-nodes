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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.tree.NodeMap;
import de.splatgames.aether.nodes.tree.RecordTrees;
import de.splatgames.aether.nodes.tree.Strategy;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.Objects;

/**
 * Supplies complete record-tree and rewriting examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RecordTreeSnippets {

    // @formatter:off
    // @start region="recordTreesSetup"
    /**
     * Shared adapter used by every record-expression snippet.
     */
    private static final RecordTrees<Expr> TREES = RecordTrees.of(Expr.class, MethodHandles.lookup());

    /**
     * Evaluates one expression through the generic iterative fold.
     *
     * @return {@code 7}
     */
    public static long recordTreesSetup() {
        final Expr expression = new Add(new Num(3), new Mul(new Num(2), new Num(2)));
        return TREES.traversal().fold(expression, (node, children) -> {
            if (node instanceof Num number) {
                return number.value();
            }
            if (node instanceof Add) {
                return children.get(0) + children.get(1);
            }
            if (node instanceof Mul) {
                return children.get(0) * children.get(1);
            }
            return -children.getFirst();
        });
    }
    // @end
    // @formatter:on

    /**
     * Prevents construction of the snippet container.
     */
    private RecordTreeSnippets() {
    }

    /**
     * Dumps one expression in the stable indented format.
     *
     * @return the literal four-line dump
     */
    @NotNull
    public static String recordTreesDump() {
        // @formatter:off
        // @start region="recordTreesDump"
        final Expr expression = new Add(new Num(1), new Neg(new Num(2)));
        final String dump = TREES.dump(expression);
        return dump;
        // @end
        // @formatter:on
    }

    /**
     * Configures multiple lookups and one explicit record leaf type.
     *
     * @return the configured adapter
     */
    @NotNull
    public static RecordTrees<Expr> recordTreesBuilder() {
        // @formatter:off
        // @start region="recordTreesBuilder"
        final RecordTrees<Expr> trees = RecordTrees.builder(Expr.class)
                .lookup(MethodHandles.publicLookup())
                .lookup(MethodHandles.lookup())
                .leafType(Span.class)
                .build();
        return trees;
        // @end
        // @formatter:on
    }

    /**
     * Removes one shared record occurrence.
     *
     * @return {@code true} when sharing existed before and not afterwards
     */
    public static boolean recordTreesUnshare() {
        // @formatter:off
        // @start region="recordTreesUnshare"
        final Expr shared = new Num(1);
        final Expr expression = new Add(shared, shared);
        final Expr unshared = TREES.unshare(expression);
        return TREES.traversal().firstShared(expression) != null
                && TREES.traversal().firstShared(unshared) == null;
        // @end
        // @formatter:on
    }

    /**
     * Combines typed rules into one constant-folding strategy.
     *
     * @return {@code Num(7)}
     */
    @NotNull
    public static Expr strategyRules() {
        // @formatter:off
        // @start region="strategyRules"
        final Strategy<Expr> fold = Strategy.<Expr, Add>rule(Add.class, add -> {
            if (add.left() instanceof Num left && add.right() instanceof Num right) {
                return new Num(left.value() + right.value());
            }
            return null;
        }).orElse(Strategy.rule(Mul.class, multiply -> {
            if (multiply.left() instanceof Num left && multiply.right() instanceof Num right) {
                return new Num(left.value() * right.value());
            }
            return null;
        }));
        return fold.apply(new Add(new Num(3), new Num(4)));
        // @end
        // @formatter:on
    }

    /**
     * Shows identity preservation and changed-result origin recording.
     *
     * @return {@code true} when both contracts hold
     */
    @SuppressWarnings("ReferenceEquality")
    public static boolean rewriterBottomUp() {
        final Expr expression = new Add(new Num(1), new Num(2));
        final Strategy<Expr> fold = Strategy.rule(
                Add.class, add -> new Num(((Num) add.left()).value() + ((Num) add.right()).value()));
        // @formatter:off
        // @start region="rewriterBottomUp"
        final Expr unchanged = TREES.rewriter().bottomUp(expression, Strategy.fail());
        final NodeMap<Expr, Expr> origins = NodeMap.create();
        final Expr rewritten = TREES.rewriter().withOrigins(origins).bottomUp(expression, fold);
        return unchanged == expression && origins.get(rewritten) == expression;
        // @end
        // @formatter:on
    }

    /**
     * Repeats double-negation elimination to a normal form under an explicit cap.
     *
     * @return {@code Num(5)}
     */
    @NotNull
    public static Expr rewriterInnermost() {
        // @formatter:off
        // @start region="rewriterInnermost"
        final Strategy<Expr> eliminateDoubleNegation = Strategy.rule(Neg.class, outer -> {
            if (outer.operand() instanceof Neg inner) {
                return inner.operand();
            }
            return null;
        });
        final Expr expression = new Neg(new Neg(new Neg(new Neg(new Num(5)))));
        return TREES.rewriter()
                .withMaxApplications(100)
                .innermost(expression, eliminateDoubleNegation);
        // @end
        // @formatter:on
    }

    /**
     * Common expression node marker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Expr permits Num, Neg, Add, Mul {
    }

    /**
     * Stores a numeric expression.
     *
     * @param value the numeric value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Num(long value) implements Expr {
    }

    /**
     * Stores a unary negation.
     *
     * @param operand the operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Neg(@NotNull Expr operand) implements Expr {

        /**
         * Rejects a null operand.
         *
         * @throws NullPointerException if {@code operand} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Neg {
            Objects.requireNonNull(operand, "operand");
        }
    }

    /**
     * Stores an addition.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Add(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Add {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Stores a multiplication.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Mul(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Mul {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Represents unrelated source metadata configured as a record leaf.
     *
     * @param start the source offset
     * @param end the exclusive source end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Span(int start, int end) {
    }
}

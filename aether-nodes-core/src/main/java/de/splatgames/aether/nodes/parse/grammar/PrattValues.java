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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Computes values for operator reductions performed by {@link Pratt#evaluate}.
 *
 * <h2>Contract</h2>
 * {@link #infix(SyntaxKind, Object, Object)} is the only abstract callback, so an infix-only evaluator is a lambda.
 * Missing operands are represented by {@code null} after the parser has reported their syntax error; implementations
 * must accept those values and return a non-null recovery value. Operator arguments are the exact kinds declared in the
 * table, including the synthetic kind of a glued operator and the opening kind of a delimited postfix.
 *
 * <p>The prefix, postfix and ternary defaults throw {@link IllegalStateException}. Such a failure means that an
 * operator table declares a role for which the evaluator has no callback; it is API misuse rather than malformed input.
 * The delimited default delegates to {@link #postfix(SyntaxKind, Object)}, so its default failure names the opening
 * token as a postfix operator.
 *
 * <h2>Usage</h2>
 * An infix-only evaluator can remain local to its call site.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=prattEvaluate :
 * final Pratt.ValueAtom<Long> atom = parser -> {
 *     if (!parser.at(kind(PrattKind.NUMBER))) {
 *         return null;
 *     }
 *     final long value = Long.parseLong(parser.currentText());
 *     parser.bump();
 *     return value;
 * };
 * final PrattValues<Long> values = (operator, left, right) ->
 *         operator.id() == kind(PrattKind.PLUS).id()
 *                 ? value(left) + value(right) : value(left) * value(right);
 * final ParseResult<Long> result = Parsing.parse(
 *         tokens, parser -> parser,
 *         parser -> Pratt.evaluate(parser, table, atom, values));
 * return Objects.requireNonNull(result.value());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The driver invokes callbacks on the parser's thread. An implementation shared by concurrent parses must make its own
 * captured mutable state thread-safe.
 *
 * @param <V> the non-null recovery-capable value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pratt#evaluate(de.splatgames.aether.nodes.parse.Parser, OperatorTable, Pratt.ValueAtom, PrattValues)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface PrattValues<V> {

    /**
     * Combines the operands of an infix operator.
     *
     * @param operator the ordinary or synthetic operator kind declared by the table
     * @param left the left value, or {@code null} when it was missing
     * @param right the right value, or {@code null} when it was missing
     * @return a non-null value used by later reductions
     */
    @NotNull
    V infix(@NotNull final SyntaxKind operator, @Nullable final V left, @Nullable final V right);

    /**
     * Computes a prefix reduction or rejects an evaluator that omitted the required callback.
     *
     * @param operator the prefix token kind declared by the table
     * @param operand the operand value, or {@code null} when it was missing
     * @return a non-null value used by later reductions
     * @throws NullPointerException if {@code operator} is {@code null}
     * @throws IllegalStateException always unless an implementation overrides the method
     */
    @NotNull
    default V prefix(@NotNull final SyntaxKind operator, @Nullable final V operand) {
        Objects.requireNonNull(operator, "operator");
        throw new IllegalStateException("no prefix operator " + operator.display() + " declared");
    }

    /**
     * Computes a postfix reduction or rejects an evaluator that omitted the required callback.
     *
     * @param operator the postfix token kind declared by the table
     * @param operand the operand value, or {@code null} when it was missing
     * @return a non-null value used by later reductions
     * @throws NullPointerException if {@code operator} is {@code null}
     * @throws IllegalStateException always unless an implementation overrides the method
     */
    @NotNull
    default V postfix(@NotNull final SyntaxKind operator, @Nullable final V operand) {
        Objects.requireNonNull(operator, "operator");
        throw new IllegalStateException("no postfix operator " + operator.display() + " declared");
    }

    /**
     * Computes a delimited postfix reduction by forwarding to {@link #postfix(SyntaxKind, Object)}.
     *
     * @param open the opening delimiter kind declared by the table
     * @param operand the left value, or {@code null} when it was missing
     * @return the non-null result of {@code postfix(open, operand)}
     * @throws NullPointerException if {@code open} is {@code null}
     * @throws IllegalStateException if the delegated postfix callback is not overridden
     */
    @NotNull
    default V delimited(@NotNull final SyntaxKind open, @Nullable final V operand) {
        Objects.requireNonNull(open, "open");
        return this.postfix(open, operand);
    }

    /**
     * Computes a ternary reduction or rejects an evaluator that omitted the required callback.
     *
     * @param condition the condition value, or {@code null} when it was missing
     * @param whenTrue the middle value, or {@code null} when it was missing
     * @param whenFalse the right value, or {@code null} when it was missing
     * @return a non-null value used by later reductions
     * @throws IllegalStateException always unless an implementation overrides the method
     */
    @NotNull
    default V ternary(@Nullable final V condition, @Nullable final V whenTrue, @Nullable final V whenFalse) {
        throw new IllegalStateException("no ternary operator declared");
    }
}

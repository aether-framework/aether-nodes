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

package de.splatgames.aether.nodes.tree;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * Represents a partial, side-effect-free transformation of one tree node.
 *
 * <h2>Contract</h2>
 * {@link #apply(Object)} returns a replacement node when the strategy applies and {@code null} when it does not.
 * Returning the input instance is a successful application that leaves the node unchanged. Implementations reject a
 * {@code null} input. Strategies are expected to be pure because a {@link Rewriter}, particularly
 * {@link Rewriter#innermost(Object, Strategy)}, may apply one more than once at a position.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=strategyRules :
 * final Strategy<Expr> fold = Strategy.<Expr, Add>rule(Add.class, add -> {
 *     if (add.left() instanceof Num left && add.right() instanceof Num right) {
 *         return new Num(left.value() + right.value());
 *     }
 *     return null;
 * }).orElse(Strategy.rule(Mul.class, multiply -> {
 *     if (multiply.left() instanceof Num left && multiply.right() instanceof Num right) {
 *         return new Num(left.value() * right.value());
 *     }
 *     return null;
 * }));
 * return fold.apply(new Add(new Num(3), new Num(4)));
 * }
 * <!-- @formatter:on -->
 *
 * <p>Combinators preserve partiality: {@link #orElse(Strategy)} tries a fallback only after failure,
 * {@link #andThen(Strategy)} requires both stages to succeed, and {@link #attempt()} turns failure into identity.
 * Factory and combinator results are immutable and thread-safe when their captured function or strategies are.
 *
 * @param <N> the node type transformed by the strategy
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Rewriter
 */
@FunctionalInterface
public interface Strategy<N> {

    /**
     * Attempts to transform one non-null node.
     *
     * @param node the node at the current rewrite position
     * @return the replacement, the same instance for an unchanged success, or {@code null} for failure
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @Nullable
    N apply(@NotNull final N node);

    /**
     * Returns a strategy that tries another strategy only when the receiver fails.
     *
     * <p>The returned strategy rejects a null input before invoking either operand. Exceptions from an operand
     * propagate unchanged.
     *
     * @param other the fallback strategy
     * @return a new left-biased strategy
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    default Strategy<N> orElse(@NotNull final Strategy<N> other) {
        Objects.requireNonNull(other, "other");
        return node -> {
            Objects.requireNonNull(node, "node");
            final N result = apply(node);
            return result == null ? other.apply(node) : result;
        };
    }

    /**
     * Returns a strategy that passes a successful result to a second strategy.
     *
     * <p>A failure from either operand is the combined result. The returned strategy rejects a null input before
     * invoking either operand. Exceptions from an operand propagate unchanged.
     *
     * @param next the strategy applied after a successful receiver
     * @return a new sequential strategy
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    default Strategy<N> andThen(@NotNull final Strategy<N> next) {
        Objects.requireNonNull(next, "next");
        return node -> {
            Objects.requireNonNull(node, "node");
            final N result = apply(node);
            return result == null ? null : next.apply(result);
        };
    }

    /**
     * Returns a strategy that converts failure into an unchanged success.
     *
     * <p>The returned strategy never fails and rejects a null input before invoking the receiver.
     *
     * @return a new total strategy
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    default Strategy<N> attempt() {
        return node -> {
            Objects.requireNonNull(node, "node");
            final N result = apply(node);
            return result == null ? node : result;
        };
    }

    /**
     * Returns a strategy that always succeeds with its input instance.
     *
     * @param <N> the inferred node type
     * @return an identity strategy that rejects a null input
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    static <N> Strategy<N> identity() {
        return node -> Objects.requireNonNull(node, "node");
    }

    /**
     * Returns a strategy that always fails for a non-null input.
     *
     * @param <N> the inferred node type
     * @return a failing strategy that rejects a null input
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    static <N> Strategy<N> fail() {
        return node -> {
            Objects.requireNonNull(node, "node");
            return null;
        };
    }

    /**
     * Creates a typed rule that invokes a function only for instances of one node subtype.
     *
     * <p>A type mismatch fails without invoking the function. A matching function may return {@code null} to decline
     * the node or the same instance to report an unchanged success. The returned strategy rejects a null input.
     *
     * @param <N> the common node type
     * @param <T> the matched node subtype
     * @param type the runtime subtype matched by the rule
     * @param function the transformation invoked for matching nodes
     * @return a new typed partial strategy
     * @throws NullPointerException if {@code type} or {@code function} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    static <N, T extends N> Strategy<N> rule(@NotNull final Class<T> type,
            @NotNull final Function<? super T, ? extends @Nullable N> function) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(function, "function");
        return node -> {
            Objects.requireNonNull(node, "node");
            return type.isInstance(node) ? function.apply(type.cast(node)) : null;
        };
    }
}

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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Describes typed syntax that consumes at least one significant token whenever it succeeds.
 *
 * <h2>Usage</h2>
 * The consuming guarantee is carried by the Java type. It permits repetition without a run-time zero-progress loop and
 * survives sequencing when either operand is consuming.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=combinatorTyping :
 * final Syntax<String> qualified = IDENT.then(
 *         DOT.then(IDENT).many(),
 *         (head, tail) -> head + String.join("", tail));
 * return qualified;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * {@link #many()}, {@link #atLeastOnce()}, {@link #separatedBy(Syntax)} and
 * {@link #separatedByAllowTrailing(Syntax)} exist only on consuming syntax.
 * {@code optional.many()} therefore does not compile. A sequence of two optional operands remains
 * {@link OptionalSyntax}, so assigning it to {@code Syntax} does not compile either.
 *
 * <p>Repetition results retain input order and are unmodifiable. Successful element values may be {@code null}; lists
 * preserve those values. Every transformation returns a new immutable facade, and user functions are invoked only by a
 * parse after their complete input has matched.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Stored user functions run on the thread performing a parse and must be safe
 * for the way the resulting grammar is shared.
 *
 * @param <T> the value produced by a successful consuming match
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OptionalSyntax
 * @see Grammar
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public abstract class Syntax<T> extends OptionalSyntax<T> {

    /**
     * Creates a package-owned consuming syntax facade.
     *
     * @param node the immutable non-nullable grammar graph node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    Syntax(@NotNull final Node node) {
        super(node);
    }

    /**
     * Runs {@code next} after this consuming syntax and produces the next value.
     *
     * <p>The result consumes on every success because this receiver has that guarantee. A mismatch in either operand
     * makes the composite value absent while the second operand still runs for resilient diagnostics.
     *
     * @param <U> the next value type
     * @param next the syntax run second
     * @return a new consuming sequence
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public <U> Syntax<U> then(@NotNull final OptionalSyntax<U> next) {
        Objects.requireNonNull(next, "next");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.RIGHT, null));
    }

    /**
     * Runs consuming {@code next} after this syntax and produces the next value.
     *
     * <p>A mismatch in either operand makes the composite value absent while the second operand still runs for
     * resilient diagnostics.
     *
     * @param <U> the next value type
     * @param next the consuming syntax run second
     * @return a new consuming sequence
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public <U> Syntax<U> then(@NotNull final Syntax<U> next) {
        Objects.requireNonNull(next, "next");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.RIGHT, null));
    }

    /**
     * Runs {@code next} after this consuming syntax and combines both successful values.
     *
     * <p>The combiner is called only when both operands match and may return {@code null}.
     *
     * @param <U> the next value type
     * @param <R> the combined value type
     * @param next the syntax run second
     * @param combine the function applied to both successful values
     * @return a new consuming combined sequence
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    @Override
    public <U, R> Syntax<R> then(@NotNull final OptionalSyntax<U> next,
                                  @NotNull final BiFunction<? super T, ? super U, ? extends R> combine) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(combine, "combine");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.COMBINE,
                eraseBiFunction(combine)));
    }

    /**
     * Runs consuming {@code next} after this syntax and combines both successful values.
     *
     * <p>The combiner is called only when both operands match and may return {@code null}.
     *
     * @param <U> the next value type
     * @param <R> the combined value type
     * @param next the consuming syntax run second
     * @param combine the function applied to both successful values
     * @return a new consuming combined sequence
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    @Override
    public <U, R> Syntax<R> then(@NotNull final Syntax<U> next,
                                  @NotNull final BiFunction<? super T, ? super U, ? extends R> combine) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(combine, "combine");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.COMBINE,
                eraseBiFunction(combine)));
    }

    /**
     * Runs {@code next} after this consuming syntax and preserves this syntax's value.
     *
     * <p>A mismatch in either operand makes the composite value absent.
     *
     * @param next the syntax run second; its value is discarded
     * @return a new consuming sequence producing this syntax's value
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public Syntax<T> followedBy(@NotNull final OptionalSyntax<?> next) {
        Objects.requireNonNull(next, "next");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.LEFT, null));
    }

    /**
     * Runs consuming {@code next} after this syntax and preserves this syntax's value.
     *
     * <p>A mismatch in either operand makes the composite value absent.
     *
     * @param next the consuming syntax run second; its value is discarded
     * @return a new consuming sequence producing this syntax's value
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public Syntax<T> followedBy(@NotNull final Syntax<?> next) {
        Objects.requireNonNull(next, "next");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.LEFT, null));
    }

    /**
     * Maps each successful value while preserving the consuming guarantee.
     *
     * <p>The mapper is not called after a mismatch and may return {@code null}.
     *
     * @param <R> the mapped value type
     * @param mapper the function applied to a successful value
     * @return a new consuming mapped syntax
     * @throws NullPointerException if {@code mapper} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public <R> Syntax<R> map(@NotNull final Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new SyntaxForm<>(new Node.MapNode(this.node, eraseFunction(mapper)));
    }

    /**
     * Wraps the events produced by this syntax in {@code kind}.
     *
     * <p>An absent zero-width match abandons the marker. A successful consuming match completes the node. Registry
     * compatibility is checked when the grammar is created.
     *
     * @param kind the node kind used to complete the marker
     * @return a new consuming marked syntax
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public Syntax<T> node(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isNode()) {
            throw new IllegalArgumentException("node(...) needs a node kind: " + kind.qualifiedName());
        }
        return new SyntaxForm<>(new Node.MarkNode(this.node, kind));
    }

    /**
     * Replaces implementation-level expectations from this syntax with one user-facing label.
     *
     * <p>The label is rendered verbatim and must contain visible non-whitespace content and no CR or LF line
     * terminator.
     *
     * @param label the expected-construct label
     * @return a new consuming labelled syntax
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code label} is blank or contains CR or LF
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    @Override
    public Syntax<T> label(@NotNull final String label) {
        validateLabel(label, "label");
        return new SyntaxForm<>(new Node.LabelNode(this.node, label));
    }

    /**
     * Repeats this syntax zero or more times while it can start at the current token.
     *
     * <p>When the loop's follow is known, unexpected non-boundary tokens are wrapped in error nodes and parsing
     * continues. With an unknown follow, or at EOF, a recovery token or a closing bracket, the loop stops before the
     * current token as before. Each successful iteration must advance; a custom parser that violates that contract
     * raises {@code AN0290} through the core parser's grammar-bug policy.
     *
     * @return a new optional repetition producing an unmodifiable input-order list
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public OptionalSyntax<@Unmodifiable List<T>> many() {
        return new OptionalForm<>(new Node.RepeatNode(this.node, false));
    }

    /**
     * Repeats this syntax one or more times.
     *
     * <p>The first match is committed and reports a missing construct on mismatch. Later unexpected non-boundary tokens
     * are wrapped in error nodes when the loop's follow is known; with an unknown follow or at a boundary, the loop
     * stops before the current token. Every successful iteration must advance or the core parser raises {@code AN0290}
     * according to its grammar-bug policy.
     *
     * @return a new consuming repetition producing an unmodifiable input-order list
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Syntax<@Unmodifiable List<T>> atLeastOnce() {
        return new SyntaxForm<>(new Node.RepeatNode(this.node, true));
    }

    /**
     * Repeats this syntax with consuming separators, allowing an empty list but not a trailing separator.
     *
     * <p>Separator values are discarded. Once a separator matches, the following element is committed and a mismatch
     * reports an error. When the loop's follow is known, unexpected tokens are wrapped in error nodes and a missing
     * separator before a starting element is reported and tolerated. With an unknown follow or at a boundary, the loop
     * stops as before. Returned element values retain input order and may include {@code null}.
     *
     * @param separator the consuming separator syntax
     * @return a new optional separated repetition producing an unmodifiable list
     * @throws NullPointerException if {@code separator} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public OptionalSyntax<@Unmodifiable List<T>> separatedBy(@NotNull final Syntax<?> separator) {
        Objects.requireNonNull(separator, "separator");
        return new OptionalForm<>(new Node.SeparatedNode(this.node, separator.node, false));
    }

    /**
     * Repeats this syntax with consuming separators and permits one final separator.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorAllowTrailing :
     * final Grammar<List<String>> grammar = Grammar.of(VOCABULARY,
     *         IDENT.separatedByAllowTrailing(COMMA));
     * final ParseResult<List<String>> result = grammar.parse(tokens("a, b,"));
     * final List<String> value = result.value();
     * return value == null ? List.of() : value;
     * }
     * <!-- @formatter:on -->
     *
     * <p>The accepted form is {@code [ element { separator element } [ separator ] ]}. Separator values are discarded,
     * element values retain input order including present {@code null} values, and the returned list is unmodifiable.
     * After a separator, an element that cannot start at a boundary or with an unknown follow ends the list without an
     * error. With a known follow, unexpected tokens are recovered and parsing continues.
     *
     * @param separator the consuming separator syntax
     * @return a new optional separated repetition producing an unmodifiable list
     * @throws NullPointerException if {@code separator} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public OptionalSyntax<@Unmodifiable List<T>> separatedByAllowTrailing(@NotNull final Syntax<?> separator) {
        Objects.requireNonNull(separator, "separator");
        return new OptionalForm<>(new Node.SeparatedNode(this.node, separator.node, true));
    }

    /**
     * Makes this consuming syntax optional and produces {@code null} when it cannot start.
     *
     * <p>Absence records this syntax's expected description without reporting an error. Once the syntax can start, its
     * parse is committed and ordinary mismatch diagnostics remain visible.
     *
     * @return a new optional syntax producing the matched value or {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public OptionalSyntax<@Nullable T> optional() {
        return new OptionalForm<>(new Node.OptionNode(this.node, false, null));
    }

    /**
     * Makes this consuming syntax optional and produces {@code fallback} when it cannot start.
     *
     * <p>Absence records this syntax's expected description without reporting an error. Once the syntax can start, its
     * parse is committed and ordinary mismatch diagnostics remain visible. Use {@link #optional()} for a null fallback.
     *
     * @param fallback the non-null value produced when the syntax cannot start
     * @return a new optional syntax producing the match or fallback
     * @throws NullPointerException if {@code fallback} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public OptionalSyntax<T> orElse(@NotNull final T fallback) {
        Objects.requireNonNull(fallback, "fallback");
        return new OptionalForm<>(new Node.OptionNode(this.node, true, fallback));
    }

    /**
     * Returns a bounded one-level grammar shape summary.
     *
     * @return a non-recursive summary beginning with {@code Syntax[}
     */
    @NotNull
    @Override
    public String toString() {
        return "Syntax[" + this.node + ']';
    }
}

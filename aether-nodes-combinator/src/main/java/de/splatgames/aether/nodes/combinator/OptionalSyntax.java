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

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Describes typed syntax that may succeed without consuming a significant token.
 *
 * <h2>Usage</h2>
 * Sequence methods preserve the static progress guarantee. A sequence is a {@link Syntax} whenever either side is a
 * {@code Syntax}; it remains an {@code OptionalSyntax} only when both sides may be empty.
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
 * Repetition is intentionally absent from this API: {@code optional.many()} does not compile. Likewise, assigning
 * {@code optional.then(optional)} to a {@code Syntax} does not compile. Values may be {@code null}; null is a present
 * value and is distinct internally from a failed match.
 *
 * <p>Every transformation returns a new immutable facade. Facades use identity equality and never invoke mapping or
 * combining functions during construction, grammar validation, description or rendering.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Stored user functions run on the thread performing a parse and must be safe
 * for the way the resulting grammar is shared.
 *
 * @param <T> the value produced by a successful match
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Syntax
 * @see Combinators
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public abstract class OptionalSyntax<T> {

    /**
     * Graph node wrapped by this facade.
     */
    @NotNull
    final Node node;

    /**
     * Creates a package-owned syntax facade.
     *
     * @param node the immutable grammar graph node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    OptionalSyntax(@NotNull final Node node) {
        this.node = Objects.requireNonNull(node, "node");
    }

    /**
     * Runs {@code next} after this syntax and produces the next value.
     *
     * <p>The sequence may succeed without consuming because both operands may be empty. A mismatch in either operand
     * makes the composite value absent while the second operand still runs for resilient diagnostics.
     *
     * @param <U> the next value type
     * @param next the syntax run second
     * @return a new optional sequence
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public <U> OptionalSyntax<U> then(@NotNull final OptionalSyntax<U> next) {
        Objects.requireNonNull(next, "next");
        return new OptionalForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.RIGHT, null));
    }

    /**
     * Runs consuming {@code next} after this syntax and produces the next value.
     *
     * <p>The result consumes on every success because {@code next} has that guarantee.
     *
     * @param <U> the next value type
     * @param next the consuming syntax run second
     * @return a new consuming sequence
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public <U> Syntax<U> then(@NotNull final Syntax<U> next) {
        Objects.requireNonNull(next, "next");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.RIGHT, null));
    }

    /**
     * Runs {@code next} after this syntax and combines both successful values.
     *
     * <p>The combiner is called only when both operands match. Its result may be {@code null}. The sequence may succeed
     * without consuming because both operands may be empty.
     *
     * @param <U> the next value type
     * @param <R> the combined value type
     * @param next the syntax run second
     * @param combine the function applied to the two successful values
     * @return a new optional combined sequence
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public <U, R> OptionalSyntax<R> then(@NotNull final OptionalSyntax<U> next,
                                         @NotNull final BiFunction<? super T, ? super U, ? extends R> combine) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(combine, "combine");
        return new OptionalForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.COMBINE,
                eraseBiFunction(combine)));
    }

    /**
     * Runs consuming {@code next} after this syntax and combines both successful values.
     *
     * <p>The combiner is called only when both operands match. Its result may be {@code null}. The result consumes on
     * every success because {@code next} has that guarantee.
     *
     * @param <U> the next value type
     * @param <R> the combined value type
     * @param next the consuming syntax run second
     * @param combine the function applied to the two successful values
     * @return a new consuming combined sequence
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public <U, R> Syntax<R> then(@NotNull final Syntax<U> next,
                                  @NotNull final BiFunction<? super T, ? super U, ? extends R> combine) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(combine, "combine");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.COMBINE,
                eraseBiFunction(combine)));
    }

    /**
     * Runs {@code next} after this syntax and preserves this syntax's value.
     *
     * <p>The sequence may succeed without consuming because both operands may be empty. A mismatch in either operand
     * makes the composite value absent.
     *
     * @param next the syntax run second; its value is discarded
     * @return a new optional sequence producing this syntax's value
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public OptionalSyntax<T> followedBy(@NotNull final OptionalSyntax<?> next) {
        Objects.requireNonNull(next, "next");
        return new OptionalForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.LEFT, null));
    }

    /**
     * Runs consuming {@code next} after this syntax and preserves this syntax's value.
     *
     * <p>The result consumes on every success because {@code next} has that guarantee. A mismatch in either operand
     * makes the composite value absent.
     *
     * @param next the consuming syntax run second; its value is discarded
     * @return a new consuming sequence producing this syntax's value
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Syntax<T> followedBy(@NotNull final Syntax<?> next) {
        Objects.requireNonNull(next, "next");
        return new SyntaxForm<>(new Node.SequenceNode(this.node, next.node, Node.SequenceMode.LEFT, null));
    }

    /**
     * Maps each successful value without changing this syntax's progress guarantee.
     *
     * <p>The mapper is not called after a mismatch and may return {@code null}.
     *
     * @param <R> the mapped value type
     * @param mapper the function applied to a successful value
     * @return a new optional mapped syntax
     * @throws NullPointerException if {@code mapper} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public <R> OptionalSyntax<R> map(@NotNull final Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new OptionalForm<>(new Node.MapNode(this.node, eraseFunction(mapper)));
    }

    /**
     * Wraps the events produced by this syntax in {@code kind}.
     *
     * <p>An absent zero-width match abandons the marker and creates no empty node. A successful empty match completes
     * an empty node. Registry compatibility is checked when the grammar is created.
     *
     * @param kind the node kind used to complete the marker
     * @return a new optional marked syntax
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public OptionalSyntax<T> node(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isNode()) {
            throw new IllegalArgumentException("node(...) needs a node kind: " + kind.qualifiedName());
        }
        return new OptionalForm<>(new Node.MarkNode(this.node, kind));
    }

    /**
     * Replaces implementation-level expectations from this syntax with one user-facing label.
     *
     * <p>The label is rendered verbatim in an expected-input diagnostic. It must contain visible non-whitespace content
     * and no CR or LF line terminator.
     *
     * @param label the expected-construct label
     * @return a new optional labelled syntax
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code label} is blank or contains CR or LF
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public OptionalSyntax<T> label(@NotNull final String label) {
        validateLabel(label, "label");
        return new OptionalForm<>(new Node.LabelNode(this.node, label));
    }

    /**
     * Parses this syntax between consuming opening and closing syntaxes.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorBetween :
     * final Grammar<List<String>> grammar = Grammar.of(VOCABULARY,
     *         IDENT.separatedBy(COMMA).between(LP, RP));
     * final ParseResult<List<String>> result = grammar.parse(tokens("(a, b)"));
     * final List<String> value = result.value();
     * return value == null ? List.of() : value;
     * }
     * <!-- @formatter:on -->
     *
     * <p>The opening syntax runs first, this syntax supplies the returned value, and the closing syntax runs last.
     * A mismatch in any part makes the composite value absent. A present {@code null} inner value remains present.
     * The whole group owns one parser nesting level while the cursor is still on the opener. Beyond the configured
     * nesting limit the parser reports {@code AN0202}, wraps the balanced group or current token in an error node and
     * runs none of the three child syntaxes.
     *
     * <p>The closer's FIRST kinds form a recovery boundary while the inner syntax runs. When the closer has no
     * contextual alternatives and none of its FIRST kinds starts afterwards, recovery reports the missing closer and
     * skips balanced unexpected input to a closer kind before matching it. Contextual alternatives do not become skip
     * targets because recovery sets represent kinds rather than spellings. If any closer alternative is contextual,
     * the closer reports its mismatch in place so that recovery cannot consume a correctly spelled contextual closer.
     *
     * <p>Lists use the same operation: {@code element.many().between(open, close)} and
     * {@code element.separatedBy(separator).between(open, close)}.
     *
     * @param open the consuming opening syntax; its value is discarded
     * @param close the consuming closing syntax; its value is discarded
     * @return a new consuming delimited syntax producing this syntax's value
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public Syntax<T> between(@NotNull final Syntax<?> open, @NotNull final Syntax<?> close) {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
        return new SyntaxForm<>(new Node.BetweenNode(open.node, this.node, close.node));
    }

    /**
     * Returns a bounded one-level grammar shape summary.
     *
     * @return a non-recursive summary beginning with {@code OptionalSyntax[}
     */
    @NotNull
    @Override
    public String toString() {
        return "OptionalSyntax[" + this.node + ']';
    }

    /**
     * Validates a non-blank single-line grammar name or label.
     *
     * @param text the text to validate
     * @param parameter the parameter name used in exceptions
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is blank or contains CR or LF
     */
    static void validateLabel(@NotNull final String text, @NotNull final String parameter) {
        Objects.requireNonNull(text, parameter);
        Objects.requireNonNull(parameter, "parameter");
        if (text.isBlank() || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(parameter + " must be non-blank and single-line");
        }
    }

    /**
     * Erases a typed mapper for storage in the non-generic grammar graph.
     *
     * @param <T> the input value type
     * @param <R> the output value type
     * @param mapper the typed mapper
     * @return the same function viewed through object values
     */
    @NotNull
    @SuppressWarnings("unchecked")
    static <T, R> Function<Object, Object> eraseFunction(@NotNull final Function<? super T, ? extends R> mapper) {
        return value -> mapper.apply((T) value);
    }

    /**
     * Erases a typed combiner for storage in the non-generic grammar graph.
     *
     * @param <T> the left value type
     * @param <U> the right value type
     * @param <R> the output value type
     * @param combine the typed combiner
     * @return the same function viewed through object values
     */
    @NotNull
    @SuppressWarnings("unchecked")
    static <T, U, R> BiFunction<Object, Object, Object> eraseBiFunction(
            @NotNull final BiFunction<? super T, ? super U, ? extends R> combine) {
        return (left, right) -> combine.apply((T) left, (U) right);
    }
}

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
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Adapts one expression node between executor values and the core Pratt callbacks.
 *
 * <p>The core driver uses {@code null} for a missing operand, while combinator values may contain a present null. Two
 * private identities preserve that distinction and keep every user callback from observing a missing operand. One
 * bridge belongs to one expression entry and remains confined to the parsing thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PrattBridge implements Pratt.ValueAtom<Object>, PrattValues<Object> {

    /**
     * Reduction result used after any operand was missing.
     */
    @NotNull
    static final Object MISSING = new Object();

    /**
     * Boxed representation of a present null combinator value.
     */
    @NotNull
    static final Object PRESENT_NULL = new Object();

    /**
     * Executor re-entered for each primary operand.
     */
    @NotNull
    private final Executor executor;

    /**
     * Stable program index of the atom syntax.
     */
    private final int atomIndex;

    /**
     * Erased user callbacks invoked only with present operands.
     */
    @NotNull
    private final PrattValues<Object> values;

    /**
     * Creates a bridge for one expression entry.
     *
     * @param executor the active executor
     * @param atomIndex the atom's stable program index
     * @param values the erased user callbacks
     * @throws NullPointerException if an argument is {@code null}
     */
    PrattBridge(@NotNull final Executor executor, final int atomIndex, @NotNull final PrattValues<Object> values) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.atomIndex = atomIndex;
        this.values = Objects.requireNonNull(values, "values");
    }

    /**
     * Runs one start-compatible atom through the executor's shared frame machine.
     *
     * @param parser the core Pratt parser, identical to the executor parser
     * @return a boxed present value, or {@code null} when the atom cannot start or is absent
     */
    @Nullable
    @Override
    public Object parse(@NotNull final Parser parser) {
        return this.executor.runOperand(this.atomIndex);
    }

    /**
     * Invokes the user infix callback only when both operands are present.
     *
     * @param operator the reduced infix operator
     * @param left the boxed left operand or core missing marker
     * @param right the boxed right operand or core missing marker
     * @return a boxed callback result or the internal missing marker
     */
    @NotNull
    @Override
    public Object infix(@NotNull final SyntaxKind operator, @Nullable final Object left,
                        @Nullable final Object right) {
        if (missing(left) || missing(right)) {
            return MISSING;
        }
        return box(this.values.infix(operator, unbox(left), unbox(right)));
    }

    /**
     * Invokes the user prefix callback only when its operand is present.
     *
     * @param operator the reduced prefix operator
     * @param operand the boxed operand or core missing marker
     * @return a boxed callback result or the internal missing marker
     */
    @NotNull
    @Override
    public Object prefix(@NotNull final SyntaxKind operator, @Nullable final Object operand) {
        if (missing(operand)) {
            return MISSING;
        }
        return box(this.values.prefix(operator, unbox(operand)));
    }

    /**
     * Invokes the user postfix callback only when its operand is present.
     *
     * @param operator the reduced postfix operator
     * @param operand the boxed operand or core missing marker
     * @return a boxed callback result or the internal missing marker
     * @throws NullPointerException if the present-operand invariant is violated
     */
    @NotNull
    @Override
    public Object postfix(@NotNull final SyntaxKind operator, @Nullable final Object operand) {
        if (missing(operand)) {
            return MISSING;
        }
        return box(this.values.postfix(operator, unbox(Objects.requireNonNull(operand, "operand"))));
    }

    /**
     * Invokes the distinct delimited callback rather than the bridge's postfix path.
     *
     * @param open the opening delimiter kind
     * @param operand the boxed left operand or core missing marker
     * @return a boxed callback result or the internal missing marker
     * @throws NullPointerException if the present-operand invariant is violated
     */
    @NotNull
    @Override
    public Object delimited(@NotNull final SyntaxKind open, @Nullable final Object operand) {
        if (missing(operand)) {
            return MISSING;
        }
        return box(this.values.delimited(open, unbox(Objects.requireNonNull(operand, "operand"))));
    }

    /**
     * Invokes the user ternary callback only when all three operands are present.
     *
     * @param condition the boxed condition or core missing marker
     * @param whenTrue the boxed middle operand or core missing marker
     * @param whenFalse the boxed right operand or core missing marker
     * @return a boxed callback result or the internal missing marker
     * @throws NullPointerException if the present-operand invariant is violated
     */
    @NotNull
    @Override
    public Object ternary(@Nullable final Object condition, @Nullable final Object whenTrue,
                          @Nullable final Object whenFalse) {
        if (missing(condition) || missing(whenTrue) || missing(whenFalse)) {
            return MISSING;
        }
        return box(this.values.ternary(unbox(Objects.requireNonNull(condition, "condition")),
                unbox(Objects.requireNonNull(whenTrue, "whenTrue")),
                unbox(Objects.requireNonNull(whenFalse, "whenFalse"))));
    }

    /**
     * Boxes a present executor value for the non-null Pratt value contract.
     *
     * @param value the present value, possibly {@code null}
     * @return {@link #PRESENT_NULL} for null or the original value
     */
    @NotNull
    static Object box(@Nullable final Object value) {
        return value == null ? PRESENT_NULL : value;
    }

    /**
     * Restores a boxed present executor value after Pratt evaluation.
     *
     * @param value the non-null boxed value
     * @return {@code null} for {@link #PRESENT_NULL} or the original value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Nullable
    static Object unbox(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        return value == PRESENT_NULL ? null : value;
    }

    /**
     * Tests both representations of an absent operand without confusing present null.
     *
     * @param value the core or bridge operand
     * @return whether no operand value is available
     */
    private static boolean missing(@Nullable final Object value) {
        return value == null || value == MISSING;
    }

    /**
     * Returns the bounded atom-index identity useful in executor diagnostics.
     *
     * @return a one-level bridge summary
     */
    @NotNull
    @Override
    public String toString() {
        return "PrattBridge[atom=" + this.atomIndex + ']';
    }
}

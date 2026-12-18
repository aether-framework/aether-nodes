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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.type.RefType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one decoded element segment using either function indices or reference expressions.
 *
 * <p>The original flags are retained for canonical re-encoding. Function indices are stored as raw unsigned 32-bit
 * patterns. Expression-form segments expose lazily iterable expressions. Equality is by object identity. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedElement {

    /**
     * Module-absolute first byte of the segment flags.
     */
    private final int offset;

    /**
     * Original grammar flags from zero through seven.
     */
    private final int flags;

    /**
     * Active, passive or declarative mode.
     */
    @NotNull
    private final SegmentMode mode;

    /**
     * Raw unsigned table index, zero unless flags are two or six.
     */
    private final long tableIndex;

    /**
     * Active-segment offset expression.
     */
    @Nullable
    private final DecodedExpression offsetExpression;

    /**
     * Decoded element reference type.
     */
    @NotNull
    private final RefType type;

    /**
     * Raw function-index patterns for index-form segments.
     */
    private final int @Nullable [] functionIndices;

    /**
     * Expressions for expression-form segments.
     */
    private final DecodedExpression @Nullable [] expressions;

    /**
     * Creates one decoder-owned immutable element segment.
     *
     * @param offset the non-negative segment offset
     * @param flags the original flags from zero through seven
     * @param mode the decoded segment mode
     * @param tableIndex the raw unsigned table index
     * @param offsetExpression the active-segment offset expression
     * @param type the decoded reference type
     * @param functionIndices raw function-index patterns for index form, otherwise {@code null}
     * @param expressions expressions for expression form, otherwise {@code null}
     * @throws NullPointerException if a required reference or expression element is {@code null}
     * @throws IllegalArgumentException if flags, mode or mutually exclusive item storage is inconsistent
     */
    @ApiStatus.Internal
    public DecodedElement(final int offset, final int flags, @NotNull final SegmentMode mode, final long tableIndex,
                   @Nullable final DecodedExpression offsetExpression, @NotNull final RefType type,
                   @Nullable final int @Nullable [] functionIndices,
                   @Nullable final DecodedExpression @Nullable [] expressions) {
        if (offset < 0 || flags < 0 || flags > 7 || tableIndex < 0 || tableIndex > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("element-segment offset, flags and table index must be in range");
        }
        this.mode = Objects.requireNonNull(mode, "mode");
        this.type = Objects.requireNonNull(type, "type");
        final SegmentMode expectedMode = switch (flags) {
            case 1, 5 -> SegmentMode.PASSIVE;
            case 3, 7 -> SegmentMode.DECLARATIVE;
            default -> SegmentMode.ACTIVE;
        };
        final boolean expressionForm = flags >= 4;
        if (mode != expectedMode || (mode == SegmentMode.ACTIVE) != (offsetExpression != null)
                || flags != 2 && flags != 6 && tableIndex != 0
                || expressionForm != (expressions != null) || expressionForm == (functionIndices != null)) {
            throw new IllegalArgumentException("element-segment mode and item storage must match its flags");
        }
        this.offset = offset;
        this.flags = flags;
        this.tableIndex = tableIndex;
        this.offsetExpression = offsetExpression;
        if (expressions == null) {
            this.expressions = null;
        } else {
            this.expressions = expressions.clone();
            for (final DecodedExpression expression : this.expressions) {
                Objects.requireNonNull(expression, "expressions contains null");
            }
        }
        this.functionIndices = functionIndices == null ? null : functionIndices.clone();
    }

    /**
     * Returns the module-absolute first byte of the segment flags.
     *
     * @return the module-absolute first byte of the segment flags
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the original grammar flags from zero through seven.
     *
     * @return the original grammar flags from zero through seven
     */
    @Contract(pure = true)
    public int flags() {
        return this.flags;
    }

    /**
     * Returns the active, passive or declarative mode.
     *
     * @return the active, passive or declarative mode
     */
    @NotNull
    @Contract(pure = true)
    public SegmentMode mode() {
        return this.mode;
    }

    /**
     * Returns the raw unsigned table index; zero unless flags are two or six.
     *
     * @return the raw unsigned table index; zero unless flags are two or six
     */
    @Contract(pure = true)
    public long tableIndex() {
        return this.tableIndex;
    }

    /**
     * Returns the active-segment offset expression, or {@code null} for passive and declarative segments.
     *
     * @return the active-segment offset expression, or {@code null} for passive and declarative segments
     */
    @Nullable
    @Contract(pure = true)
    public DecodedExpression offsetExpression() {
        return this.offsetExpression;
    }

    /**
     * Returns the decoded element reference type.
     *
     * @return the decoded element reference type
     */
    @NotNull
    @Contract(pure = true)
    public RefType type() {
        return this.type;
    }

    /**
     * Returns {@code true} when items are reference expressions rather than function indices.
     *
     * @return {@code true} when items are reference expressions rather than function indices
     */
    @Contract(pure = true)
    public boolean usesExpressions() {
        return this.expressions != null;
    }

    /**
     * Returns the number of function indices or expressions.
     *
     * @return the number of function indices or expressions
     */
    @Contract(pure = true)
    public int itemCount() {
        return this.expressions == null ? this.functionIndices.length : this.expressions.length;
    }

    /**
     * Returns one index-form item as an unsigned value.
     *
     * @param item the zero-based item position
     * @return the raw function index from zero through 4,294,967,295
     * @throws IllegalStateException if this is an expression-form segment
     * @throws IndexOutOfBoundsException if {@code item} is outside the segment
     */
    @Contract(pure = true)
    public long functionIndex(final int item) {
        if (this.functionIndices == null) {
            throw new IllegalStateException("expression-form element segments do not contain function indices");
        }
        return Integer.toUnsignedLong(this.functionIndices[item]);
    }

    /**
     * Returns one expression-form item.
     *
     * @param item the zero-based item position
     * @return the decoded reference expression
     * @throws IllegalStateException if this is an index-form segment
     * @throws IndexOutOfBoundsException if {@code item} is outside the segment
     */
    @NotNull
    @Contract(pure = true)
    public DecodedExpression expression(final int item) {
        if (this.expressions == null) {
            throw new IllegalStateException("index-form element segments do not contain expressions");
        }
        return this.expressions[item];
    }

    /**
     * Returns a bounded mode, type and item-count summary.
     *
     * @return a bounded mode, type and item-count summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedElement[mode=" + this.mode + ", type=" + this.type + ", items=" + itemCount() + ']';
    }
}

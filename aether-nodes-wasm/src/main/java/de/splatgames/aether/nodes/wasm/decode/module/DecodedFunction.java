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

import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one defined function by its declaration, code-entry layout, locals and body.
 *
 * <p>Local groups are preserved rather than expanded, so very large declared counts use constant retained state per
 * group. The local count excludes parameters. Binary offsets are module-absolute and the body end is exclusive.
 * Equality
 * is by object identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedFunction {

    /**
     * Function-section type-index field offset.
     */
    private final int declarationOffset;

    /**
     * Code-entry size-LEB offset.
     */
    private final int entryOffset;

    /**
     * First byte after the code-entry size prefix.
     */
    private final int bodyOffset;

    /**
     * Exclusive end of the declared code entry.
     */
    private final int bodyEnd;

    /**
     * Raw unsigned function type index.
     */
    private final long typeIndex;

    /**
     * Declared local groups in binary order.
     */
    @NotNull
    private final List<LocalGroup> localGroups;

    /**
     * Sum of declared locals, excluding parameters.
     */
    private final long localCount;

    /**
     * Lazily iterable body expression.
     */
    @NotNull
    private final DecodedExpression body;

    /**
     * Creates one decoder-owned immutable function.
     *
     * @param declarationOffset the non-negative function-section entry offset
     * @param entryOffset the non-negative code-entry size offset
     * @param bodyOffset the first byte after the size prefix
     * @param bodyEnd the exclusive declared entry end
     * @param typeIndex the raw unsigned type index
     * @param localGroups the declared local groups, copied before return
     * @param localCount the unsigned declared-local sum
     * @param body the decoded body expression
     * @throws NullPointerException if a reference argument or list element is {@code null}
     * @throws IllegalArgumentException if offsets, index or local count are inconsistent
     */
    @ApiStatus.Internal
    public DecodedFunction(final int declarationOffset, final int entryOffset, final int bodyOffset, final int bodyEnd,
                    final long typeIndex, @NotNull final List<LocalGroup> localGroups, final long localCount,
                    @NotNull final DecodedExpression body) {
        if (declarationOffset < 0 || entryOffset < 0 || bodyOffset < entryOffset || bodyEnd < bodyOffset
                || typeIndex < 0 || typeIndex > 0xFFFF_FFFFL || localCount < 0 || localCount > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("function offsets, type index and local count must be in range");
        }
        this.declarationOffset = declarationOffset;
        this.entryOffset = entryOffset;
        this.bodyOffset = bodyOffset;
        this.bodyEnd = bodyEnd;
        this.typeIndex = typeIndex;
        this.localGroups = List.copyOf(localGroups);
        this.localCount = localCount;
        this.body = Objects.requireNonNull(body, "body");
    }

    /**
     * Returns the module-absolute function-section type-index field offset.
     *
     * @return the module-absolute function-section type-index field offset
     */
    @Contract(pure = true)
    public int declarationOffset() {
        return this.declarationOffset;
    }

    /**
     * Returns the module-absolute code-entry size-LEB offset.
     *
     * @return the module-absolute code-entry size-LEB offset
     */
    @Contract(pure = true)
    public int entryOffset() {
        return this.entryOffset;
    }

    /**
     * Returns the module-absolute first byte after the code-entry size prefix.
     *
     * @return the module-absolute first byte after the code-entry size prefix
     */
    @Contract(pure = true)
    public int bodyOffset() {
        return this.bodyOffset;
    }

    /**
     * Returns the exclusive module-absolute end of the declared code entry.
     *
     * @return the exclusive module-absolute end of the declared code entry
     */
    @Contract(pure = true)
    public int bodyEnd() {
        return this.bodyEnd;
    }

    /**
     * Returns the raw unsigned function type index.
     *
     * @return the raw unsigned function type index
     */
    @Contract(pure = true)
    public long typeIndex() {
        return this.typeIndex;
    }

    /**
     * Returns the unmodifiable declared local groups in binary order.
     *
     * @return the unmodifiable declared local groups in binary order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<LocalGroup> localGroups() {
        return this.localGroups;
    }

    /**
     * Returns the unsigned declared-local sum, excluding parameters.
     *
     * @return the unsigned declared-local sum, excluding parameters
     */
    @Contract(pure = true)
    public long localCount() {
        return this.localCount;
    }

    /**
     * Returns the lazily iterable decoded body expression.
     *
     * @return the lazily iterable decoded body expression
     */
    @NotNull
    @Contract(pure = true)
    public DecodedExpression body() {
        return this.body;
    }

    /**
     * Returns a bounded type, local-group and instruction-count summary.
     *
     * @return a bounded type, local-group and instruction-count summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedFunction[typeIndex=" + this.typeIndex + ", localGroups=" + this.localGroups.size()
                + ", instructions=" + this.body.instructionCount() + ']';
    }

    /**
     * Preserves one declared local group without expanding its count.
     *
     * @param count the unsigned declared count from zero through 4,294,967,295
     * @param type the non-bottom local value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LocalGroup(@Range(from = 0, to = 4_294_967_295L) long count,
            @NotNull ValType type) {

        /**
         * Rejects an out-of-range count, absent type or stack-only bottom marker.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code count} is outside the unsigned 32-bit range or {@code type} is
         *                                            bottom
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LocalGroup {
            Objects.requireNonNull(type, "type");
            if (count < 0 || count > 0xFFFF_FFFFL) {
                throw new IllegalArgumentException("local-group count must be between 0 and 4294967295: " + count);
            }
            if (type == ValType.Bottom.INSTANCE) {
                throw new IllegalArgumentException("the stack-only bottom type cannot be declared as a local");
            }
        }
    }
}

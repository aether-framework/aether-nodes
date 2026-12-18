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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.wasm.binary.OffsetMark;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Stores one finished function body and its locals-vector-relative metadata.
 *
 * <p>The body byte array is owned by the module implementation. Package callers must never modify the array returned by
 * {@link #bytes()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EncodedBody {

    /**
     * Final module function index.
     */
    private final int functionIndex;

    /**
     * Arbitrary unescaped function name.
     */
    @NotNull
    private final String debugName;

    /**
     * Owned locals vector, instruction bytes and final end opcode.
     */
    private final byte @NotNull [] bytes;

    /**
     * Immutable locals-vector-relative source marks.
     */
    @NotNull
    private final List<OffsetMark> marks;

    /**
     * Parameter and declared-local count.
     */
    private final int localCount;

    /**
     * Named locals keyed by parameter-inclusive local index.
     */
    @NotNull
    private final NameMap localNames;

    /**
     * Immutable locals-vector-relative branch hints in instruction order.
     */
    @NotNull
    private final List<BranchHint> hints;

    /**
     * Largest {@code array.new_fixed} operand count in this body.
     */
    private final int maxArrayNewFixed;

    /**
     * Takes ownership of a finished body and copies its mark list.
     *
     * @param functionIndex final non-negative module function index
     * @param debugName arbitrary unescaped function name
     * @param bytes owned body bytes; callers must not subsequently modify them
     * @param marks locals-vector-relative source marks
     * @param localCount parameter and declared-local count
     * @throws NullPointerException if a reference argument or mark is {@code null}
     * @throws IllegalArgumentException if an integer argument is negative
     */
    public EncodedBody(final int functionIndex,
            @NotNull final String debugName,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final List<OffsetMark> marks,
            final int localCount) {
        this(functionIndex, debugName, bytes, marks, localCount, List.of(), 0);
    }

    /**
     * Takes ownership of a finished body and copies both metadata lists.
     *
     * @param functionIndex final non-negative module function index
     * @param debugName arbitrary unescaped function name
     * @param bytes owned body bytes; callers must not subsequently modify them
     * @param marks locals-vector-relative source marks
     * @param localCount parameter and declared-local count
     * @param hints locals-vector-relative branch hints
     * @throws NullPointerException if a reference argument, mark or hint is {@code null}
     * @throws IllegalArgumentException if an integer argument is negative
     */
    public EncodedBody(final int functionIndex,
            @NotNull final String debugName,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final List<OffsetMark> marks,
            final int localCount,
            @NotNull final List<BranchHint> hints) {
        this(functionIndex, debugName, bytes, marks, localCount, hints, 0);
    }

    /**
     * Takes ownership of a finished body and uses an empty local-name map.
     *
     * @param functionIndex final non-negative module function index
     * @param debugName arbitrary unescaped function name
     * @param bytes owned body bytes; callers must not subsequently modify them
     * @param marks locals-vector-relative source marks
     * @param localCount parameter and declared-local count
     * @param hints locals-vector-relative branch hints
     * @param maxArrayNewFixed largest {@code array.new_fixed} operand count
     * @throws NullPointerException if a reference argument, mark or hint is {@code null}
     * @throws IllegalArgumentException if an integer argument is negative
     */
    public EncodedBody(final int functionIndex,
            @NotNull final String debugName,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final List<OffsetMark> marks,
            final int localCount,
            @NotNull final List<BranchHint> hints,
            final int maxArrayNewFixed) {
        this(functionIndex, debugName, bytes, marks, localCount, NameMap.empty(), hints, maxArrayNewFixed);
    }

    /**
     * Takes ownership of a finished body and copies all metadata.
     *
     * @param functionIndex final non-negative module function index
     * @param debugName arbitrary unescaped function name
     * @param bytes owned body bytes; callers must not subsequently modify them
     * @param marks locals-vector-relative source marks
     * @param localCount parameter and declared-local count
     * @param localNames named locals keyed by parameter-inclusive index
     * @param hints locals-vector-relative branch hints
     * @param maxArrayNewFixed largest {@code array.new_fixed} operand count
     * @throws NullPointerException if a reference argument, mark or hint is {@code null}
     * @throws IllegalArgumentException if an integer argument is negative
     */
    public EncodedBody(final int functionIndex,
            @NotNull final String debugName,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final List<OffsetMark> marks,
            final int localCount,
            @NotNull final NameMap localNames,
            @NotNull final List<BranchHint> hints,
            final int maxArrayNewFixed) {
        if (functionIndex < 0) {
            throw new IllegalArgumentException("functionIndex must be non-negative, but was " + functionIndex);
        }
        if (localCount < 0) {
            throw new IllegalArgumentException("localCount must be non-negative, but was " + localCount);
        }
        if (maxArrayNewFixed < 0) {
            throw new IllegalArgumentException(
                    "maxArrayNewFixed must be non-negative, but was " + maxArrayNewFixed);
        }
        this.functionIndex = functionIndex;
        this.debugName = Objects.requireNonNull(debugName, "debugName");
        this.bytes = Objects.requireNonNull(bytes, "bytes");
        this.marks = List.copyOf(marks);
        this.localCount = localCount;
        this.localNames = Objects.requireNonNull(localNames, "localNames");
        this.hints = List.copyOf(hints);
        this.maxArrayNewFixed = maxArrayNewFixed;
    }

    /**
     * Returns the final module function index.
     *
     * @return the non-negative function index
     */
    public int functionIndex() {
        return this.functionIndex;
    }

    /**
     * Returns the arbitrary unescaped function name.
     *
     * @return the supplied name
     */
    @NotNull
    public String debugName() {
        return this.debugName;
    }

    /**
     * Returns the implementation-owned body bytes without copying.
     *
     * <p>Package callers must never modify the returned array.
     *
     * @return locals vector, instruction bytes and final end opcode
     */
    public byte @NotNull [] bytes() {
        return this.bytes;
    }

    /**
     * Returns the body size written before its body-size LEB.
     *
     * @return the number of body bytes
     */
    public int size() {
        return this.bytes.length;
    }

    /**
     * Returns locals-vector-relative source marks in call order.
     *
     * @return the immutable mark list
     */
    @NotNull
    @Unmodifiable
    public List<OffsetMark> marks() {
        return this.marks;
    }

    /**
     * Returns locals-vector-relative branch hints in instruction order.
     *
     * @return the immutable branch-hint list
     */
    @NotNull
    @Unmodifiable
    public List<BranchHint> hints() {
        return this.hints;
    }

    /**
     * Returns parameters plus declared locals.
     *
     * @return the total local count
     */
    public int localCount() {
        return this.localCount;
    }

    /**
     * Returns named locals keyed by parameter-inclusive local index.
     *
     * @return immutable sorted local-name map
     */
    @NotNull
    public NameMap localNames() {
        return this.localNames;
    }

    /**
     * Returns the largest fixed-array operand count in this body.
     *
     * @return the non-negative maximum, or zero when no positive count was emitted
     */
    public int maxArrayNewFixed() {
        return this.maxArrayNewFixed;
    }

    /**
     * Stores one branch likelihood at its target instruction's body-relative byte offset.
     *
     * @param bodyOffset non-negative offset from the start of the locals vector
     * @param likely whether the branch condition is expected to be non-zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BranchHint(@Range(from = 0, to = Integer.MAX_VALUE) int bodyOffset,
            boolean likely) {

        /**
         * Validates the body-relative offset.
         *
         * @throws IllegalArgumentException if {@code bodyOffset} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BranchHint {
            if (bodyOffset < 0) {
                throw new IllegalArgumentException(
                        "branch-hint body offset must not be negative: " + bodyOffset);
            }
        }
    }
}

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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one decoded active or passive data segment and its exact payload.
 *
 * <p>Active segments carry an offset expression and a raw unsigned memory index; flags zero implies memory zero.
 * Passive segments carry neither. Payload arrays are copied on construction and access. Equality is by object identity.
 * Instances
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedData {

    /**
     * Module-absolute first byte of the segment flags.
     */
    private final int offset;

    /**
     * Original grammar flags from zero through two.
     */
    private final int flags;

    /**
     * Active or passive mode.
     */
    @NotNull
    private final SegmentMode mode;

    /**
     * Raw unsigned memory index, zero unless flags are two.
     */
    private final long memoryIndex;

    /**
     * Active-segment offset expression.
     */
    @Nullable
    private final DecodedExpression offsetExpression;

    /**
     * Module-absolute first payload byte.
     */
    private final int payloadOffset;

    /**
     * Exact payload bytes.
     */
    private final byte @NotNull [] bytes;

    /**
     * Creates one decoder-owned immutable data segment.
     *
     * @param offset the non-negative segment offset
     * @param flags the original flags from zero through two
     * @param mode the active or passive mode
     * @param memoryIndex the raw unsigned memory index
     * @param offsetExpression the active-segment offset expression
     * @param payloadOffset the non-negative first payload byte
     * @param bytes the exact payload, copied before return
     * @throws NullPointerException if {@code mode} or {@code bytes} is {@code null}
     * @throws IllegalArgumentException if an integer or mode-dependent component is inconsistent
     */
    @ApiStatus.Internal
    public DecodedData(final int offset, final int flags, @NotNull final SegmentMode mode, final long memoryIndex,
                @Nullable final DecodedExpression offsetExpression, final int payloadOffset,
                @NotNull final byte @NotNull [] bytes) {
        if (offset < 0 || payloadOffset < 0 || flags < 0 || flags > 2
                || memoryIndex < 0 || memoryIndex > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("data-segment offsets, flags and memory index must be in range");
        }
        this.mode = Objects.requireNonNull(mode, "mode");
        final boolean active = flags != 1;
        if (active != (mode == SegmentMode.ACTIVE) || active != (offsetExpression != null)
                || flags != 2 && memoryIndex != 0) {
            throw new IllegalArgumentException("data-segment mode does not match its flags and components");
        }
        this.offset = offset;
        this.flags = flags;
        this.memoryIndex = memoryIndex;
        this.offsetExpression = offsetExpression;
        this.payloadOffset = payloadOffset;
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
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
     * Returns the original grammar flags from zero through two.
     *
     * @return the original grammar flags from zero through two
     */
    @Contract(pure = true)
    public int flags() {
        return this.flags;
    }

    /**
     * Returns the active or passive segment mode.
     *
     * @return the active or passive segment mode
     */
    @NotNull
    @Contract(pure = true)
    public SegmentMode mode() {
        return this.mode;
    }

    /**
     * Returns the raw unsigned memory index; zero unless flags are two.
     *
     * @return the raw unsigned memory index; zero unless flags are two
     */
    @Contract(pure = true)
    public long memoryIndex() {
        return this.memoryIndex;
    }

    /**
     * Returns the active-segment offset expression, or {@code null} for a passive segment.
     *
     * @return the active-segment offset expression, or {@code null} for a passive segment
     */
    @Nullable
    @Contract(pure = true)
    public DecodedExpression offsetExpression() {
        return this.offsetExpression;
    }

    /**
     * Returns the module-absolute first payload byte.
     *
     * @return the module-absolute first payload byte
     */
    @Contract(pure = true)
    public int payloadOffset() {
        return this.payloadOffset;
    }

    /**
     * Returns the payload byte count.
     *
     * @return the payload byte count
     */
    @Contract(pure = true)
    public int size() {
        return this.bytes.length;
    }

    /**
     * Returns a fresh copy of the exact data payload.
     *
     * @return a fresh copy of the exact data payload
     */
    @Contract(value = "-> new", pure = true)
    public byte @NotNull [] bytes() {
        return this.bytes.clone();
    }

    /**
     * Returns the retained payload to the package-private encoder without copying.
     *
     * @return the immutable internally owned payload array
     */
    @ApiStatus.Internal
    public byte @NotNull [] payloadBytes() {
        return this.bytes;
    }

    /**
     * Returns a bounded mode, memory-index and payload-size summary.
     *
     * @return a bounded mode, memory-index and payload-size summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedData[mode=" + this.mode + ", memoryIndex=" + this.memoryIndex
                + ", size=" + this.bytes.length + ']';
    }
}

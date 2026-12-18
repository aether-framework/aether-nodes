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

package de.splatgames.aether.nodes.wasm.code;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Represents the alignment and unsigned offset immediate of a WebAssembly memory instruction.
 *
 * <h2>Contract</h2>
 * {@link #align()} is the base-two logarithm of the alignment in bytes. For example, zero means one-byte alignment and
 * four means sixteen-byte alignment. {@link #offset()} stores an unsigned 64-bit integer as its raw {@code long} bit
 * pattern; {@code -1L} therefore denotes 18,446,744,073,709,551,615. The instruction builder checks the alignment
 * against the selected operation and the offset against the selected memory's address width.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param align the alignment exponent from zero through 63
 * @param offset the raw unsigned 64-bit offset bit pattern
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MemoryOp
 */
public record MemArg(@Range(from = 0, to = 63) int align, long offset) {

    /**
     * Rejects an alignment exponent outside the unsigned 64-bit range.
     *
     * @throws IllegalArgumentException if {@code align} is outside zero through 63
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MemArg {
        if (align < 0 || align > 63) {
            throw new IllegalArgumentException(
                    "memarg alignment exponent must be between 0 and 63: " + align);
        }
    }

    /**
     * Compares both immediate components.
     *
     * @param other the candidate value
     * @return {@code true} for another memory argument with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof MemArg argument
                && align() == argument.align() && offset() == argument.offset();
    }

    /**
     * Hashes both components with enough separation for adjacent offsets and alignment exponents.
     *
     * @return a deterministic component hash
     */
    @Override
    public int hashCode() {
        return 67 * Long.hashCode(offset()) + align();
    }

    /**
     * Returns a record-style description with the offset rendered as unsigned decimal.
     *
     * @return the alignment and unsigned offset
     */
    @NotNull
    @Override
    public String toString() {
        return "MemArg[align=" + align() + ", offset=" + Long.toUnsignedString(offset()) + ']';
    }
}

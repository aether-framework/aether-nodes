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

package de.splatgames.aether.nodes.syntax.green.internal;

import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Defines the single deterministic hash fold and packed green-element metadata layout.
 *
 * <p>The low byte of a packed value stores flags and the upper 24 bits store the low 24 bits of the structural hash.
 * Packed values are frequently negative, so {@link #hashOf(int)} uses an unsigned shift. All operations are pure and
 * independent of object identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class GreenHash {

    /**
     * Marks an element whose own kind or a descendant has the error category.
     */
    public static final int FLAG_CONTAINS_ERROR = 1;

    /**
     * Marks an element that may participate as a child in node interning.
     */
    public static final int FLAG_SHAREABLE = 1 << 1;

    /**
     * Selects the stored 24 structural-hash bits.
     */
    private static final int HASH_MASK = 0xFF_FFFF;

    /**
     * Prevents construction of the primitive operation container.
     */
    private GreenHash() {
        throw new AssertionError("no instances");
    }

    /**
     * Mixes one ordered integer into another using overflow-defined Java arithmetic.
     *
     * @param left the accumulated value
     * @param right the next ordered value
     * @return the mixed 32-bit value
     */
    @Contract(pure = true)
    public static int mix(final int left, final int right) {
        return Integer.rotateLeft(left * 0x9E3779B9 ^ right, 5);
    }

    /**
     * Expands a stored structural hash before it becomes the right side of another hash fold.
     *
     * <p>Stored hashes retain 24 bits for compact metadata. Multiplication spreads those bits through all 32 input
     * positions before {@link #mix(int, int)} rotates them, preventing a chain of nested nodes from discarding a fixed
     * group of final-child bits at every level.
     *
     * @param hash the non-negative stored structural hash
     * @return the deterministic expanded 32-bit fold input
     */
    @Contract(pure = true)
    public static int expand(final int hash) {
        return hash * 0x9E3779B9;
    }

    /**
     * Hashes a trivia piece by kind id and exact text.
     *
     * @param piece the validated immutable trivia piece
     * @return the deterministic 32-bit structural hash
     * @throws NullPointerException if {@code piece} is {@code null}
     */
    @Contract(pure = true)
    public static int trivia(@NotNull final GreenTrivia piece) {
        return mix(piece.kind().id(), piece.text().hashCode());
    }

    /**
     * Packs the low structural-hash bits and low flag byte into one integer.
     *
     * @param hash the full structural hash
     * @param flags the flag bits; only the low byte is retained
     * @return the packed metadata value
     */
    @Contract(pure = true)
    public static int pack(final int hash, final int flags) {
        return (hash & HASH_MASK) << 8 | (flags & 0xFF);
    }

    /**
     * Extracts the non-negative 24-bit structural hash using an unsigned shift.
     *
     * @param packed the packed metadata value
     * @return the stored structural hash
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = HASH_MASK) int hashOf(final int packed) {
        return packed >>> 8;
    }

    /**
     * Extracts the low flag byte.
     *
     * @param packed the packed metadata value
     * @return the stored flags
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = 255) int flagsOf(final int packed) {
        return packed & 0xFF;
    }
}

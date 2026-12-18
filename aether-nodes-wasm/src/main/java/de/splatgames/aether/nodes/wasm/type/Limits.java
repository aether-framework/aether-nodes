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

package de.splatgames.aether.nodes.wasm.type;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the unsigned minimum, optional maximum and address width of a WebAssembly limit.
 *
 * <p>Both numeric components are unsigned 64-bit values stored as raw {@code long} bit patterns. Use
 * {@link Long#compareUnsigned(long, long)} for ordering and {@link Long#toUnsignedString(long)} for display; for
 * example, {@code -1L} represents 18,446,744,073,709,551,615.
 *
 * <p>The value deliberately performs no semantic range checks. Builders and validators require a present maximum to be
 * at least the minimum under unsigned comparison. Memory page counts are bounded by 65,536 for 32-bit addressing and
 * 2^48 for 64-bit addressing; table entries are bounded by 2^32 - 1 and 2^64 - 1 respectively. Keeping invalid but
 * well-formed values representable lets a decoder report validation problems instead of throwing.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmUnsignedLimits :
 * final Limits limits = Limits.of(AddressType.I64, 0, -1L);
 * return limits + " " + (Long.compareUnsigned(limits.max(), 65_536L) > 0);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param min the raw unsigned minimum
 * @param max the raw unsigned maximum, or {@code null} when no maximum is declared
 * @param address the 32-bit or 64-bit address space
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Limits(long min, @Nullable Long max, @NotNull AddressType address) {

    /**
     * Rejects an absent address width without validating numeric semantics.
     *
     * @throws NullPointerException if {@code address} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Limits {
        Objects.requireNonNull(address, "address");
    }

    /**
     * Creates an unbounded 32-bit-address limit.
     *
     * @param min the raw unsigned minimum
     * @return a new limit with no declared maximum
     */
    @NotNull
    @Contract(pure = true)
    public static Limits of(final long min) {
        return new Limits(min, null, AddressType.I32);
    }

    /**
     * Creates a bounded 32-bit-address limit.
     *
     * @param min the raw unsigned minimum
     * @param max the raw unsigned maximum
     * @return a new limit carrying both bit patterns without semantic validation
     */
    @NotNull
    @Contract(pure = true)
    public static Limits of(final long min, final long max) {
        return new Limits(min, max, AddressType.I32);
    }

    /**
     * Creates an unbounded limit for an explicit address width.
     *
     * @param address the address width
     * @param min the raw unsigned minimum
     * @return a new limit with no declared maximum
     * @throws NullPointerException if {@code address} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Limits of(@NotNull final AddressType address, final long min) {
        return new Limits(min, null, Objects.requireNonNull(address, "address"));
    }

    /**
     * Creates a bounded limit for an explicit address width.
     *
     * @param address the address width
     * @param min the raw unsigned minimum
     * @param max the raw unsigned maximum
     * @return a new limit carrying both bit patterns without semantic validation
     * @throws NullPointerException if {@code address} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Limits of(@NotNull final AddressType address, final long min, final long max) {
        return new Limits(min, max, Objects.requireNonNull(address, "address"));
    }

    /**
     * Compares raw minimum and maximum bit patterns and the address width.
     *
     * @param other the candidate value
     * @return {@code true} for another limit with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof Limits limits
                && min() == limits.min()
                && Objects.equals(max(), limits.max())
                && address() == limits.address();
    }

    /**
     * Hashes unsigned bit patterns, maximum presence and frozen address ordinal deterministically.
     *
     * @return the specified field-combination hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * Long.hashCode(min()) + (max() == null ? 0x5BD1E995 : Long.hashCode(max())))
                + address().ordinal();
    }

    /**
     * Returns address width and limits in WebAssembly text order using unsigned decimal.
     *
     * @return text such as {@code i32 1 2} or {@code i64 0 18446744073709551615}
     */
    @NotNull
    @Override
    public String toString() {
        final String prefix = address() == AddressType.I32 ? "i32 " : "i64 ";
        if (max() == null) {
            return prefix + Long.toUnsignedString(min());
        }
        return prefix + Long.toUnsignedString(min()) + ' ' + Long.toUnsignedString(max());
    }
}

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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Names the exact-width integer types used by generated C source.
 *
 * <p>The constant set is frozen to the eight exact-width integer types from {@code <stdint.h>}; no constant is added
 * in a later release, so callers may use exhaustive switches. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CArithmetic
 * @see CLiterals#integer(CIntType, long)
 */
public enum CIntType {

    /**
     * Signed 8-bit integer with range -128 through 127.
     */
    INT8("int8_t", "i8", 8, true),

    /**
     * Signed 16-bit integer with range -32,768 through 32,767.
     */
    INT16("int16_t", "i16", 16, true),

    /**
     * Signed 32-bit integer with range -2,147,483,648 through 2,147,483,647.
     */
    INT32("int32_t", "i32", 32, true),

    /**
     * Signed 64-bit integer with range -9,223,372,036,854,775,808 through 9,223,372,036,854,775,807.
     */
    INT64("int64_t", "i64", 64, true),

    /**
     * Unsigned 8-bit integer with range 0 through 255.
     */
    UINT8("uint8_t", "u8", 8, false),

    /**
     * Unsigned 16-bit integer with range 0 through 65,535.
     */
    UINT16("uint16_t", "u16", 16, false),

    /**
     * Unsigned 32-bit integer with range 0 through 4,294,967,295.
     */
    UINT32("uint32_t", "u32", 32, false),

    /**
     * Unsigned 64-bit integer; a Java {@code long} is interpreted as the same unsigned 64-bit pattern.
     */
    UINT64("uint64_t", "u64", 64, false);

    /**
     * Exact-width C type spelling.
     */
    @NotNull
    private final String spelling;

    /**
     * Suffix used by the prelude's typed helper names.
     */
    @NotNull
    private final String suffix;

    /**
     * Number of value bits, including the sign bit for signed types.
     */
    private final int bits;

    /**
     * Whether values use signed two's-complement interpretation.
     */
    private final boolean signed;

    /**
     * Creates an exact-width type descriptor.
     *
     * @param spelling the {@code <stdint.h>} type spelling
     * @param suffix the prelude helper suffix
     * @param bits the exact type width
     * @param signed whether the type is signed
     * @throws NullPointerException if {@code spelling} or {@code suffix} is {@code null}
     */
    CIntType(@NotNull final String spelling, @NotNull final String suffix, final int bits, final boolean signed) {
        this.spelling = Objects.requireNonNull(spelling, "spelling");
        this.suffix = Objects.requireNonNull(suffix, "suffix");
        this.bits = bits;
        this.signed = signed;
    }

    /**
     * Returns the exact spelling defined by {@code <stdint.h>}.
     *
     * @return {@code int8_t} through {@code uint64_t}, according to the constant
     */
    @NotNull
    @Contract(pure = true)
    public String spelling() {
        return this.spelling;
    }

    /**
     * Returns the exact number of bits in the represented C type.
     *
     * @return 8, 16, 32 or 64
     */
    @Contract(pure = true)
    public @Range(from = 8, to = 64) int bits() {
        return this.bits;
    }

    /**
     * Reports whether the represented values use signed two's-complement interpretation.
     *
     * @return {@code true} for the four {@code INT} constants; {@code false} for the four {@code UINT} constants
     */
    @Contract(pure = true)
    public boolean signed() {
        return this.signed;
    }

    /**
     * Returns the exact-width unsigned type with the same bit width.
     *
     * <p>An unsigned constant returns itself.
     *
     * @return the matching unsigned constant
     */
    @NotNull
    @Contract(pure = true)
    public CIntType unsignedCounterpart() {
        return switch (this) {
            case INT8 -> UINT8;
            case INT16 -> UINT16;
            case INT32 -> UINT32;
            case INT64 -> UINT64;
            case UINT8, UINT16, UINT32, UINT64 -> this;
        };
    }

    /**
     * Returns the suffix used by prelude helper names.
     *
     * @return the stable lower-case width suffix
     */
    @NotNull
    @Contract(pure = true)
    String suffix() {
        return this.suffix;
    }

    /**
     * Returns the unsigned computation type that avoids integer-promotion overflow for narrow operands.
     *
     * @return {@code uint32_t} for widths through 32 bits; otherwise {@code uint64_t}
     */
    @NotNull
    @Contract(pure = true)
    String computation() {
        return this.bits <= 32 ? "uint32_t" : "uint64_t";
    }

    /**
     * Returns the signed type with the same bit width.
     *
     * <p>A signed constant returns itself.
     *
     * @return the matching signed constant
     */
    @NotNull
    @Contract(pure = true)
    CIntType signedCounterpart() {
        return switch (this) {
            case INT8, INT16, INT32, INT64 -> this;
            case UINT8 -> INT8;
            case UINT16 -> INT16;
            case UINT32 -> INT32;
            case UINT64 -> INT64;
        };
    }

    /**
     * Reports whether a Java {@code long} can represent a value of this type under the documented bit interpretation.
     *
     * @param value the signed Java value, or the raw unsigned pattern for {@link #UINT64}
     * @return whether {@code value} belongs to the represented range
     */
    @Contract(pure = true)
    boolean contains(final long value) {
        return switch (this) {
            case INT8 -> value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE;
            case INT16 -> value >= Short.MIN_VALUE && value <= Short.MAX_VALUE;
            case INT32 -> value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE;
            case INT64, UINT64 -> true;
            case UINT8 -> value >= 0 && value <= 0xFFL;
            case UINT16 -> value >= 0 && value <= 0xFFFFL;
            case UINT32 -> value >= 0 && value <= 0xFFFF_FFFFL;
        };
    }

    /**
     * Returns the standard macro naming the type's minimum value.
     *
     * @return the {@code INTn_MIN} macro for signed types, or {@code 0} for unsigned types
     */
    @NotNull
    @Contract(pure = true)
    String minimumMacro() {
        return switch (this) {
            case INT8 -> "INT8_MIN";
            case INT16 -> "INT16_MIN";
            case INT32 -> "INT32_MIN";
            case INT64 -> "INT64_MIN";
            case UINT8, UINT16, UINT32, UINT64 -> "0";
        };
    }

    /**
     * Returns the standard macro naming the type's maximum value.
     *
     * @return the matching {@code INTn_MAX} or {@code UINTn_MAX} macro
     */
    @NotNull
    @Contract(pure = true)
    String maximumMacro() {
        return switch (this) {
            case INT8 -> "INT8_MAX";
            case INT16 -> "INT16_MAX";
            case INT32 -> "INT32_MAX";
            case INT64 -> "INT64_MAX";
            case UINT8 -> "UINT8_MAX";
            case UINT16 -> "UINT16_MAX";
            case UINT32 -> "UINT32_MAX";
            case UINT64 -> "UINT64_MAX";
        };
    }
}

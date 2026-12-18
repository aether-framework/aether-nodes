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

package de.splatgames.aether.nodes.wasm.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Encodes and decodes the bounded LEB128 forms used by WebAssembly binaries.
 *
 * <p>Writers produce minimal encodings except for the explicit padded writer. Decoding distinguishes truncation,
 * excessive length and invalid unused high bits without throwing for byte content, and examines at most ten bytes. The
 * utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Leb128 {

    /**
     * Prevents construction of the encoding utility.
     */
    private Leb128() {
        throw new AssertionError("no instances");
    }

    /**
     * Identifies the bit width and signedness of a WebAssembly LEB128 field.
     *
     * <p>The enum is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Format {
        /**
         * Unsigned 32-bit integer.
         */
        U32(32, false),
        /**
         * Unsigned 64-bit integer represented by a raw {@code long} bit pattern.
         */
        U64(64, false),
        /**
         * Signed 32-bit integer.
         */
        S32(32, true),
        /**
         * Signed 33-bit type or block index.
         */
        S33(33, true),
        /**
         * Signed 64-bit integer.
         */
        S64(64, true);

        /**
         * Number of represented bits.
         */
        private final int bits;

        /**
         * Whether the represented integer is signed.
         */
        private final boolean signed;

        /**
         * Maximum number of encoded bytes.
         */
        private final int maxBytes;

        /**
         * Creates a fixed LEB128 format.
         *
         * @param bits the represented bit width
         * @param signed whether the format is signed
         */
        Format(final int bits, final boolean signed) {
            this.bits = bits;
            this.signed = signed;
            this.maxBytes = (bits + 6) / 7;
        }

        /**
         * Returns the represented bit width.
         *
         * @return the width in bits
         */
        public int bits() {
            return this.bits;
        }

        /**
         * Reports whether the represented integer is signed.
         *
         * @return {@code true} for a signed format
         */
        public boolean signed() {
            return this.signed;
        }

        /**
         * Returns the maximum byte length permitted by the format.
         *
         * @return the ceiling of {@link #bits()} divided by seven
         */
        public int maxBytes() {
            return this.maxBytes;
        }

        /**
         * Reports whether a raw {@code long} value belongs to the format's value range.
         *
         * <p>{@link #U64} accepts every bit pattern because Java has no unsigned {@code long} primitive.
         *
         * @param value the raw value to test
         * @return {@code true} when the value is representable
         */
        @Contract(pure = true)
        public boolean contains(final long value) {
            return switch (this) {
                case U32 -> value >= 0 && value <= 0xFFFF_FFFFL;
                case U64, S64 -> true;
                case S32 -> value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE;
                case S33 -> value >= -0x1_0000_0000L && value <= 0xFFFF_FFFFL;
            };
        }
    }

    /**
     * Classifies the result of decoding one bounded LEB128 field.
     *
     * <p>The enum is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Status {
        /**
         * The field ended within its format and all unused bits were valid.
         */
        OK,
        /**
         * The final permitted byte still requested another byte.
         */
        TOO_LONG,
        /**
         * The terminal byte used bits outside the format's width.
         */
        UNUSED_BITS,
        /**
         * The supplied range ended before a terminal byte.
         */
        TRUNCATED
    }

    /**
     * Describes one bounded LEB128 decoding attempt.
     *
     * @param value the decoded value when {@code status} is {@link Status#OK}, otherwise zero
     * @param length the bytes consumed or inspected, from zero through ten
     * @param status the classification of the encoded field
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Decoded(long value, int length, @NotNull Status status) {

        /**
         * Validates the bounded result metadata.
         *
         * @throws NullPointerException if {@code status} is {@code null}
         * @throws IllegalArgumentException if {@code length} is outside zero through ten
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Decoded {
            if (length < 0 || length > 10) {
                throw new IllegalArgumentException("decoded LEB128 length must be between 0 and 10: " + length);
            }
            Objects.requireNonNull(status, "status");
        }

        /**
         * Compares decoding metadata component by component.
         *
         * @param other the object to compare
         * @return {@code true} when {@code other} has equal decoding metadata
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            if (!(other instanceof Decoded decoded)) {
                return false;
            }
            return this.value == decoded.value && this.length == decoded.length && this.status == decoded.status;
        }

        /**
         * Returns a deterministic hash of the decoding metadata.
         *
         * <p>The status uses its declaration ordinal rather than the enum's identity-based hash.
         *
         * @return the component hash
         */
        @Override
        public int hashCode() {
            return 31 * (31 * Long.hashCode(this.value) + this.length) + this.status.ordinal();
        }
    }

    /**
     * Returns the minimal unsigned LEB128 byte length of a raw 64-bit pattern.
     *
     * @param value the value interpreted as unsigned
     * @return a length from one through ten
     */
    @Contract(pure = true)
    public static int unsignedLength(final long value) {
        long remaining = value;
        int length = 1;
        while ((remaining >>>= 7) != 0) {
            length++;
        }
        return length;
    }

    /**
     * Returns the minimal signed LEB128 byte length of a signed 64-bit value.
     *
     * @param value the signed value
     * @return a length from one through ten
     */
    @Contract(pure = true)
    public static int signedLength(final long value) {
        long remaining = value;
        int length = 0;
        boolean more;
        do {
            final int current = (int) (remaining & 0x7F);
            remaining >>= 7;
            more = !((remaining == 0 && (current & 0x40) == 0)
                    || (remaining == -1 && (current & 0x40) != 0));
            length++;
        } while (more);
        return length;
    }

    /**
     * Writes a minimal unsigned LEB128 representation.
     *
     * <p>The value is interpreted as an unsigned 64-bit integer. Capacity is checked before any byte changes.
     *
     * @param value the raw unsigned value
     * @param target the destination array
     * @param offset the first destination offset
     * @return the number of bytes written
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IndexOutOfBoundsException if the complete encoding does not fit at {@code offset}
     */
    public static int writeUnsigned(final long value, @NotNull final byte @NotNull [] target, final int offset) {
        Objects.requireNonNull(target, "target");
        final int length = unsignedLength(value);
        Objects.checkFromIndexSize(offset, length, target.length);
        long remaining = value;
        for (int index = 0; index < length; index++) {
            int current = (int) (remaining & 0x7F);
            remaining >>>= 7;
            if (remaining != 0) {
                current |= 0x80;
            }
            target[offset + index] = (byte) current;
        }
        return length;
    }

    /**
     * Writes a minimal signed LEB128 representation.
     *
     * <p>Capacity is checked before any byte changes.
     *
     * @param value the signed value
     * @param target the destination array
     * @param offset the first destination offset
     * @return the number of bytes written
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IndexOutOfBoundsException if the complete encoding does not fit at {@code offset}
     */
    public static int writeSigned(final long value, @NotNull final byte @NotNull [] target, final int offset) {
        Objects.requireNonNull(target, "target");
        final int length = signedLength(value);
        Objects.checkFromIndexSize(offset, length, target.length);
        long remaining = value;
        for (int index = 0; index < length; index++) {
            int current = (int) (remaining & 0x7F);
            remaining >>= 7;
            if (index + 1 < length) {
                current |= 0x80;
            }
            target[offset + index] = (byte) current;
        }
        return length;
    }

    /**
     * Writes an unsigned value in exactly the requested valid byte length.
     *
     * @param value the raw unsigned value
     * @param length the requested length, from the minimal length through ten
     * @param target the destination array
     * @param offset the first destination offset
     * @return {@code length}
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IllegalArgumentException if {@code length} is shorter than the minimal encoding or greater than ten
     * @throws IndexOutOfBoundsException if the complete encoding does not fit at {@code offset}
     */
    public static int writeUnsignedPadded(final long value, final int length, @NotNull final byte @NotNull [] target,
                                          final int offset) {
        Objects.requireNonNull(target, "target");
        final int minimal = unsignedLength(value);
        if (length < minimal || length > 10) {
            throw new IllegalArgumentException(
                    "padded unsigned LEB128 length must be between " + minimal + " and 10: " + length);
        }
        Objects.checkFromIndexSize(offset, length, target.length);
        long remaining = value;
        for (int index = 0; index < length; index++) {
            int current = (int) (remaining & 0x7F);
            remaining >>>= 7;
            if (index + 1 < length) {
                current |= 0x80;
            }
            target[offset + index] = (byte) current;
        }
        return length;
    }

    /**
     * Decodes one bounded WebAssembly LEB128 field from a byte range.
     *
     * <p>Malformed byte content is represented by {@link Decoded#status()} and never throws. Padded encodings are
     * accepted when their terminal byte has valid unused bits. The decoder examines at most ten bytes.
     *
     * @param bytes the bytes containing the field
     * @param offset the inclusive start offset
     * @param end the exclusive range end
     * @param format the expected bit width and signedness
     * @return the decoded value, consumed length and status
     * @throws NullPointerException if {@code bytes} or {@code format} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} through {@code end} is not a range of {@code bytes}
     */
    @NotNull
    public static Decoded decode(@NotNull final byte @NotNull [] bytes, final int offset, final int end,
                                 @NotNull final Format format) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(format, "format");
        Objects.checkFromToIndex(offset, end, bytes.length);

        long value = 0;
        int remaining = format.bits();
        int shift = 0;
        for (int position = offset; position < end; position++) {
            final int current = bytes[position] & 0xFF;
            final int length = position - offset + 1;
            final int payload = current & 0x7F;
            if ((current & 0x80) != 0 && remaining <= 7) {
                return new Decoded(0, format.maxBytes(), Status.TOO_LONG);
            }
            if ((current & 0x80) == 0) {
                if (!terminalBitsValid(current, remaining, format.signed())) {
                    return new Decoded(0, length, Status.UNUSED_BITS);
                }
                value |= (long) payload << shift;
                final int encodedBits = shift + 7;
                if (format.signed() && encodedBits < Long.SIZE && (current & 0x40) != 0) {
                    value |= -1L << encodedBits;
                }
                return new Decoded(value, length, Status.OK);
            }
            value |= (long) payload << shift;
            shift += 7;
            remaining -= 7;
        }
        return new Decoded(0, end - offset, Status.TRUNCATED);
    }

    /**
     * Validates the high bits of a terminal byte in the last format byte.
     *
     * @param current the unsigned terminal byte
     * @param remaining the format bits available in the current byte
     * @param signed whether sign-extension bits are allowed
     * @return {@code true} when every bit above the format width is a valid extension
     */
    private static boolean terminalBitsValid(final int current, final int remaining, final boolean signed) {
        if (remaining >= 7) {
            return true;
        }
        if (!signed) {
            return current < 1 << remaining;
        }
        final int magnitude = 1 << (remaining - 1);
        return current < 0x40 ? current < magnitude : current >= 0x80 - magnitude;
    }
}

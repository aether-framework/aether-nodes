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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.internal.Leb128;
import de.splatgames.aether.nodes.wasm.internal.NameEncoder;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Reads one absolute byte range and converts every malformed field into a stackless {@link DecodeFailure}.
 *
 * <p>A reader never indexes beyond its exclusive limit. Section and code-entry readers report boundary failures as
 * {@code AN0753}; the top-level reader reports physical truncation as {@code AN0754}. Integer decoding delegates the
 * bounded unused-bit checks to {@link Leb128}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ByteReader {

    /**
     * Immutable decoder-owned module bytes.
     */
    private final byte @NotNull [] bytes;

    /**
     * Exclusive boundary for this sized construct.
     */
    private final int limit;

    /**
     * Diagnostic name of the enclosing sized construct.
     */
    @NotNull
    private final String construct;

    /**
     * Module-absolute offset used by a size-mismatch problem.
     */
    private final int constructOffset;

    /**
     * Whether reaching the boundary means physical module truncation.
     */
    private final boolean moduleBoundary;

    /**
     * Whether bounded failures use the failing field offset instead of the enclosing construct offset.
     */
    private final boolean problemAtField;

    /**
     * Current module-absolute cursor.
     */
    private int position;

    /**
     * Creates a reader over one validated absolute range.
     *
     * @param bytes the immutable decoder-owned module bytes
     * @param start the inclusive initial cursor
     * @param limit the exclusive read boundary
     * @param construct the diagnostic construct name
     * @param constructOffset the offset used for size mismatch diagnostics
     * @param moduleBoundary whether the range ends only at physical module end
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code start} through {@code limit} is not an array range
     */
    public ByteReader(@NotNull final byte @NotNull [] bytes, final int start, final int limit,
            @NotNull final String construct, final int constructOffset, final boolean moduleBoundary) {
        this(bytes, start, limit, construct, constructOffset, moduleBoundary, false);
    }

    /**
     * Creates a reader that can attribute bounded failures to their failing field for guarded custom formats.
     *
     * @param bytes the immutable decoder-owned module bytes
     * @param start the inclusive initial cursor
     * @param limit the exclusive read boundary
     * @param construct the diagnostic construct name
     * @param constructOffset the offset used for ordinary size mismatch diagnostics
     * @param moduleBoundary whether the range ends only at physical module end
     * @param problemAtField whether bounded failures use their field offset
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code start} through {@code limit} is not an array range
     */
    public ByteReader(@NotNull final byte @NotNull [] bytes, final int start, final int limit,
            @NotNull final String construct,
               final int constructOffset, final boolean moduleBoundary, final boolean problemAtField) {
        this.bytes = Objects.requireNonNull(bytes, "bytes");
        Objects.checkFromToIndex(start, limit, bytes.length);
        this.position = start;
        this.limit = limit;
        this.construct = Objects.requireNonNull(construct, "construct");
        this.constructOffset = constructOffset;
        this.moduleBoundary = moduleBoundary;
        this.problemAtField = problemAtField;
    }

    /**
     * Returns the current module-absolute cursor.
     *
     * @return the current module-absolute cursor
     */
    int position() {
        return this.position;
    }

    /**
     * Returns the exclusive module-absolute boundary.
     *
     * @return the exclusive module-absolute boundary
     */
    int limit() {
        return this.limit;
    }

    /**
     * Returns the bytes remaining before the current boundary.
     *
     * @return the bytes remaining before the current boundary
     */
    int remaining() {
        return this.limit - this.position;
    }

    /**
     * Returns {@code true} when no byte remains before the boundary.
     *
     * @return {@code true} when no byte remains before the boundary
     */
    boolean atEnd() {
        return this.position == this.limit;
    }

    /**
     * Returns the next unsigned byte without consuming it.
     *
     * @return the next byte from zero through 255
     * @throws DecodeFailure if the boundary has been reached
     */
    int peekU8() {
        require(1, "a byte");
        return this.bytes[this.position] & 0xFF;
    }

    /**
     * Consumes one unsigned byte.
     *
     * @return the byte from zero through 255
     * @throws DecodeFailure if the boundary has been reached
     */
    int u8() {
        require(1, "a byte");
        return this.bytes[this.position++] & 0xFF;
    }

    /**
     * Consumes one bounded unsigned 32-bit LEB128 integer.
     *
     * @return the value from zero through 4,294,967,295
     * @throws DecodeFailure if the encoding is malformed or truncated
     */
    long u32() {
        return leb(Leb128.Format.U32, "u32");
    }

    /**
     * Consumes one bounded unsigned 64-bit LEB128 bit pattern.
     *
     * @return the raw unsigned value
     * @throws DecodeFailure if the encoding is malformed or truncated
     */
    long u64() {
        return leb(Leb128.Format.U64, "u64");
    }

    /**
     * Consumes one bounded signed 32-bit LEB128 integer.
     *
     * @return the sign-extended value
     * @throws DecodeFailure if the encoding is malformed or truncated
     */
    int s32() {
        return (int) leb(Leb128.Format.S32, "s32");
    }

    /**
     * Consumes one bounded signed 33-bit LEB128 integer.
     *
     * @return the sign-extended value
     * @throws DecodeFailure if the encoding is malformed or truncated
     */
    long s33() {
        return leb(Leb128.Format.S33, "s33");
    }

    /**
     * Consumes one bounded signed 64-bit LEB128 integer.
     *
     * @return the signed value
     * @throws DecodeFailure if the encoding is malformed or truncated
     */
    long s64() {
        return leb(Leb128.Format.S64, "s64");
    }

    /**
     * Consumes four raw little-endian bits without floating-point conversion.
     *
     * @return the raw 32-bit pattern
     * @throws DecodeFailure if fewer than four bytes remain
     */
    int f32Bits() {
        require(Integer.BYTES, "a four-byte floating-point immediate");
        int result = 0;
        for (int shift = 0; shift < Integer.SIZE; shift += Byte.SIZE) {
            result |= (this.bytes[this.position++] & 0xFF) << shift;
        }
        return result;
    }

    /**
     * Consumes eight raw little-endian bits without floating-point conversion.
     *
     * @return the raw 64-bit pattern
     * @throws DecodeFailure if fewer than eight bytes remain
     */
    long f64Bits() {
        require(Long.BYTES, "an eight-byte floating-point immediate");
        long result = 0;
        for (int shift = 0; shift < Long.SIZE; shift += Byte.SIZE) {
            result |= (long) (this.bytes[this.position++] & 0xFF) << shift;
        }
        return result;
    }

    /**
     * Consumes exactly sixteen bytes.
     *
     * @return a fresh sixteen-byte array
     * @throws DecodeFailure if fewer than sixteen bytes remain
     */
    byte @NotNull [] bytes16() {
        return bytes(16);
    }

    /**
     * Consumes one strict-UTF-8 WebAssembly name.
     *
     * @return the decoded Java string
     * @throws DecodeFailure if the length, payload or UTF-8 is malformed
     */
    @NotNull
    String name() {
        final int lengthOffset = this.position;
        final long length = u32();
        if (length > remaining()) {
            throw sizeMismatchAt(
                    lengthOffset,
                    "the name declares " + length + " bytes but only " + remaining() + " remain");
        }
        final String result = NameEncoder.decode(this.bytes, this.position, (int) length);
        if (result == null) {
            throw malformed(lengthOffset, "malformed UTF-8 encoding");
        }
        this.position += (int) length;
        return result;
    }

    /**
     * Consumes a vector count after proving that at least one byte remains per declared entry.
     *
     * @return a count safe to cast to {@code int} and use only as a loop bound
     * @throws DecodeFailure if the count exceeds the remaining bytes
     */
    int count() {
        final int countOffset = this.position;
        final long count = u32();
        if (count > remaining()) {
            throw sizeMismatchAt(
                    countOffset,
                    "declares " + count + " entries but only " + remaining() + " bytes remain");
        }
        return (int) count;
    }

    /**
     * Consumes and copies an exact byte count.
     *
     * @param count the non-negative byte count
     * @return a fresh exact-size byte array
     * @throws IllegalArgumentException if {@code count} is negative
     * @throws DecodeFailure if the bytes cross the current boundary
     */
    byte @NotNull [] bytes(final int count) {
        if (count < 0) {
            throw new IllegalArgumentException("byte count must be non-negative: " + count);
        }
        require(count, count + " bytes");
        final byte[] result = Arrays.copyOfRange(this.bytes, this.position, this.position + count);
        this.position += count;
        return result;
    }

    /**
     * Advances by an exact byte count without allocating.
     *
     * @param count the non-negative byte count
     * @throws IllegalArgumentException if {@code count} is negative
     * @throws DecodeFailure if the bytes cross the current boundary
     */
    void skip(final int count) {
        if (count < 0) {
            throw new IllegalArgumentException("skip count must be non-negative: " + count);
        }
        require(count, count + " bytes");
        this.position += count;
    }

    /**
     * Copies an absolute range from the retained module bytes.
     *
     * @param start the inclusive absolute offset
     * @param end the exclusive absolute offset
     * @return a fresh exact-size array
     * @throws IndexOutOfBoundsException if the range is outside the module
     */
    byte @NotNull [] copy(final int start, final int end) {
        return Arrays.copyOfRange(this.bytes, start, end);
    }

    /**
     * Returns the immutable decoder-owned source array to package-private lazy readers.
     *
     * @return the retained module bytes; callers must never mutate them
     */
    byte @NotNull [] source() {
        return this.bytes;
    }

    /**
     * Creates the sized-construct failure used when an expression has no final {@code end}.
     *
     * @return the stackless failure to throw
     */
    @NotNull
    DecodeFailure missingFinalEnd() {
        return sizeMismatch(this.construct + " ends before its final end");
    }

    /**
     * Decodes one bounded LEB128 field and advances only on success.
     *
     * <p>A single-byte field, by far the most common one, is read without creating a result object.
     *
     * @param format the expected bounded format
     * @param display the diagnostic format name
     * @return the decoded value
     * @throws DecodeFailure if the field is malformed or truncated
     */
    private long leb(@NotNull final Leb128.Format format, @NotNull final String display) {
        final int start = this.position;
        if (start < this.limit && this.bytes[start] >= 0) {
            this.position++;
            final int payload = this.bytes[start];
            return format.signed() && (payload & 0x40) != 0 ? payload - 0x80 : payload;
        }
        final Leb128.Decoded decoded = Leb128.decode(this.bytes, start, this.limit, format);
        return switch (decoded.status()) {
            case OK -> {
                this.position += decoded.length();
                yield decoded.value();
            }
            case TOO_LONG -> throw malformedInteger(start,
                    "the " + display + " encoding is longer than " + format.maxBytes() + " bytes");
            case UNUSED_BITS -> throw malformedInteger(start,
                    "the " + display + " encoding has non-zero unused bits");
            case TRUNCATED -> throw boundary(start, "inside a " + display + " encoding");
        };
    }

    /**
     * Verifies that one complete fixed-width read remains.
     *
     * @param count the requested byte count
     * @param description the truncated-field description
     * @throws DecodeFailure if the read crosses the boundary
     */
    private void require(final int count, @NotNull final String description) {
        if (count > remaining()) {
            throw boundary(this.position, "inside " + description);
        }
    }

    /**
     * Creates the boundary-specific failure.
     *
     * @param fieldOffset the first missing or partial field offset
     * @param detail the field description after its enclosing boundary subject
     * @return the stackless failure to throw
     */
    @NotNull
    private DecodeFailure boundary(final int fieldOffset, @NotNull final String detail) {
        if (this.moduleBoundary) {
            return new DecodeFailure(new WasmProblem(
                    WasmCodes.UNEXPECTED_END,
                    fieldOffset,
                    List.of(Arg.text("detail", "the module ends " + detail))));
        }
        if (this.problemAtField) {
            return sizeMismatchAt(fieldOffset, "the " + this.construct + " ends " + detail);
        }
        return sizeMismatch("the contents continue past the declared end");
    }

    /**
     * Creates a size mismatch for the enclosing construct.
     *
     * @param detail the bounded mismatch detail
     * @return the stackless failure to throw
     */
    @NotNull
    private DecodeFailure sizeMismatch(@NotNull final String detail) {
        return sizeMismatchAt(this.constructOffset, detail);
    }

    /**
     * Creates a size mismatch at an explicit field offset for guarded nested formats.
     *
     * @param offset the module-absolute failing field offset
     * @param detail the bounded mismatch detail
     * @return the stackless failure to throw
     */
    @NotNull
    private DecodeFailure sizeMismatchAt(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.SIZE_MISMATCH,
                this.problemAtField ? offset : this.constructOffset,
                List.of(Arg.text("construct", this.construct), Arg.text("detail", detail))));
    }

    /**
     * Creates a general malformed-module problem.
     *
     * @param offset the malformed field offset
     * @param detail the bounded grammar detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure malformed(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                offset,
                List.of(Arg.text("detail", detail))));
    }

    /**
     * Creates a malformed-integer problem.
     *
     * @param offset the integer's first byte
     * @param detail the bounded LEB128 detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure malformedInteger(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.MALFORMED_INTEGER,
                offset,
                List.of(Arg.text("detail", detail))));
    }
}

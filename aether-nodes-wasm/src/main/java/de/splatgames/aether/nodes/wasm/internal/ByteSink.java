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

import java.util.Arrays;
import java.util.Objects;

/**
 * Accumulates deterministic WebAssembly binary encodings in a growable byte array.
 *
 * <p>Every operation validates its complete write before changing the sink. Integer encodings are minimal LEB128,
 * floating-point values preserve their supplied raw bit patterns, and multi-byte fixed-width values are little-endian.
 * Capacity is retained by {@link #clear()}. A sink is confined to one thread; independent deferred bodies use separate
 * sinks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ByteSink {

    /**
     * Largest supported byte-array size, leaving the customary JVM array-header margin.
     */
    public static final int MAX_SIZE = Integer.MAX_VALUE - 8;

    /**
     * Default allocation used for a small section or function body.
     */
    private static final int DEFAULT_CAPACITY = 64;

    /**
     * Mutable storage whose prefix through {@link #size} is initialized.
     */
    private byte @NotNull [] data;

    /**
     * Number of initialized bytes in {@link #data}.
     */
    private int size;

    /**
     * Creates an empty sink with capacity for 64 bytes.
     */
    public ByteSink() {
        this(DEFAULT_CAPACITY);
    }

    /**
     * Creates an empty sink with the requested initial capacity.
     *
     * @param initialCapacity the initial array capacity
     * @throws IllegalArgumentException if {@code initialCapacity} is negative or exceeds {@link #MAX_SIZE}
     */
    public ByteSink(final int initialCapacity) {
        if (initialCapacity < 0 || initialCapacity > MAX_SIZE) {
            throw new IllegalArgumentException(
                    "initial byte sink capacity must be between 0 and " + MAX_SIZE + ": " + initialCapacity);
        }
        this.data = new byte[initialCapacity];
    }

    /**
     * Appends one unsigned byte.
     *
     * @param value the value from zero through 255
     * @return this sink
     * @throws IllegalArgumentException if {@code value} is outside zero through 255
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink u8(final int value) {
        if (value < 0 || value > 0xFF) {
            throw new IllegalArgumentException("u8 value must be between 0 and 255: " + value);
        }
        ensureWritable(1);
        this.data[this.size++] = (byte) value;
        return this;
    }

    /**
     * Appends a minimal unsigned 32-bit LEB128 value.
     *
     * @param value the value from zero through 4,294,967,295
     * @return this sink
     * @throws IllegalArgumentException if {@code value} is outside the unsigned 32-bit range
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink u32(final long value) {
        if (!Leb128.Format.U32.contains(value)) {
            throw new IllegalArgumentException("u32 value must be between 0 and 4294967295: " + value);
        }
        final int length = Leb128.unsignedLength(value);
        ensureWritable(length);
        this.size += Leb128.writeUnsigned(value, this.data, this.size);
        return this;
    }

    /**
     * Appends a minimal unsigned 64-bit LEB128 bit pattern.
     *
     * <p>Every {@code long} is accepted; use unsigned comparisons for its mathematical interpretation.
     *
     * @param value the raw unsigned 64-bit bit pattern
     * @return this sink
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink u64(final long value) {
        final int length = Leb128.unsignedLength(value);
        ensureWritable(length);
        this.size += Leb128.writeUnsigned(value, this.data, this.size);
        return this;
    }

    /**
     * Appends a minimal signed 32-bit LEB128 value.
     *
     * @param value the signed value
     * @return this sink
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink s32(final int value) {
        final int length = Leb128.signedLength(value);
        ensureWritable(length);
        this.size += Leb128.writeSigned(value, this.data, this.size);
        return this;
    }

    /**
     * Appends a minimal signed 33-bit LEB128 type or block index.
     *
     * @param value the value from -4,294,967,296 through 4,294,967,295
     * @return this sink
     * @throws IllegalArgumentException if {@code value} is outside the signed 33-bit range
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink s33(final long value) {
        if (!Leb128.Format.S33.contains(value)) {
            throw new IllegalArgumentException("s33 value must be between -4294967296 and 4294967295: " + value);
        }
        final int length = Leb128.signedLength(value);
        ensureWritable(length);
        this.size += Leb128.writeSigned(value, this.data, this.size);
        return this;
    }

    /**
     * Appends a minimal signed 64-bit LEB128 value.
     *
     * @param value the signed value
     * @return this sink
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink s64(final long value) {
        final int length = Leb128.signedLength(value);
        ensureWritable(length);
        this.size += Leb128.writeSigned(value, this.data, this.size);
        return this;
    }

    /**
     * Appends four raw floating-point bits in little-endian order.
     *
     * <p>No floating-point conversion occurs, so signalling and payload NaN patterns are preserved.
     *
     * @param bits the raw 32-bit pattern
     * @return this sink
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink f32Bits(final int bits) {
        ensureWritable(Integer.BYTES);
        for (int shift = 0; shift < Integer.SIZE; shift += Byte.SIZE) {
            this.data[this.size++] = (byte) (bits >>> shift);
        }
        return this;
    }

    /**
     * Appends eight raw floating-point bits in little-endian order.
     *
     * <p>No floating-point conversion occurs, so signalling and payload NaN patterns are preserved.
     *
     * @param bits the raw 64-bit pattern
     * @return this sink
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink f64Bits(final long bits) {
        ensureWritable(Long.BYTES);
        for (int shift = 0; shift < Long.SIZE; shift += Byte.SIZE) {
            this.data[this.size++] = (byte) (bits >>> shift);
        }
        return this;
    }

    /**
     * Appends every byte from an array.
     *
     * @param bytes the source bytes
     * @return this sink
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink bytes(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return bytes(bytes, 0, bytes.length);
    }

    /**
     * Appends a range from an array.
     *
     * @param bytes the source bytes
     * @param offset the first source offset
     * @param length the number of bytes to append
     * @return this sink
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IndexOutOfBoundsException if the requested range is outside {@code bytes}
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_, _, _ -> this")
    public ByteSink bytes(@NotNull final byte @NotNull [] bytes, final int offset, final int length) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.checkFromIndexSize(offset, length, bytes.length);
        ensureWritable(length);
        System.arraycopy(bytes, offset, this.data, this.size, length);
        this.size += length;
        return this;
    }

    /**
     * Appends the initialized bytes of another sink without changing it.
     *
     * <p>Passing this sink itself is supported and doubles its current content.
     *
     * @param other the sink whose content is appended
     * @return this sink
     * @throws NullPointerException if {@code other} is {@code null}
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink append(@NotNull final ByteSink other) {
        Objects.requireNonNull(other, "other");
        final int length = other.size;
        ensureWritable(length);
        System.arraycopy(other.data, 0, this.data, this.size, length);
        this.size += length;
        return this;
    }

    /**
     * Appends a WebAssembly name as an unsigned byte length followed by strict UTF-8.
     *
     * <p>The name is completely encoded before the sink changes. Empty names are represented by one zero byte.
     *
     * @param name the WebAssembly name
     * @return this sink
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate or exceeds the supported size
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink name(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final byte[] encoded = NameEncoder.encode(name);
        return writeByteVector(encoded);
    }

    /**
     * Appends a byte vector as an unsigned length followed by its bytes.
     *
     * @param bytes the vector content
     * @return this sink
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    @Contract("_ -> this")
    public ByteSink sizedBytes(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return writeByteVector(bytes);
    }

    /**
     * Returns the number of initialized bytes.
     *
     * @return the current size
     */
    public int size() {
        return this.size;
    }

    /**
     * Copies the initialized content into a new exact-size array.
     *
     * @return a new array containing exactly {@link #size()} bytes
     */
    public byte @NotNull [] toByteArray() {
        return Arrays.copyOf(this.data, this.size);
    }

    /**
     * Copies the initialized content into a target range.
     *
     * @param target the destination array
     * @param offset the first destination offset
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IndexOutOfBoundsException if the complete content does not fit at {@code offset}
     */
    public void copyTo(@NotNull final byte @NotNull [] target, final int offset) {
        Objects.requireNonNull(target, "target");
        Objects.checkFromIndexSize(offset, this.size, target.length);
        System.arraycopy(this.data, 0, target, offset, this.size);
    }

    /**
     * Clears the initialized content while retaining the allocated capacity.
     */
    public void clear() {
        this.size = 0;
    }

    /**
     * Returns a bounded description containing only the current size.
     *
     * @return text in the form {@code ByteSink[size=12]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ByteSink[size=" + this.size + ']';
    }

    /**
     * Appends one byte vector after validating the complete prefix and payload write.
     *
     * @param bytes the non-null vector content
     * @return this sink
     * @throws IllegalStateException if the sink cannot grow for the complete write
     */
    @NotNull
    private ByteSink writeByteVector(@NotNull final byte @NotNull [] bytes) {
        final int prefixLength = Leb128.unsignedLength(bytes.length);
        ensureWritable((long) prefixLength + bytes.length);
        this.size += Leb128.writeUnsigned(bytes.length, this.data, this.size);
        System.arraycopy(bytes, 0, this.data, this.size, bytes.length);
        this.size += bytes.length;
        return this;
    }

    /**
     * Ensures that one complete write fits, growing geometrically when necessary.
     *
     * @param write the number of bytes the caller will append
     * @throws IllegalStateException if the resulting size would exceed {@link #MAX_SIZE}
     */
    private void ensureWritable(final long write) {
        final long needed = this.size + write;
        if (needed > MAX_SIZE) {
            throw new IllegalStateException("byte sink cannot grow beyond " + MAX_SIZE + " bytes (size " + this.size
                    + ", write " + write + ')');
        }
        if (needed <= this.data.length) {
            return;
        }
        final long doubled = (long) this.data.length * 2;
        final int newCapacity = (int) Math.max(needed, Math.min((long) MAX_SIZE, doubled));
        this.data = Arrays.copyOf(this.data, newCapacity);
    }
}

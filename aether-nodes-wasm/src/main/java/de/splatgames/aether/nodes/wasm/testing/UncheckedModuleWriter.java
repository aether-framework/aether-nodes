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

package de.splatgames.aether.nodes.wasm.testing;

import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.Leb128;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Writes unchecked WebAssembly bytes for decoder, validator and tool tests.
 *
 * <p>The writer performs only scalar range, strict-Unicode and storage checks. It deliberately permits duplicate or
 * out-of-order sections, invalid contents and incomplete modules. A section's declared size is always its real payload
 * size; {@link #raw(byte[])} writes deliberately malformed framing. Most outputs are invalid WebAssembly. Use
 * {@link WasmModuleBuilder} to produce checked modules and {@link WasmValidator} to validate decoded bytes.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmUncheckedModule :
 * final byte[] type = UncheckedModuleWriter.fragment()
 *         .u32(1).u8(0x60).u32(0).u32(0).toBytes();
 * final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(7).toBytes();
 * final byte[] bytes = UncheckedModuleWriter.create()
 *         .section(1, type)
 *         .section(3, function)
 *         .toBytes();
 * final DecodeResult result = WasmReader.read(bytes, WasmFeatures.wasm3());
 * final WasmProblem error = Objects.requireNonNull(result.findError(), "error");
 * return HexFormat.of().formatHex(bytes) + " "
 *         + result.isSuccess() + " " + error.code().id();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Calls append in order. {@link #toBytes()} returns a fresh copy and leaves the writer usable. Instances are
 * mutable, not thread-safe and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmModuleBuilder
 * @see WasmValidator
 */
@ApiStatus.Experimental
public final class UncheckedModuleWriter {

    /**
     * Standard WebAssembly version-one module header.
     */
    private static final byte @NotNull [] HEADER = {0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00};

    /**
     * Accumulated caller-selected bytes.
     */
    @NotNull
    private final ByteSink bytes;

    /**
     * Creates a writer around an owned sink.
     *
     * @param bytes initial sink
     */
    private UncheckedModuleWriter(@NotNull final ByteSink bytes) {
        this.bytes = bytes;
    }

    /**
     * Starts with the standard eight-byte WebAssembly module header.
     *
     * @return fresh complete-module writer
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static UncheckedModuleWriter create() {
        return new UncheckedModuleWriter(new ByteSink().bytes(HEADER));
    }

    /**
     * Starts without a header for section payloads and arbitrary fragments.
     *
     * @return fresh empty fragment writer
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static UncheckedModuleWriter fragment() {
        return new UncheckedModuleWriter(new ByteSink());
    }

    /**
     * Appends a section id, the payload's real minimal size and copied opaque payload bytes.
     *
     * @param id section id from zero through 255
     * @param payload opaque payload bytes
     * @return this writer
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IllegalArgumentException if {@code id} is outside zero through 255
     * @throws IllegalStateException if the complete write would exceed {@link ByteSink#MAX_SIZE}
     */
    @NotNull
    @Contract("_, _ -> this")
    public UncheckedModuleWriter section(
            @Range(from = 0, to = 255) final int id,
            @NotNull final byte @NotNull [] payload) {
        Objects.requireNonNull(payload, "payload");
        final ByteSink framed = new ByteSink().u8(id).u32(payload.length).bytes(payload);
        this.bytes.append(framed);
        return this;
    }

    /**
     * Appends copied bytes without framing or interpretation.
     *
     * @param bytes bytes to append
     * @return this writer
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalStateException if the complete write would exceed {@link ByteSink#MAX_SIZE}
     */
    @NotNull
    @Contract("_ -> this")
    public UncheckedModuleWriter raw(@NotNull final byte @NotNull [] bytes) {
        this.bytes.bytes(Objects.requireNonNull(bytes, "bytes"));
        return this;
    }

    /**
     * Appends one unsigned byte.
     *
     * @param value value from zero through 255
     * @return this writer
     * @throws IllegalArgumentException if {@code value} is outside zero through 255
     * @throws IllegalStateException if the complete write would exceed {@link ByteSink#MAX_SIZE}
     */
    @NotNull
    @Contract("_ -> this")
    public UncheckedModuleWriter u8(@Range(from = 0, to = 255) final int value) {
        this.bytes.u8(value);
        return this;
    }

    /**
     * Appends one minimally encoded unsigned 32-bit LEB128 integer.
     *
     * @param value value from zero through 4,294,967,295
     * @return this writer
     * @throws IllegalArgumentException if {@code value} is outside the unsigned 32-bit range
     * @throws IllegalStateException if the complete write would exceed {@link ByteSink#MAX_SIZE}
     */
    @NotNull
    @Contract("_ -> this")
    public UncheckedModuleWriter u32(@Range(from = 0, to = 4_294_967_295L) final long value) {
        this.bytes.u32(value);
        return this;
    }

    /**
     * Appends one unsigned 32-bit value in exactly the requested valid LEB128 length.
     *
     * @param value value from zero through 4,294,967,295
     * @param length exact encoded length from one through five
     * @return this writer
     * @throws IllegalArgumentException if the value is outside the unsigned range, length is outside one through five,
     *         or the value does not fit in seven times {@code length} payload bits
     * @throws IllegalStateException if the complete write would exceed {@link ByteSink#MAX_SIZE}
     */
    @NotNull
    @Contract("_, _ -> this")
    public UncheckedModuleWriter u32Padded(
            @Range(from = 0, to = 4_294_967_295L) final long value,
            @Range(from = 1, to = 5) final int length) {
        if (value < 0 || value > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("u32 value must be between 0 and 4294967295: " + value);
        }
        if (length < 1 || length > 5) {
            throw new IllegalArgumentException("padded u32 length must be between 1 and 5: " + length);
        }
        final int bits = length * 7;
        if (bits < 32 && value >= 1L << bits) {
            throw new IllegalArgumentException(
                    "u32 value " + value + " does not fit in " + length + " LEB128 bytes");
        }
        final byte[] encoded = new byte[length];
        Leb128.writeUnsignedPadded(value, length, encoded, 0);
        this.bytes.bytes(encoded);
        return this;
    }

    /**
     * Appends a strict-UTF-8 WebAssembly name.
     *
     * @param text Unicode scalar sequence
     * @return this writer
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     * @throws IllegalStateException if the complete write would exceed {@link ByteSink#MAX_SIZE}
     */
    @NotNull
    @Contract("_ -> this")
    public UncheckedModuleWriter name(@NotNull final String text) {
        this.bytes.name(Objects.requireNonNull(text, "text"));
        return this;
    }

    /**
     * Returns the accumulated byte count.
     *
     * @return current size from zero through {@link ByteSink#MAX_SIZE}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.bytes.size();
    }

    /**
     * Copies all accumulated bytes without changing the writer.
     *
     * @return fresh exact-size array
     */
    public byte @NotNull [] toBytes() {
        return this.bytes.toByteArray();
    }

    /**
     * Returns a bounded size-only description.
     *
     * @return text in the form {@code UncheckedModuleWriter[size=8]}
     */
    @NotNull
    @Override
    public String toString() {
        return "UncheckedModuleWriter[size=" + this.bytes.size() + ']';
    }
}

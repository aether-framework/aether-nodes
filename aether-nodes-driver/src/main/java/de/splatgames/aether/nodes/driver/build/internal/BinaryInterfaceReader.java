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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.build.InterfaceFormatException;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Decodes one bounded tagged interface value stream without trusting cached lengths or varints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BinaryInterfaceReader implements InterfaceReader {

    /**
     * Owned bytes supplied by the enclosing interface blob decoder.
     */
    @NotNull
    private final byte[] bytes;

    /**
     * Offset of the next unread byte.
     */
    private int offset;

    /**
     * Whether the codec call has ended.
     */
    private boolean closed;

    /**
     * Creates a reader over a defensive copy of one value stream.
     *
     * @param bytes value bytes
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    BinaryInterfaceReader(@NotNull final byte @NotNull [] bytes) {
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
    }

    /**
     * Reads one tagged zig-zag integer.
     *
     * @return decoded value
     * @throws InterfaceFormatException if the input is malformed
     * @throws IllegalStateException if the reader is closed
     */
    @Override
    public long readInt() {
        this.expectTag(0x01);
        final long encoded = this.readUnsignedLong();
        return encoded >>> 1 ^ -(encoded & 1L);
    }

    /**
     * Reads one tagged strict UTF-8 string.
     *
     * @return decoded text
     * @throws InterfaceFormatException if the input is malformed
     * @throws IllegalStateException if the reader is closed
     */
    @NotNull
    @Override
    public String readString() {
        this.expectTag(0x02);
        return this.readUtf8("string");
    }

    /**
     * Reads one tagged boolean byte.
     *
     * @return decoded value
     * @throws InterfaceFormatException if the input is malformed
     * @throws IllegalStateException if the reader is closed
     */
    @Override
    public boolean readBoolean() {
        this.expectTag(0x03);
        final int position = this.offset;
        final int value = this.readByte("truncated boolean");
        if (value > 1) {
            throw this.format("invalid boolean " + hex(value) + " at byte " + position);
        }
        return value == 1;
    }

    /**
     * Reads one tagged byte sequence into a fresh array.
     *
     * @return decoded bytes
     * @throws InterfaceFormatException if the input is malformed
     * @throws IllegalStateException if the reader is closed
     */
    @Override
    public byte @NotNull [] readBytes() {
        this.expectTag(0x04);
        final int lengthOffset = this.offset;
        final int length = this.readLength();
        this.requireRemaining(length, "byte array", lengthOffset);
        final byte[] result = Arrays.copyOfRange(this.bytes, this.offset, this.offset + length);
        this.offset += length;
        return result;
    }

    /**
     * Reads and compares one field marker.
     *
     * @param name expected field name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws InterfaceFormatException if the input is malformed or names another field
     * @throws IllegalStateException if the reader is closed
     */
    @Override
    public void expectField(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final int position = this.offset;
        this.expectTag(0x05);
        final String found = this.readUtf8("field");
        if (!name.equals(found)) {
            throw this.format("expected field " + name + " at byte " + position + ", found " + found);
        }
    }

    /**
     * Reads a bounded sequence through its element decoder.
     *
     * @param <T> element type
     * @param element element decoder
     * @return immutable decoded elements
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws InterfaceFormatException if the input or a decoded element is invalid
     * @throws IllegalStateException if the reader is closed
     */
    @NotNull
    @Unmodifiable
    @Override
    public <T> List<T> readSequence(@NotNull final Function<InterfaceReader, T> element) {
        Objects.requireNonNull(element, "element");
        this.expectTag(0x06);
        final int countOffset = this.offset;
        final int count = this.readLength();
        if (count > BinaryInterfaceWriter.MAX_SEQUENCE_ELEMENTS) {
            throw this.format("sequence count " + count + " exceeds "
                    + BinaryInterfaceWriter.MAX_SEQUENCE_ELEMENTS + " at byte " + countOffset);
        }
        final List<T> result = new ArrayList<>(Math.min(count, this.bytes.length - this.offset));
        for (int index = 0; index < count; index++) {
            final T value = element.apply(this);
            if (value == null) {
                throw this.format("sequence element " + index + " is null at byte " + this.offset);
            }
            result.add(value);
        }
        return List.copyOf(result);
    }

    /**
     * Ends the codec call and rejects unread trailing data.
     *
     * @throws InterfaceFormatException if bytes remain unread
     * @throws IllegalStateException if the reader is already closed
     */
    void finish() {
        this.ensureOpen();
        if (this.offset != this.bytes.length) {
            throw this.format("trailing bytes at " + this.offset);
        }
        this.closed = true;
    }

    /**
     * Returns the next tag without consuming it for fuzz-test dispatch.
     *
     * @return unsigned next byte, or {@code -1} at end
     * @throws IllegalStateException if the reader is closed
     */
    int peekTag() {
        this.ensureOpen();
        return this.offset == this.bytes.length ? -1 : Byte.toUnsignedInt(this.bytes[this.offset]);
    }

    /**
     * Verifies and consumes one value tag.
     *
     * @param expected expected unsigned tag
     * @throws InterfaceFormatException if the stream is empty or has another tag
     */
    private void expectTag(final int expected) {
        this.ensureOpen();
        final int position = this.offset;
        if (position == this.bytes.length) {
            throw this.format("expected tag " + hex(expected) + " at byte " + position + ", found end of input");
        }
        final int found = Byte.toUnsignedInt(this.bytes[this.offset++]);
        if (found != expected) {
            throw this.format("expected tag " + hex(expected) + " at byte " + position + ", found " + hex(found));
        }
    }

    /**
     * Reads a canonical unsigned length limited to {@link Integer#MAX_VALUE}.
     *
     * @return decoded non-negative length
     * @throws InterfaceFormatException if the varint is malformed
     */
    private int readLength() {
        final int start = this.offset;
        int result = 0;
        for (int index = 0; index < 5; index++) {
            final int value = this.readByte("truncated length at byte " + start);
            final int payload = value & 0x7F;
            if (index == 4 && payload > 7) {
                throw this.format("length exceeds " + Integer.MAX_VALUE + " at byte " + start);
            }
            result |= payload << index * 7;
            if ((value & 0x80) == 0) {
                if (index > 0 && payload == 0) {
                    throw this.format("non-canonical length at byte " + start);
                }
                return result;
            }
        }
        throw this.format("overlong length at byte " + start);
    }

    /**
     * Reads a canonical unsigned 64-bit LEB128 bit pattern.
     *
     * @return decoded bits
     * @throws InterfaceFormatException if the varint is malformed
     */
    private long readUnsignedLong() {
        final int start = this.offset;
        long result = 0L;
        for (int index = 0; index < 10; index++) {
            final int value = this.readByte("truncated integer at byte " + start);
            final int payload = value & 0x7F;
            if (index == 9 && payload > 1) {
                throw this.format("integer exceeds 64 bits at byte " + start);
            }
            result |= (long) payload << index * 7;
            if ((value & 0x80) == 0) {
                if (index > 0 && payload == 0) {
                    throw this.format("non-canonical integer at byte " + start);
                }
                return result;
            }
        }
        throw this.format("overlong integer at byte " + start);
    }

    /**
     * Reads one length-prefixed strict UTF-8 value.
     *
     * @param description value kind for failures
     * @return decoded text
     * @throws InterfaceFormatException if the length or bytes are malformed
     */
    @NotNull
    private String readUtf8(@NotNull final String description) {
        final int lengthOffset = this.offset;
        final int length = this.readLength();
        this.requireRemaining(length, description, lengthOffset);
        final int textOffset = this.offset;
        try {
            final String result = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(this.bytes, this.offset, length))
                    .toString();
            this.offset += length;
            return result;
        } catch (final CharacterCodingException _) {
            throw this.format("malformed UTF-8 " + description + " at byte " + textOffset);
        }
    }

    /**
     * Requires a complete payload of the requested length.
     *
     * @param length decoded payload length
     * @param description payload kind
     * @param lengthOffset offset of the encoded length
     * @throws InterfaceFormatException if too few bytes remain
     */
    private void requireRemaining(final int length,
            @NotNull final String description,
            final int lengthOffset) {
        if (length > this.bytes.length - this.offset) {
            throw this.format(description + " length " + length + " exceeds remaining "
                    + (this.bytes.length - this.offset) + " bytes at byte " + lengthOffset);
        }
    }

    /**
     * Reads one byte or reports truncation.
     *
     * @param detail truncation detail
     * @return unsigned byte
     * @throws InterfaceFormatException if input ended
     */
    private int readByte(@NotNull final String detail) {
        if (this.offset == this.bytes.length) {
            throw this.format(detail);
        }
        return Byte.toUnsignedInt(this.bytes[this.offset++]);
    }

    /**
     * Creates a stackless format rejection.
     *
     * @param message deterministic detail
     * @return new exception
     */
    @NotNull
    private InterfaceFormatException format(@NotNull final String message) {
        return new InterfaceFormatException(message);
    }

    /**
     * Rejects use after the codec call.
     *
     * @throws IllegalStateException if closed
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("interface reader is closed");
        }
    }

    /**
     * Formats one byte in two-digit hexadecimal.
     *
     * @param value unsigned byte
     * @return {@code 0x00} through {@code 0xff}
     */
    @NotNull
    private static String hex(final int value) {
        final char[] digits = "0123456789abcdef".toCharArray();
        return "0x" + digits[value >>> 4 & 0x0F] + digits[value & 0x0F];
    }
}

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

import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceFormatException;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Encodes versioned member-interface blobs and multi-member group containers.
 *
 * <p>The member header separates codec format changes from the enclosing cache format. Group containers retain one
 * independently digestible member blob per unit, so changing strongly connected group boundaries does not invalidate an
 * unchanged dependent interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InterfaceBlobs {

    /**
     * Member blob magic {@code ANIF}.
     */
    private static final byte @NotNull [] MEMBER_MAGIC = {0x41, 0x4E, 0x49, 0x46};

    /**
     * Group container magic {@code ANIG}.
     */
    private static final byte @NotNull [] GROUP_MAGIC = {0x41, 0x4E, 0x49, 0x47};

    /**
     * Current member and group blob format.
     */
    private static final int FORMAT = 1;

    /**
     * Prevents construction of the format utility.
     */
    private InterfaceBlobs() {
    }

    /**
     * Encodes and immediately decodes one interface through its codec.
     *
     * @param <I> interface type
     * @param value interface value
     * @param codec language codec
     * @return member blob, export digests, and decoded value
     * @throws NullPointerException if an argument or codec result is {@code null}
     * @throws InterfaceFormatException if the codec cannot read its own deterministic bytes
     */
    @NotNull
    static <I> EncodedMember<I> encode(@NotNull final I value, @NotNull final InterfaceCodec<I> codec) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(codec, "codec");
        final int version = requireVersion(codec.formatVersion());
        final BinaryInterfaceWriter writer = new BinaryInterfaceWriter();
        codec.write(value, writer);
        final byte[] stream = writer.finish();
        final byte[] blob = memberBlob(version, stream);
        final I decoded = decode(blob, codec);
        return new EncodedMember<>(blob, writer.exports(), decoded);
    }

    /**
     * Decodes one complete member blob and requires full stream consumption.
     *
     * @param <I> interface type
     * @param blob member blob bytes
     * @param codec language codec
     * @return non-null decoded interface
     * @throws NullPointerException if an argument is {@code null}
     * @throws InterfaceFormatException if the header, version, stream, or codec result is invalid
     */
    @NotNull
    static <I> I decode(@NotNull final byte @NotNull [] blob, @NotNull final InterfaceCodec<I> codec) {
        Objects.requireNonNull(blob, "blob");
        Objects.requireNonNull(codec, "codec");
        final Cursor cursor = new Cursor(blob);
        cursor.expectMagic(MEMBER_MAGIC, "member");
        final int format = cursor.readByte("missing member format");
        if (format != FORMAT) {
            throw new InterfaceFormatException("unsupported member blob format " + format);
        }
        final int version = cursor.readLength("codec version");
        final int expected = requireVersion(codec.formatVersion());
        if (version != expected) {
            throw new InterfaceFormatException(
                    "interface codec version " + version + " does not match " + expected);
        }
        final BinaryInterfaceReader reader = new BinaryInterfaceReader(cursor.remaining());
        final I value = codec.read(reader);
        if (value == null) {
            throw new InterfaceFormatException("interface codec returned null");
        }
        reader.finish();
        return value;
    }

    /**
     * Encodes member blobs in the exact supplied group order.
     *
     * @param group expected group units
     * @param members member blobs at matching indices; {@code null} means no interface
     * @return group container bytes
     * @throws NullPointerException if either list, a unit, or a non-null blob is {@code null}
     * @throws IllegalArgumentException if list sizes differ
     */
    static byte @NotNull [] group(@NotNull final List<UnitId> group,
            @NotNull final List<byte @Nullable []> members) {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(members, "members");
        if (group.size() != members.size()) {
            throw new IllegalArgumentException(
                    "member count " + members.size() + " does not match group count " + group.size());
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(GROUP_MAGIC);
        out.write(FORMAT);
        writeLength(out, group.size());
        for (int index = 0; index < group.size(); index++) {
            final UnitId unit = Objects.requireNonNull(group.get(index), "group element");
            final byte[] id = StrictUtf8.encode(unit.toWire());
            writeLength(out, id.length);
            out.writeBytes(id);
            final byte[] member = members.get(index);
            if (member == null) {
                out.write(0);
            } else {
                out.write(1);
                writeLength(out, member.length);
                out.writeBytes(member);
            }
        }
        return out.toByteArray();
    }

    /**
     * Decodes a group container and verifies its count and ordered unit ids.
     *
     * @param blob group container bytes
     * @param group expected ordered units
     * @return immutable list aligned with {@code group}; elements may be {@code null}
     * @throws NullPointerException if an argument or expected unit is {@code null}
     * @throws InterfaceFormatException if the container is malformed or does not describe {@code group}
     */
    @NotNull
    @Unmodifiable
    static List<byte @Nullable []> ungroup(@NotNull final byte @NotNull [] blob,
            @NotNull final List<UnitId> group) {
        Objects.requireNonNull(blob, "blob");
        Objects.requireNonNull(group, "group");
        final Cursor cursor = new Cursor(blob);
        cursor.expectMagic(GROUP_MAGIC, "group");
        final int format = cursor.readByte("missing group format");
        if (format != FORMAT) {
            throw new InterfaceFormatException("unsupported group blob format " + format);
        }
        final int count = cursor.readLength("member count");
        if (count != group.size()) {
            throw new InterfaceFormatException(
                    "group member count " + count + " does not match " + group.size());
        }
        final List<byte[]> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final UnitId unit = Objects.requireNonNull(group.get(index), "group element");
            final String found = cursor.readString("member id");
            if (!unit.toWire().equals(found)) {
                throw new InterfaceFormatException(
                        "group member " + index + " is " + found + ", expected " + unit.toWire());
            }
            final int present = cursor.readByte("missing interface presence for " + found);
            if (present == 0) {
                result.add(null);
            } else if (present == 1) {
                result.add(cursor.readBytes("member interface"));
            } else {
                throw new InterfaceFormatException(
                        "invalid interface presence " + present + " for " + found);
            }
        }
        cursor.requireEnd();
        return Collections.unmodifiableList(result);
    }

    /**
     * Prefixes a value stream with the member magic and codec version.
     *
     * @param version positive codec version
     * @param stream complete value stream
     * @return complete member blob
     */
    private static byte @NotNull [] memberBlob(final int version, @NotNull final byte @NotNull [] stream) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(MEMBER_MAGIC.length + 6 + stream.length);
        out.writeBytes(MEMBER_MAGIC);
        out.write(FORMAT);
        writeLength(out, version);
        out.writeBytes(stream);
        return out.toByteArray();
    }

    /**
     * Rejects a codec version outside its public contract.
     *
     * @param version candidate version
     * @return validated version
     * @throws IllegalArgumentException if the value is not positive
     */
    private static int requireVersion(final int version) {
        if (version < 1) {
            throw new IllegalArgumentException("interface codec format version must be positive: " + version);
        }
        return version;
    }

    /**
     * Writes a non-negative integer as canonical unsigned LEB128.
     *
     * @param out destination
     * @param value non-negative value
     */
    private static void writeLength(@NotNull final ByteArrayOutputStream out, final int value) {
        int remaining = value;
        do {
            final int bits = remaining & 0x7F;
            remaining >>>= 7;
            out.write(remaining == 0 ? bits : bits | 0x80);
        } while (remaining != 0);
    }

    /**
     * Holds one encoded member and the value dependents must observe.
     *
     * @param <I> interface type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class EncodedMember<I> {

        /**
         * Complete member blob.
         */
        @NotNull
        private final byte[] blob;

        /**
         * Export digests in name order.
         */
        @NotNull
        private final Map<String, Digest> exports;

        /**
         * Value decoded from the member blob.
         */
        @NotNull
        private final I value;

        /**
         * Creates an immutable encoded-member handoff.
         *
         * @param blob complete member blob
         * @param exports export digests
         * @param value decoded value
         * @throws NullPointerException if an argument is {@code null}
         */
        EncodedMember(@NotNull final byte @NotNull [] blob,
                @NotNull final Map<String, Digest> exports,
                @NotNull final I value) {
            this.blob = Objects.requireNonNull(blob, "blob").clone();
            this.exports = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(exports, "exports")));
            this.value = Objects.requireNonNull(value, "value");
        }

        /**
         * Returns a copy of the complete member blob.
         *
         * @return newly allocated member bytes
         */
        byte @NotNull [] blob() {
            return this.blob.clone();
        }

        /**
         * Returns export digests in name order.
         *
         * @return immutable export map
         */
        @NotNull
        @Unmodifiable
        Map<String, Digest> exports() {
            return this.exports;
        }

        /**
         * Returns the value decoded from the stored bytes.
         *
         * @return dependent-facing value
         */
        @NotNull
        I value() {
            return this.value;
        }
    }

    /**
     * Reads the small untagged headers while enforcing canonical lengths and complete payloads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Defensive input copy.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Next unread byte.
         */
        private int offset;

        /**
         * Copies one cache blob before validation.
         *
         * @param bytes blob bytes
         * @throws NullPointerException if {@code bytes} is {@code null}
         */
        Cursor(@NotNull final byte @NotNull [] bytes) {
            this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
        }

        /**
         * Requires fixed magic bytes.
         *
         * @param expected expected bytes
         * @param kind blob kind for the failure
         * @throws InterfaceFormatException if the prefix differs or is truncated
         */
        void expectMagic(@NotNull final byte @NotNull [] expected, @NotNull final String kind) {
            for (int index = 0; index < expected.length; index++) {
                if (this.offset == this.bytes.length || this.bytes[this.offset++] != expected[index]) {
                    throw new InterfaceFormatException("invalid " + kind + " blob magic");
                }
            }
        }

        /**
         * Reads one unsigned byte.
         *
         * @param failure truncation detail
         * @return unsigned byte
         * @throws InterfaceFormatException if input ended
         */
        int readByte(@NotNull final String failure) {
            if (this.offset == this.bytes.length) {
                throw new InterfaceFormatException(failure + " at byte " + this.offset);
            }
            return Byte.toUnsignedInt(this.bytes[this.offset++]);
        }

        /**
         * Reads one canonical non-negative int.
         *
         * @param description field description
         * @return decoded value
         * @throws InterfaceFormatException if malformed
         */
        int readLength(@NotNull final String description) {
            final int start = this.offset;
            int result = 0;
            for (int index = 0; index < 5; index++) {
                final int value = this.readByte("truncated " + description);
                final int payload = value & 0x7F;
                if (index == 4 && payload > 7) {
                    throw new InterfaceFormatException(description + " exceeds integer range at byte " + start);
                }
                result |= payload << index * 7;
                if ((value & 0x80) == 0) {
                    if (index > 0 && payload == 0) {
                        throw new InterfaceFormatException("non-canonical " + description + " at byte " + start);
                    }
                    return result;
                }
            }
            throw new InterfaceFormatException("overlong " + description + " at byte " + start);
        }

        /**
         * Reads one length-prefixed byte sequence.
         *
         * @param description field description
         * @return newly allocated bytes
         * @throws InterfaceFormatException if the length exceeds remaining input
         */
        byte @NotNull [] readBytes(@NotNull final String description) {
            final int start = this.offset;
            final int length = this.readLength(description + " length");
            if (length > this.bytes.length - this.offset) {
                throw new InterfaceFormatException(description + " length " + length
                        + " exceeds remaining input at byte " + start);
            }
            final byte[] result = Arrays.copyOfRange(this.bytes, this.offset, this.offset + length);
            this.offset += length;
            return result;
        }

        /**
         * Reads one length-prefixed strict UTF-8 string.
         *
         * @param description field description
         * @return decoded text
         * @throws InterfaceFormatException if bytes are malformed UTF-8
         */
        @NotNull
        String readString(@NotNull final String description) {
            final byte[] encoded = this.readBytes(description);
            try {
                return StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(encoded))
                        .toString();
            } catch (final CharacterCodingException _) {
                throw new InterfaceFormatException("malformed UTF-8 " + description);
            }
        }

        /**
         * Returns all unread bytes.
         *
         * @return newly allocated suffix
         */
        byte @NotNull [] remaining() {
            final byte[] result = Arrays.copyOfRange(this.bytes, this.offset, this.bytes.length);
            this.offset = this.bytes.length;
            return result;
        }

        /**
         * Rejects trailing bytes after the final field.
         *
         * @throws InterfaceFormatException if bytes remain
         */
        void requireEnd() {
            if (this.offset != this.bytes.length) {
                throw new InterfaceFormatException("trailing group bytes at " + this.offset);
            }
        }
    }
}

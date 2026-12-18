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

import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedCollection;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;

/**
 * Implements the deterministic tagged interface value stream with bounded owned storage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BinaryInterfaceWriter implements InterfaceWriter {

    /**
     * Maximum element count accepted from one sequence.
     */
    static final int MAX_SEQUENCE_ELEMENTS = 16_777_216;

    /**
     * Largest byte array length used by source loading and interface blobs.
     */
    private static final int MAX_SIZE = 2_147_483_639;

    /**
     * Initial buffer size for small interfaces.
     */
    private static final int INITIAL_CAPACITY = 128;

    /**
     * Owned growable value stream.
     */
    private byte @NotNull [] buffer = new byte[INITIAL_CAPACITY];

    /**
     * Bytes currently written.
     */
    private int size;

    /**
     * Names that have already delimited exports.
     */
    @NotNull
    private final Set<String> exportNames = new HashSet<>();

    /**
     * Completed export digests in name order.
     */
    @NotNull
    private final TreeMap<String, Digest> exports = new TreeMap<>();

    /**
     * Most recently written field name.
     */
    @NotNull
    private String lastField = "<none>";

    /**
     * Open export name, or {@code null}.
     */
    @Nullable
    private String openExport;

    /**
     * First byte belonging to the open export.
     */
    private int exportStart;

    /**
     * Whether the codec call has ended.
     */
    private boolean closed;

    /**
     * Creates an empty value stream.
     */
    BinaryInterfaceWriter() {
    }

    /**
     * Writes a zig-zag signed integer.
     *
     * @param value signed value
     * @throws IllegalArgumentException if the size limit is exceeded
     * @throws IllegalStateException if the writer is closed
     */
    @Override
    public void writeInt(final long value) {
        this.ensureOpen();
        this.writeByte(0x01);
        this.writeUnsignedLong(value << 1 ^ value >> 63);
    }

    /**
     * Writes strict UTF-8 text.
     *
     * @param value string value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if encoding or size limits fail
     * @throws IllegalStateException if the writer is closed
     */
    @Override
    public void writeString(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        this.ensureOpen();
        final byte[] encoded = StrictUtf8.encode(value);
        this.writeByte(0x02);
        this.writeLength(encoded.length);
        this.writeRaw(encoded);
    }

    /**
     * Writes a boolean byte.
     *
     * @param value boolean value
     * @throws IllegalArgumentException if the size limit is exceeded
     * @throws IllegalStateException if the writer is closed
     */
    @Override
    public void writeBoolean(final boolean value) {
        this.ensureOpen();
        this.writeByte(0x03);
        this.writeByte(value ? 1 : 0);
    }

    /**
     * Copies a byte-array value into the stream.
     *
     * @param value source bytes
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the size limit is exceeded
     * @throws IllegalStateException if the writer is closed
     */
    @Override
    public void writeBytes(@NotNull final byte @NotNull [] value) {
        Objects.requireNonNull(value, "value");
        this.ensureOpen();
        this.writeByte(0x04);
        this.writeLength(value.length);
        this.writeRaw(value);
    }

    /**
     * Writes a non-empty strict UTF-8 field marker.
     *
     * @param name field name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty, malformed, or too large
     * @throws IllegalStateException if the writer is closed
     */
    @Override
    public void beginField(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        this.ensureOpen();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        final byte[] encoded = StrictUtf8.encode(name);
        this.writeByte(0x05);
        this.writeLength(encoded.length);
        this.writeRaw(encoded);
        this.lastField = name;
    }

    /**
     * Opens one uniquely named export at the current byte offset.
     *
     * @param exportName non-empty export name
     * @throws NullPointerException if {@code exportName} is {@code null}
     * @throws IllegalArgumentException if the name is empty or duplicated
     * @throws IllegalStateException if an export is open or the writer is closed
     */
    @Override
    public void beginExport(@NotNull final String exportName) {
        Objects.requireNonNull(exportName, "exportName");
        this.ensureOpen();
        if (exportName.isEmpty()) {
            throw new IllegalArgumentException("exportName must not be empty");
        }
        if (this.openExport != null) {
            throw new IllegalStateException("export " + this.openExport + " is already open");
        }
        if (!this.exportNames.add(exportName)) {
            throw new IllegalArgumentException("duplicate export " + exportName);
        }
        this.openExport = exportName;
        this.exportStart = this.size;
    }

    /**
     * Digests and closes the active export.
     *
     * @throws IllegalStateException if no export is open or the writer is closed
     */
    @Override
    public void endExport() {
        this.ensureOpen();
        if (this.openExport == null) {
            throw new IllegalStateException("no export is open");
        }
        final byte[] bytes = Arrays.copyOfRange(this.buffer, this.exportStart, this.size);
        this.exports.put(this.openExport, Digest.of(bytes));
        this.openExport = null;
    }

    /**
     * Writes a deterministically ordered sequence.
     *
     * @param <T> element type
     * @param values ordered collection
     * @param element element writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws UnorderedCollectionException if the collection has no deterministic iteration-order contract
     * @throws IllegalArgumentException if count or size constraints fail
     * @throws IllegalStateException if the writer is closed
     */
    @Override
    public <T> void writeSequence(@NotNull final Collection<T> values,
            @NotNull final BiConsumer<InterfaceWriter, T> element) {
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(element, "element");
        this.ensureOpen();
        if (!(values instanceof SequencedCollection<?>) && !(values instanceof EnumSet<?>)) {
            throw new UnorderedCollectionException(values.getClass().getName(), this.lastField);
        }
        final int count = values.size();
        if (count < 0 || count > MAX_SEQUENCE_ELEMENTS) {
            throw new IllegalArgumentException("sequence contains " + count + " elements; maximum is "
                    + MAX_SEQUENCE_ELEMENTS);
        }
        this.writeByte(0x06);
        this.writeLength(count);
        int written = 0;
        for (final T value : values) {
            if (written >= count) {
                throw new IllegalArgumentException("collection size changed while writing sequence");
            }
            element.accept(this, value);
            written++;
        }
        if (written != count) {
            throw new IllegalArgumentException("collection size changed while writing sequence");
        }
    }

    /**
     * Ends the codec call and returns the complete value stream.
     *
     * @return newly allocated value bytes
     * @throws IllegalStateException if an export remains open or the writer is already closed
     */
    byte @NotNull [] finish() {
        this.ensureOpen();
        if (this.openExport != null) {
            throw new IllegalStateException("export " + this.openExport + " is still open");
        }
        this.closed = true;
        return Arrays.copyOf(this.buffer, this.size);
    }

    /**
     * Returns completed export digests after or during writing.
     *
     * @return immutable name-ordered digest map
     */
    @NotNull
    @Unmodifiable
    Map<String, Digest> exports() {
        return Collections.unmodifiableMap(new TreeMap<>(this.exports));
    }

    /**
     * Writes a non-negative integer as canonical unsigned LEB128.
     *
     * @param value value from zero through {@link Integer#MAX_VALUE}
     */
    private void writeLength(final int value) {
        int remaining = value;
        do {
            final int bits = remaining & 0x7F;
            remaining >>>= 7;
            this.writeByte(remaining == 0 ? bits : bits | 0x80);
        } while (remaining != 0);
    }

    /**
     * Writes an unsigned 64-bit bit pattern as canonical LEB128.
     *
     * @param value unsigned bit pattern
     */
    private void writeUnsignedLong(final long value) {
        long remaining = value;
        do {
            final int bits = (int) remaining & 0x7F;
            remaining >>>= 7;
            this.writeByte(remaining == 0L ? bits : bits | 0x80);
        } while (remaining != 0L);
    }

    /**
     * Appends one unsigned byte.
     *
     * @param value low eight bits to append
     * @throws IllegalArgumentException if the size limit is exceeded
     */
    private void writeByte(final int value) {
        this.ensureCapacity(1);
        this.buffer[this.size++] = (byte) value;
    }

    /**
     * Appends a complete owned byte array.
     *
     * @param bytes source bytes
     * @throws IllegalArgumentException if the size limit is exceeded
     */
    private void writeRaw(@NotNull final byte @NotNull [] bytes) {
        this.ensureCapacity(bytes.length);
        System.arraycopy(bytes, 0, this.buffer, this.size, bytes.length);
        this.size += bytes.length;
    }

    /**
     * Grows the owned buffer without integer overflow and enforces the format limit.
     *
     * @param additional additional bytes required
     * @throws IllegalArgumentException if the size limit would be exceeded
     */
    private void ensureCapacity(final int additional) {
        if (additional < 0 || this.size > MAX_SIZE - additional) {
            throw new IllegalArgumentException("interface exceeds " + MAX_SIZE + " bytes");
        }
        final int required = this.size + additional;
        if (required <= this.buffer.length) {
            return;
        }
        int capacity = this.buffer.length;
        while (capacity < required) {
            capacity = capacity <= MAX_SIZE / 2 ? capacity * 2 : MAX_SIZE;
        }
        this.buffer = Arrays.copyOf(this.buffer, capacity);
    }

    /**
     * Rejects every operation after the codec call ended.
     *
     * @throws IllegalStateException if the writer is closed
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("interface writer is closed");
        }
    }
}

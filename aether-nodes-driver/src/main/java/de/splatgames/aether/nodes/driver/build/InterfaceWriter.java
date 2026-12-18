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

package de.splatgames.aether.nodes.driver.build;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.EnumSet;
import java.util.SequencedCollection;
import java.util.function.BiConsumer;

/**
 * Writes a deterministic binary stream for a language-specific unit interface.
 *
 * <h2>Value format</h2>
 * Each value begins with a tag. Integers use zig-zag encoding followed by unsigned LEB128. Strings and field names use
 * strict UTF-8 prefixed by an unsigned LEB128 byte length. Booleans use one byte, byte arrays use a length and raw
 * bytes,
 * and sequences use an element count followed by values written by their callback. Lengths and counts are limited to
 * {@link Integer#MAX_VALUE}; sequences are limited to 16,777,216 elements.
 *
 * <h2>Determinism</h2>
 * {@link #writeSequence(Collection, BiConsumer)} accepts only a {@link SequencedCollection} or {@link EnumSet}. In
 * particular, {@code TreeMap.values()}, {@code Set.of(...)}, {@code HashSet}, {@code HashMap.values()}, and
 * {@code Collections.emptySet()} are rejected, including when empty. Use {@code TreeMap.sequencedValues()} when values
 * from a sorted map must be serialized.
 *
 * <h2>Exports</h2>
 * {@link #beginExport(String)} and {@link #endExport()} delimit bytes whose SHA-256 digest is recorded for later
 * fine-grained invalidation. Export names are unique and exports cannot nest.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An instance is confined to one codec call on one job thread. The element callback receives the active writer and must
 * not retain it. Every operation fails after the codec returns. The complete value stream is limited to 2,147,483,639
 * bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InterfaceCodec
 * @see InterfaceReader
 */
@ApiStatus.NonExtendable
public interface InterfaceWriter {

    /**
     * Writes a signed 64-bit integer.
     *
     * @param value value encoded with zig-zag and unsigned LEB128
     * @throws IllegalArgumentException if the total interface-size limit would be exceeded
     * @throws IllegalStateException if the writer is closed
     */
    void writeInt(final long value);

    /**
     * Writes a strict UTF-8 string.
     *
     * @param value value to encode
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the value contains an unpaired surrogate or exceeds the size limit
     * @throws IllegalStateException if the writer is closed
     */
    void writeString(@NotNull final String value);

    /**
     * Writes a boolean byte.
     *
     * @param value boolean value
     * @throws IllegalArgumentException if the total interface-size limit would be exceeded
     * @throws IllegalStateException if the writer is closed
     */
    void writeBoolean(final boolean value);

    /**
     * Writes a copied byte sequence.
     *
     * @param value bytes copied during the call
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the value or total interface exceeds the size limit
     * @throws IllegalStateException if the writer is closed
     */
    void writeBytes(@NotNull final byte @NotNull [] value);

    /**
     * Writes a named-field marker used by the matching reader.
     *
     * @param name non-empty field name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty, malformed, or exceeds the size limit
     * @throws IllegalStateException if the writer is closed
     */
    void beginField(@NotNull final String name);

    /**
     * Starts digesting bytes for one named exported interface fragment.
     *
     * @param exportName non-empty name unique within this writer
     * @throws NullPointerException if {@code exportName} is {@code null}
     * @throws IllegalArgumentException if the name is empty or duplicated
     * @throws IllegalStateException if another export is open or the writer is closed
     */
    void beginExport(@NotNull final String exportName);

    /**
     * Ends the active export and records its digest.
     *
     * @throws IllegalStateException if no export is open or the writer is closed
     */
    void endExport();

    /**
     * Writes a collection whose iteration order is part of its contract.
     *
     * @param <T> element type
     * @param values sequenced collection or enum set
     * @param element callback that writes one value through its first argument
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the collection is unordered, has more than 16,777,216 elements, or the total
     *                                  interface-size limit is exceeded
     * @throws IllegalStateException if the writer is closed
     */
    <T> void writeSequence(@NotNull final Collection<T> values,
            @NotNull final BiConsumer<InterfaceWriter, T> element);
}

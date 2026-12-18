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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.function.Function;

/**
 * Reads the deterministic binary value stream produced by an {@link InterfaceWriter}.
 *
 * <p>Every method verifies the expected tag, lengths, canonical varints, strict UTF-8, and remaining input. Malformed
 * cache bytes raise a stackless {@link InterfaceFormatException}; the build engine treats that exception as cache
 * corruption and recompiles. Sequence counts are limited to 16,777,216 elements.
 *
 * <p>An instance is confined to one codec call on one job thread. Every operation fails after the codec returns. The
 * engine also rejects trailing bytes after {@link InterfaceCodec#read(InterfaceReader)} returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InterfaceWriter
 * @see InterfaceCodec
 */
@ApiStatus.NonExtendable
public interface InterfaceReader {

    /**
     * Reads a zig-zag encoded signed 64-bit integer.
     *
     * @return decoded value
     * @throws InterfaceFormatException if the next value is absent, has another tag, or uses malformed LEB128
     * @throws IllegalStateException if the reader is closed
     */
    long readInt();

    /**
     * Reads a strict UTF-8 string.
     *
     * @return decoded text
     * @throws InterfaceFormatException if the tag, length, or UTF-8 data is malformed
     * @throws IllegalStateException if the reader is closed
     */
    @NotNull
    String readString();

    /**
     * Reads a boolean.
     *
     * @return decoded boolean
     * @throws InterfaceFormatException if the tag is wrong or the byte is not zero or one
     * @throws IllegalStateException if the reader is closed
     */
    boolean readBoolean();

    /**
     * Reads bytes into a fresh array.
     *
     * @return newly allocated bytes
     * @throws InterfaceFormatException if the tag, length, or data is malformed
     * @throws IllegalStateException if the reader is closed
     */
    byte @NotNull [] readBytes();

    /**
     * Reads and verifies a named-field marker.
     *
     * @param name expected field name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws InterfaceFormatException if the tag, field encoding, or name differs
     * @throws IllegalStateException if the reader is closed
     */
    void expectField(@NotNull final String name);

    /**
     * Reads a bounded sequence through an element callback.
     *
     * @param <T> element type
     * @param element callback that consumes one element from its reader argument
     * @return immutable elements in encoded order
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws InterfaceFormatException if the count is malformed, exceeds 16,777,216, or a callback returns
     *                                  {@code null}
     * @throws IllegalStateException if the reader is closed
     */
    @NotNull
    @Unmodifiable
    <T> List<T> readSequence(@NotNull final Function<InterfaceReader, T> element);
}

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
import org.jetbrains.annotations.Range;

/**
 * Serializes and restores the interface one unit exposes to dependents.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=interfaceCodec :
 * final InterfaceCodec<java.util.SortedMap<String, String>> codec = new InterfaceCodec<>() {
 *     @Override
 *     public void write(@NotNull final java.util.SortedMap<String, String> value,
 *             @NotNull final InterfaceWriter out) {
 *         out.beginField("entries");
 *         out.writeSequence(value.sequencedEntrySet(), (writer, entry) -> {
 *             writer.writeString(entry.getKey());
 *             writer.writeString(entry.getValue());
 *         });
 *     }
 *
 *     @NotNull
 *     @Override
 *     public java.util.SortedMap<String, String> read(@NotNull final InterfaceReader in) {
 *         in.expectField("entries");
 *         final java.util.SortedMap<String, String> result = new java.util.TreeMap<>();
 *         for (final java.util.Map.Entry<String, String> entry : in.readSequence(
 *                 reader -> java.util.Map.entry(reader.readString(), reader.readString()))) {
 *             result.put(entry.getKey(), entry.getValue());
 *         }
 *         return java.util.Collections.unmodifiableSortedMap(result);
 *     }
 *
 *     @Override
 *     public int formatVersion() {
 *         return 1;
 *     }
 * };
 * return codec;
 * }
 * <!-- @formatter:on -->
 *
 * <p>Writing must be deterministic: an equal logical interface produces identical bytes. Reading bytes written for a
 * value must describe the same interface. Dependents receive the decoded value even during a cold build, so cold and
 * cached builds observe identical codec semantics. Increment {@link #formatVersion()} whenever the representation
 * changes; the version enters action keys and interface headers.
 *
 * <p>The build may invoke one instance concurrently for different jobs. Implementations are stateless or otherwise
 * thread-safe.
 *
 * @param <I> language-specific interface type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InterfaceWriter
 * @see InterfaceReader
 */
@ApiStatus.OverrideOnly
public interface InterfaceCodec<I> {

    /**
     * Writes one interface value deterministically.
     *
     * @param value interface value
     * @param out active writer, valid only for this call
     * @throws NullPointerException if an implementation rejects a {@code null} argument
     * @throws IllegalArgumentException if a value cannot be represented by the codec
     */
    void write(@NotNull final I value, @NotNull final InterfaceWriter out);

    /**
     * Reads one interface value.
     *
     * @param in active reader, valid only for this call
     * @return decoded non-null interface
     * @throws NullPointerException if an implementation rejects a {@code null} argument
     * @throws InterfaceFormatException if encoded data is invalid for the language interface
     */
    @NotNull
    I read(@NotNull final InterfaceReader in);

    /**
     * Returns the positive serialized representation version.
     *
     * @return version that changes whenever encoding semantics change
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    int formatVersion();
}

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

package de.splatgames.aether.nodes.examples.packets;

import org.jetbrains.annotations.NotNull;

import java.nio.ByteBuffer;

/**
 * Reads the primitive leaves of one fixed packet layout.
 *
 * <p>A reader uses absolute offsets and never changes the buffer's position. Leaves appear in declaration order, depth
 * first. Unsigned values are zero-extended, signed values are sign-extended, and all results occupy one {@code long}.
 * The buffer's configured byte order controls multibyte reads.
 *
 * <h2>Thread safety</h2>
 * Reader implementations produced by {@link PacketCodecs} are immutable and thread-safe. A caller remains responsible
 * for synchronizing concurrent writes to the supplied buffer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PacketCodecs
 */
@FunctionalInterface
public interface PacketReader {

    /**
     * Reads one flattened layout at an absolute base offset.
     *
     * @param buffer caller-owned wire buffer whose position remains unchanged
     * @param offset absolute base offset of the layout
     * @return one value per primitive leaf in declaration order
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is negative or the complete layout does not fit there
     */
    @NotNull
    long[] read(@NotNull final ByteBuffer buffer, final int offset);
}

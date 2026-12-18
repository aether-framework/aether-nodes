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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.type.MemoryType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one defined WebAssembly memory at its binary offset.
 *
 * <p>Binary decoding preserves raw unsigned limit bit patterns and does not validate their semantic range. Equality is
 * by object identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedMemory {

    /**
     * Module-absolute first byte of the memory entry.
     */
    private final int offset;

    /**
     * Decoded memory type.
     */
    @NotNull
    private final MemoryType type;

    /**
     * Creates one decoder-owned immutable memory.
     *
     * @param offset the non-negative entry offset
     * @param type the decoded memory type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @ApiStatus.Internal
    public DecodedMemory(final int offset, @NotNull final MemoryType type) {
        if (offset < 0) {
            throw new IllegalArgumentException("memory offset must be non-negative: " + offset);
        }
        this.offset = offset;
        this.type = Objects.requireNonNull(type, "type");
    }

    /**
     * Returns the module-absolute first byte of the memory entry.
     *
     * @return the module-absolute first byte of the memory entry
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the decoded memory type.
     *
     * @return the decoded memory type
     */
    @NotNull
    @Contract(pure = true)
    public MemoryType type() {
        return this.type;
    }

    /**
     * Returns a bounded summary containing the memory type.
     *
     * @return a bounded summary containing the memory type
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedMemory[type=" + this.type + ']';
    }
}

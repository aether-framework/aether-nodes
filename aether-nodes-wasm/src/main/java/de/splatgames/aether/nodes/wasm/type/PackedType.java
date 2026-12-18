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

package de.splatgames.aether.nodes.wasm.type;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Enumerates packed integer storage widths in experimental WebAssembly GC aggregates.
 *
 * <p>The declaration order and set are frozen. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public enum PackedType {
    /**
     * Eight-bit packed integer storage.
     */
    I8(0x78, "i8"),
    /**
     * Sixteen-bit packed integer storage.
     */
    I16(0x77, "i16");

    /**
     * Single-byte packed storage code.
     */
    private final int byteCode;

    /**
     * WebAssembly text-format keyword.
     */
    @NotNull
    private final String text;

    /**
     * Creates one packed storage type.
     *
     * @param byteCode the unsigned binary byte
     * @param text the text-format keyword
     */
    PackedType(final int byteCode, @NotNull final String text) {
        this.byteCode = byteCode;
        this.text = text;
    }

    /**
     * Returns the unsigned binary storage-type byte.
     *
     * @return {@code 0x78} for {@link #I8} or {@code 0x77} for {@link #I16}
     */
    public int byteCode() {
        return this.byteCode;
    }

    /**
     * Returns the WebAssembly text-format keyword.
     *
     * @return {@code i8} or {@code i16}
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }
}

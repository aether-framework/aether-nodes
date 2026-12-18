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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Enumerates the standardized abstract WebAssembly heap types.
 *
 * <p>Declaration order and the permitted set are frozen. Each constant carries its signed heap-type byte and
 * text-format keyword. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum AbsHeapType implements HeapType {
    /**
     * Bottom exception heap type.
     */
    NOEXN(0x74, "noexn"),
    /**
     * Bottom function heap type.
     */
    NOFUNC(0x73, "nofunc"),
    /**
     * Bottom external heap type.
     */
    NOEXTERN(0x72, "noextern"),
    /**
     * Bottom internal heap type.
     */
    NONE(0x71, "none"),
    /**
     * Abstract function heap type.
     */
    FUNC(0x70, "func"),
    /**
     * Abstract external heap type.
     */
    EXTERN(0x6F, "extern"),
    /**
     * Top internal heap type.
     */
    ANY(0x6E, "any"),
    /**
     * Equality-comparable heap type.
     */
    EQ(0x6D, "eq"),
    /**
     * Unboxed 31-bit integer heap type.
     */
    I31(0x6C, "i31"),
    /**
     * Abstract structure heap type.
     */
    STRUCT(0x6B, "struct"),
    /**
     * Abstract array heap type.
     */
    ARRAY(0x6A, "array"),
    /**
     * Abstract exception heap type.
     */
    EXN(0x69, "exn");

    /**
     * Signed heap-type byte represented as an unsigned integer.
     */
    private final int byteCode;

    /**
     * WebAssembly text-format keyword.
     */
    @NotNull
    private final String text;

    /**
     * Creates one standardized abstract heap type.
     *
     * @param byteCode the unsigned binary byte
     * @param text the text-format keyword
     */
    AbsHeapType(final int byteCode, @NotNull final String text) {
        this.byteCode = byteCode;
        this.text = text;
    }

    /**
     * Returns the unsigned signed-LEB shorthand byte.
     *
     * @return a value from {@code 0x69} through {@code 0x74}
     */
    @Contract(pure = true)
    public int byteCode() {
        return this.byteCode;
    }

    /**
     * Returns the WebAssembly text-format keyword.
     *
     * @return the lower-case abstract heap-type name
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }
}

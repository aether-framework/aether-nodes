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

import org.jetbrains.annotations.NotNull;

/**
 * Enumerates the four WebAssembly scalar numeric value types.
 *
 * <p>The declaration order and permitted set are frozen. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum NumType implements ValType {
    /**
     * 32-bit integer values.
     */
    I32(0x7F, "i32"),
    /**
     * 64-bit integer values.
     */
    I64(0x7E, "i64"),
    /**
     * 32-bit IEEE 754 floating-point values.
     */
    F32(0x7D, "f32"),
    /**
     * 64-bit IEEE 754 floating-point values.
     */
    F64(0x7C, "f64");

    /**
     * Single-byte binary value-type code.
     */
    private final int byteCode;

    /**
     * WebAssembly text-format keyword.
     */
    @NotNull
    private final String text;

    /**
     * Creates one fixed numeric type.
     *
     * @param byteCode the unsigned binary byte
     * @param text the text-format keyword
     */
    NumType(final int byteCode, @NotNull final String text) {
        this.byteCode = byteCode;
        this.text = text;
    }

    /**
     * Returns the unsigned binary value-type byte.
     *
     * @return a value from {@code 0x7C} through {@code 0x7F}
     */
    public int byteCode() {
        return this.byteCode;
    }

    /**
     * Reports that every numeric value type has a zero default.
     *
     * @return {@code true}
     */
    @Override
    public boolean isDefaultable() {
        return true;
    }

    /**
     * Returns the WebAssembly text-format keyword.
     *
     * @return {@code i32}, {@code i64}, {@code f32} or {@code f64}
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }
}

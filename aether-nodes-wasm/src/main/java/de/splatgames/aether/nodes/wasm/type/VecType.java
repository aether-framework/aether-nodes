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
 * Enumerates WebAssembly fixed-width vector value types.
 *
 * <p>The declaration order and permitted set are frozen. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum VecType implements ValType {
    /**
     * One 128-bit SIMD vector.
     */
    V128;

    /**
     * Returns the unsigned binary value-type byte.
     *
     * @return {@code 0x7B}
     */
    public int byteCode() {
        return 0x7B;
    }

    /**
     * Reports that a vector value has an all-zero default.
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
     * @return {@code v128}
     */
    @NotNull
    @Override
    public String toString() {
        return "v128";
    }
}

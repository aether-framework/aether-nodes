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

import org.jetbrains.annotations.NotNull;

/**
 * Classifies WebAssembly imports and exports by external index space.
 *
 * <p>Each constant carries the binary external-kind byte and canonical text spelling. Additional kinds may be added in
 * later releases, so source-compatible switches require a {@code default} branch. Constants are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ExternKind {
    /**
     * Function index space.
     */
    FUNC(0x00, "func"),
    /**
     * Table index space.
     */
    TABLE(0x01, "table"),
    /**
     * Memory index space.
     */
    MEMORY(0x02, "memory"),
    /**
     * Global index space.
     */
    GLOBAL(0x03, "global"),
    /**
     * Exception-tag index space.
     */
    TAG(0x04, "tag");

    /**
     * Encoded unsigned external-kind byte.
     */
    private final int byteCode;

    /**
     * Canonical text spelling.
     */
    @NotNull
    private final String text;

    /**
     * Creates one external-kind constant.
     *
     * @param byteCode the encoded unsigned byte
     * @param text the canonical lower-case spelling
     */
    ExternKind(final int byteCode, @NotNull final String text) {
        this.byteCode = byteCode;
        this.text = text;
    }

    /**
     * Returns the binary external-kind byte.
     *
     * @return a value from zero through four
     */
    public int byteCode() {
        return this.byteCode;
    }

    /**
     * Returns the canonical WebAssembly text spelling.
     *
     * @return the lower-case kind name
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }
}

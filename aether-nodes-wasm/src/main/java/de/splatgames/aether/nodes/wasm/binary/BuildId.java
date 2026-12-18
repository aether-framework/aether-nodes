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

package de.splatgames.aether.nodes.wasm.binary;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Selects how a WebAssembly {@code build_id} custom section obtains its bytes.
 *
 * <p>The permitted set is frozen for exhaustive matching. Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface BuildId permits BuildId.Content, BuildId.Explicit {

    /**
     * Requests a content-derived identifier.
     *
     * <p>The identifier is the first 16 bytes of SHA-256 over the finished module with the identifier field replaced by
     * sixteen zero bytes. Every instance is equal and has hash zero.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Content() implements BuildId {
    }

    /**
     * Supplies exact bytes for the {@code build_id} custom section.
     *
     * <p>The byte array is copied on construction and access. Equality and hashing compare byte content. Values are
     * immutable and thread-safe.
     *
     * @param bytes the non-empty identifier bytes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Explicit(byte @NotNull [] bytes) implements BuildId {

        /**
         * Validates and snapshots the explicit identifier bytes.
         *
         * @throws NullPointerException if {@code bytes} is {@code null}
         * @throws IllegalArgumentException if {@code bytes} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Explicit {
            Objects.requireNonNull(bytes, "bytes");
            if (bytes.length == 0) {
                throw new IllegalArgumentException("an explicit build id needs at least one byte");
            }
            bytes = bytes.clone();
        }

        /**
         * Returns an independent copy of the explicit identifier.
         *
         * @return a new array containing the identifier bytes
         */
        @Override
        public byte @NotNull [] bytes() {
            return this.bytes.clone();
        }

        /**
         * Compares explicit identifiers by byte content.
         *
         * @param other the candidate value
         * @return {@code true} when both identifiers contain the same bytes
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other
                    || other instanceof final Explicit that && Arrays.equals(this.bytes, that.bytes);
        }

        /**
         * Hashes the explicit identifier bytes in order.
         *
         * @return the deterministic array-content hash
         */
        @Override
        public int hashCode() {
            return Arrays.hashCode(this.bytes);
        }

        /**
         * Returns at most the first 32 identifier bytes as lower-case hexadecimal.
         *
         * @return the bounded explicit-id rendering
         */
        @NotNull
        @Override
        public String toString() {
            final int shown = Math.min(this.bytes.length, 32);
            final String suffix = this.bytes.length > shown ? "..." : "";
            return "Explicit[" + HexFormat.of().formatHex(this.bytes, 0, shown) + suffix + "]";
        }
    }
}

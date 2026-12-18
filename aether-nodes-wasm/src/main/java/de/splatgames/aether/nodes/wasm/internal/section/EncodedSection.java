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

package de.splatgames.aether.nodes.wasm.internal.section;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Stores an implementation-owned standard-section payload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EncodedSection {

    /**
     * Standard section identifier.
     */
    private final int id;

    /**
     * Implementation-owned section payload.
     */
    private final byte @NotNull [] payload;

    /**
     * Takes ownership of one encoded payload.
     *
     * @param id standard section identifier from 1 through 13
     * @param payload owned payload bytes
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IllegalArgumentException if {@code id} is outside 1 through 13
     */
    EncodedSection(final int id, @NotNull final byte @NotNull [] payload) {
        if (id < 1 || id > 13) {
            throw new IllegalArgumentException("section id must be between 1 and 13, but was " + id);
        }
        this.id = id;
        this.payload = Objects.requireNonNull(payload, "payload");
    }

    /**
     * Returns the standard section identifier.
     *
     * @return value from 1 through 13
     */
    int id() {
        return this.id;
    }

    /**
     * Returns implementation-owned payload bytes without copying.
     *
     * @return bytes that package callers must not modify
     */
    byte @NotNull [] payload() {
        return this.payload;
    }
}

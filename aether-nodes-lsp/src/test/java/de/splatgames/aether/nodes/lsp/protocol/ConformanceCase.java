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

package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Couples one protocol type's complete and minimal samples to its 3.17 and 3.18 meta-model declarations.
 *
 * @param <T> protocol Java type
 * @param type public protocol class
 * @param structure317 3.17 structure, enumeration, or alias name
 * @param structure318 3.18 structure, enumeration, or alias name
 * @param codec explicit protocol codec
 * @param full sample populating every represented optional member
 * @param minimal sample populating only required members
 * @param omitted meta-model property names deliberately outside the represented basis, with reasons
 * @param gated top-level emitted member names that contain values introduced after 3.17 and enabled only by capability
 *              or peer version
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ConformanceCase<T>(@NotNull Class<T> type,
        @NotNull String structure317,
        @NotNull String structure318,
        @NotNull JsonCodec<T> codec,
        @NotNull T full,
        @NotNull T minimal,
        @NotNull Map<String, String> omitted,
        @NotNull Set<String> gated) {

    /**
     * Copies omission and gate metadata and rejects every null component.
     *
     * @throws NullPointerException if a component, map entry, or set element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ConformanceCase {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(structure317, "structure317");
        Objects.requireNonNull(structure318, "structure318");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(full, "full");
        Objects.requireNonNull(minimal, "minimal");
        omitted = Map.copyOf(omitted);
        gated = Set.copyOf(gated);
    }
}

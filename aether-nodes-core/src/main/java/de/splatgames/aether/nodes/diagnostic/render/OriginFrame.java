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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.Span;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes one innermost-first provenance step used by diagnostic renderers.
 *
 * <p>For {@link OriginKind#EXPANDED}, {@code site} is the non-null call site, {@code definition} is the optional
 * definition site, {@code name} identifies the expansion and {@code argument} records relocation through an argument
 * spelling or segment anchor. Frameless preprocessing and text-transform expansions do not produce a value.
 *
 * <p>For {@link OriginKind#INCLUDED}, {@code site} is the non-null directive in the parent, {@code definition} is null,
 * {@code name} is the included unit name and {@code argument} is false. For {@link OriginKind#SYNTHETIC}, {@code site}
 * is the optional cause, {@code definition} is null, {@code name} is the description and {@code argument} is false.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param kind the origin category
 * @param site the call, directive or cause span described above
 * @param definition the optional expansion definition site
 * @param name the expansion name, included-unit name or synthetic description
 * @param argument whether expanded output relocated through an argument spelling or segment anchor
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResolvedSpan#frames()
 */
public record OriginFrame(@NotNull OriginKind kind, @Nullable Span site, @Nullable Span definition,
                          @NotNull String name, boolean argument) {

    /**
     * Rejects null required components without imposing kind-specific consistency on externally constructed values.
     *
     * @throws NullPointerException if {@code kind} or {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OriginFrame {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }
}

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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Defines a named declarative or procedural token macro.
 *
 * <p>The permitted set is closed forever, so exhaustive switches are safe. Declarative body token kinds and spellings
 * are authoritative. Their spans and {@link #definition()} are optional provenance used only when they are provably
 * live in a preprocessing run's source map. Definitions are therefore safe to share across source-map lineages and
 * threads.
 *
 * <h2>Thread safety</h2>
 * Declarative definitions are immutable and thread-safe. A procedural implementation owns and documents any mutable
 * callback state it shares between runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MacroTable
 */
public sealed interface MacroDefinition permits ObjectMacro, FunctionMacro, ProceduralMacro {

    /**
     * Returns the exact case-sensitive lookup name.
     *
     * @return the non-empty macro name
     */
    @NotNull
    String name();

    /**
     * Returns optional source provenance for the complete definition.
     *
     * @return the definition span, or {@code null} when unavailable
     */
    @Nullable
    Span definition();

    /**
     * Returns the hygiene mode requested for expansion units.
     *
     * @return the non-null requested mode
     */
    @NotNull
    HygieneMode hygiene();
}

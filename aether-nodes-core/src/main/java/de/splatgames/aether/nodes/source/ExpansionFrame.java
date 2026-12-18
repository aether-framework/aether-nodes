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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one visible frame in an expansion stack.
 *
 * <p>The unit identifies the expanded output whose origin contributed the frame. The call site identifies the
 * invocation in its parent unit, while the optional definition site identifies the definition body. Assembly units of
 * kind {@link ExpansionKind#PREPROCESSED_OUTPUT} are omitted by {@link SourceMap#expansionStack(Span)}.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param unit the expanded source unit represented by the frame
 * @param name the expansion display name
 * @param kind the operation that produced the unit
 * @param callSite the invocation span in the parent unit
 * @param definitionSite the optional definition-body span
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap#expansionStack(Span)
 * @see SourceOrigin.Expanded
 */
public record ExpansionFrame(@NotNull SourceId unit, @NotNull String name, @NotNull ExpansionKind kind,
                             @NotNull Span callSite, @Nullable Span definitionSite) {

    /**
     * Validates all required expansion-frame components.
     *
     * @throws NullPointerException if {@code unit}, {@code name}, {@code kind} or {@code callSite} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExpansionFrame {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(callSite, "callSite");
    }
}

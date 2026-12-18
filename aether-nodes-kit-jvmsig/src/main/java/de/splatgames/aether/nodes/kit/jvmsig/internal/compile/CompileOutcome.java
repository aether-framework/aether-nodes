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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Transfers one internal model and its finalized diagnostics to the public result wrapper.
 *
 * @param <T> internal immutable model type
 * @param model resolved model, or {@code null} after diagnostic failure
 * @param name optional source-level declaration name
 * @param diagnostics finalized and location-sorted diagnostics
 * @param sourceMap source map needed to render diagnostics, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record CompileOutcome<T>(@Nullable T model,
        @Nullable String name,
        @NotNull DiagnosticList diagnostics,
        @Nullable SourceMap sourceMap) {

    /**
     * Validates the diagnostic batch.
     *
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalArgumentException if model presence disagrees with the diagnostic error state
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CompileOutcome {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if ((model == null) != diagnostics.hasErrors()) {
            throw new IllegalArgumentException("model must be null exactly when diagnostics contain errors");
        }
    }
}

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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries declared roots, selected units, and locationless scan diagnostics.
 *
 * <p>Roots retain declaration order. Units are grouped in that order and sorted by {@link UnitId#path()} within each
 * root. Values and collections are immutable and thread-safe.
 *
 * @param roots every declared root, including empty or unreadable roots
 * @param units accepted units in deterministic root and path order
 * @param diagnostics warnings and errors in deterministic discovery order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScanResult(@NotNull @Unmodifiable List<SourceRoot> roots,
        @NotNull @Unmodifiable List<ScannedUnit> units,
        @NotNull DiagnosticList diagnostics) {

    /**
     * Defensively copies root and unit lists.
     *
     * @throws NullPointerException if a component or list element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScanResult {
        roots = List.copyOf(Objects.requireNonNull(roots, "roots"));
        units = List.copyOf(Objects.requireNonNull(units, "units"));
        Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Reports whether the scan produced at least one error diagnostic.
     *
     * @return {@link DiagnosticList#hasErrors()}
     */
    public boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }
}

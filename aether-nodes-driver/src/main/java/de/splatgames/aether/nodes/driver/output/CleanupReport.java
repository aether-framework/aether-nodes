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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes stale files removed and cleanup problems observed while an output target finishes.
 *
 * <p>Removed paths are sorted and name only files that were actually deleted. Values are immutable and thread-safe.
 *
 * @param removed stale recorded paths successfully deleted
 * @param problems cleanup, manifest, or archive-write diagnostics
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CleanupReport(@NotNull @Unmodifiable List<OutputPath> removed,
        @NotNull DiagnosticList problems) {

    /**
     * Defensively copies removed paths and rejects null components.
     *
     * @throws NullPointerException if a component or removed path is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CleanupReport {
        removed = List.copyOf(Objects.requireNonNull(removed, "removed"));
        Objects.requireNonNull(problems, "problems");
    }
}

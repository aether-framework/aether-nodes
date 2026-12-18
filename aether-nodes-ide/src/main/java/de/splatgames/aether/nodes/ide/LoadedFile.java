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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries text returned by a {@link FileLoader} and locationless diagnostics produced while loading it.
 *
 * <p>Load diagnostics cannot name source locations because the host lineage has not assigned a unit to the loaded text
 * yet. The host anchors each diagnostic at the start of the file after it creates that unit. Labels, located notes,
 * suggestions and located trace frames are therefore rejected rather than risking source-unit aliases across lineages.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The diagnostics list is copied at construction.
 *
 * @param text the immutable loaded text; the host replaces its name with the requested path
 * @param loadDiagnostics the locationless diagnostics produced by loading or decoding the file
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileLoader
 */
public record LoadedFile(@NotNull SourceText text,
                         @NotNull @Unmodifiable List<Diagnostic> loadDiagnostics) {

    /**
     * Copies the diagnostic list and verifies that every diagnostic is locationless.
     *
     * @throws NullPointerException if a component or diagnostic element is {@code null}
     * @throws IllegalArgumentException if a diagnostic contains any source location
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LoadedFile {
        Objects.requireNonNull(text, "text");
        loadDiagnostics = List.copyOf(Objects.requireNonNull(loadDiagnostics, "loadDiagnostics"));
        int index = 0;
        for (final Diagnostic diagnostic : loadDiagnostics) {
            if (hasLocation(diagnostic)) {
                throw new IllegalArgumentException("load diagnostic " + index
                        + " has a source location; load diagnostics must be locationless");
            }
            index++;
        }
    }

    /**
     * Reports whether a diagnostic contains any source-bearing child.
     *
     * @param diagnostic the diagnostic to inspect
     * @return {@code true} when labels, located notes, suggestions or located trace frames are present
     */
    private static boolean hasLocation(@NotNull final Diagnostic diagnostic) {
        if (!diagnostic.labels().isEmpty() || !diagnostic.suggestions().isEmpty()) {
            return true;
        }
        for (final Note note : diagnostic.notes()) {
            if (note.isLocated()) {
                return true;
            }
        }
        for (final TraceFrame frame : diagnostic.trace()) {
            if (frame.span() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns a bounded loaded-file summary without rendering text or diagnostics.
     *
     * @return text length, removed-BOM length and load-diagnostic count
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "LoadedFile[length=" + this.text.length() + ", bomLength=" + this.text.bomLength()
                + ", diagnostics=" + this.loadDiagnostics.size() + "]";
    }
}

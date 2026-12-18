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

package de.splatgames.aether.nodes.ide.diagnostics;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Locates an immutable diagnostic in the virtual file system of one analysis host.
 *
 * <p>The primary {@link #file()} can differ from the file requested from
 * {@link de.splatgames.aether.nodes.ide.Analysis#diagnostics} when an include or expansion maps the diagnostic to
 * another workspace file. The half-open range and every related location use UTF-16 offsets in the target file text
 * of that analysis revision. The original diagnostic remains available for its severity, code and structured message.
 *
 * <p>The {@link #includedFrom()} chain names the include directives through which the primary file was reached,
 * innermost first. Each directive range belongs to its including workspace file. Root-file diagnostics and diagnostics
 * whose provenance cannot be mapped have an empty chain.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Both location lists are copied at construction.
 *
 * @param file the host-local target file
 * @param range the primary half-open UTF-16 range
 * @param diagnostic the original immutable diagnostic
 * @param related mapped secondary labels, located notes, trace frames and expansion sites in presentation order
 * @param includedFrom mapped include directives from innermost to outermost
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticsProvider
 */
public record FileDiagnostic(@NotNull FileId file, @NotNull TextRange range,
                             @NotNull Diagnostic diagnostic,
                             @NotNull @Unmodifiable List<RelatedLocation> related,
                             @NotNull @Unmodifiable List<FileRange> includedFrom) {

    /**
     * Validates components and copies location lists.
     *
     * @throws NullPointerException if a component or location-list element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileDiagnostic {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(diagnostic, "diagnostic");
        related = List.copyOf(Objects.requireNonNull(related, "related"));
        includedFrom = List.copyOf(Objects.requireNonNull(includedFrom, "includedFrom"));
    }

    /**
     * Creates a mapped diagnostic without include provenance.
     *
     * @param file the host-local target file
     * @param range the primary half-open UTF-16 range
     * @param diagnostic the original immutable diagnostic
     * @param related mapped related locations in presentation order
     * @throws NullPointerException if an argument or related-location element is {@code null}
     */
    public FileDiagnostic(@NotNull final FileId file, @NotNull final TextRange range,
                          @NotNull final Diagnostic diagnostic,
                          @NotNull final List<RelatedLocation> related) {
        this(file, range, diagnostic, related, List.of());
    }

    /**
     * Compares every component structurally.
     *
     * @param object the value to compare
     * @return {@code true} when every component is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof FileDiagnostic other
                && this.file.equals(other.file)
                && this.range.equals(other.range)
                && this.diagnostic.equals(other.diagnostic)
                && this.related.equals(other.related)
                && this.includedFrom.equals(other.includedFrom));
    }

    /**
     * Mixes the target location before folding the diagnostic and provenance locations.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int hash = (this.file.index() * 0x9E3779B1 + this.range.start()) * 0x85EBCA6B + this.range.end();
        hash = 31 * hash + this.diagnostic.hashCode();
        hash = 31 * hash + this.related.hashCode();
        hash = 31 * hash + this.includedFrom.hashCode();
        return hash;
    }

    /**
     * Returns a bounded location and diagnostic-shape summary.
     *
     * @return file index, range, severity and provenance-location counts
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "FileDiagnostic[file=" + this.file.index() + ", range=[" + this.range.start() + ", "
                + this.range.end() + "), severity=" + this.diagnostic.severity()
                + ", related=" + this.related.size() + ", includedFrom=" + this.includedFrom.size() + "]";
    }
}

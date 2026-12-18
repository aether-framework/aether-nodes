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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Stores one diagnostic and every source location resolved once before matching.
 *
 * <p>Sorting places valid locations by unit and offsets, followed by invalid and absent locations in collection order.
 * Note locations are resolved at the same time so child checks never repeat provenance walks.
 *
 * @param index zero-based collection index
 * @param diagnostic original immutable diagnostic
 * @param location resolved anchor location
 * @param notes resolved model notes in diagnostic order
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ActualDiagnostic(int index, @NotNull Diagnostic diagnostic, @NotNull Location location,
                        @NotNull List<ActualNote> notes) {

    /**
     * Total deterministic order required by greedy matching and reports.
     */
    static final Comparator<ActualDiagnostic> ORDER = Comparator
            .comparingInt((final ActualDiagnostic actual) ->
                    actual.location.placement == Placement.LOCATED ? 0 : 1)
            .thenComparingInt(actual -> actual.location.placement == Placement.LOCATED
                    ? actual.location.display.unit().index() : Integer.MAX_VALUE)
            .thenComparingInt(actual -> actual.location.placement == Placement.LOCATED
                    ? actual.location.display.start() : actual.index)
            .thenComparingInt(actual -> actual.location.placement == Placement.LOCATED
                    ? actual.location.display.end() : actual.index)
            .thenComparingInt(ActualDiagnostic::index);

    /**
     * Validates and freezes resolved fields.
     *
     * @throws NullPointerException if a required component or note is {@code null}
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    ActualDiagnostic {
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(location, "location");
        notes = List.copyOf(Objects.requireNonNull(notes, "notes"));
    }

    /**
     * Resolves one diagnostic anchor and all model-note locations.
     *
     * @param index zero-based collection index
     * @param diagnostic diagnostic to resolve
     * @param sources source-map lineage owning its spans
     * @return resolved immutable view
     * @throws NullPointerException if {@code diagnostic} or {@code sources} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    static ActualDiagnostic resolve(final int index, @NotNull final Diagnostic diagnostic,
                                    @NotNull final SourceMap sources) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(sources, "sources");
        final List<ActualNote> resolvedNotes = new ArrayList<>(diagnostic.notes().size());
        for (final Note note : diagnostic.notes()) {
            final Span span = note.labels().isEmpty() ? null : note.labels().getFirst().span();
            resolvedNotes.add(new ActualNote(note.message().toPlainString(), note.kind(), resolve(span, sources)));
        }
        return new ActualDiagnostic(index, diagnostic, resolve(diagnostic.anchorSpan(), sources), resolvedNotes);
    }

    /**
     * Resolves and validates one optional span without calling line-map methods on malformed offsets.
     *
     * @param span source span, or {@code null}
     * @param sources source-map lineage
     * @return classified location
     */
    @NotNull
    private static Location resolve(@Nullable final Span span, @NotNull final SourceMap sources) {
        if (span == null) {
            return Location.none();
        }
        final Span display = Provenance.resolve(span, sources).display();
        if (display == null) {
            return Location.none();
        }
        final SourceUnit unit = sources.findUnit(display.unit());
        if (unit == null) {
            return Location.none();
        }
        if (!unit.isMaterialized() || display.start() > display.end() || display.end() > unit.length()) {
            return Location.invalid(display, unit.name());
        }
        final LineColumn start = unit.text().lines().lineColumn(display.start(), ColumnUnit.CODE_POINT);
        final LineColumn end = unit.text().lines().lineColumn(display.end(), ColumnUnit.CODE_POINT);
        return new Location(display, unit.name(), Placement.LOCATED,
                start.line() + 1, start.column() + 1, end.line() + 1, end.column() + 1);
    }

    /**
     * Classifies whether a resolved span can participate in exact location matching.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Placement {

        /**
         * The display span belongs to a materialized unit and lies within its text.
         */
        LOCATED,

        /**
         * A display span exists but cannot be converted safely to source coordinates.
         */
        INVALID,

        /**
         * Provenance resolution produced no display span.
         */
        NONE
    }

    /**
     * Carries one resolved source location and precomputed code-point coordinates.
     *
     * @param display display span, or {@code null} when absent
     * @param unitName display-unit name, or {@code null} when absent
     * @param placement location classification
     * @param startLine one-based start line for located spans, otherwise zero
     * @param startColumn one-based start column for located spans, otherwise zero
     * @param endLine one-based end line for located spans, otherwise zero
     * @param endColumn one-based exclusive end column for located spans, otherwise zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Location(@Nullable Span display,
            @Nullable String unitName,
            @NotNull Placement placement,
            int startLine,
            int startColumn,
            int endLine,
            int endColumn) {

        /**
         * Validates classification-dependent fields.
         *
         * @throws NullPointerException if {@code placement} is {@code null}
         * @throws IllegalArgumentException if the fields contradict the placement
         */
        @SuppressWarnings("RequireJavadocComplete")
        Location {
            Objects.requireNonNull(placement, "placement");
            final boolean located = placement == Placement.LOCATED;
            if (located && (display == null || unitName == null || startLine < 1 || startColumn < 1
                    || endLine < 1 || endColumn < 1)) {
                throw new IllegalArgumentException("located placement requires a display span and coordinates");
            }
            if (placement == Placement.INVALID && (display == null || unitName == null)) {
                throw new IllegalArgumentException("invalid placement requires a display span and unit name");
            }
            if (!located && (startLine != 0 || startColumn != 0 || endLine != 0 || endColumn != 0)) {
                throw new IllegalArgumentException("non-located placement must use zero coordinates");
            }
        }

        /**
         * Creates an absent location.
         *
         * @return shared-shape absent location
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        static Location none() {
            return new Location(null, null, Placement.NONE, 0, 0, 0, 0);
        }

        /**
         * Creates an invalid display location without consulting its line map.
         *
         * @param display invalid display span
         * @param unitName owning unit name
         * @return invalid location
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        static Location invalid(@NotNull final Span display, @NotNull final String unitName) {
            return new Location(Objects.requireNonNull(display, "display"),
                    Objects.requireNonNull(unitName, "unitName"), Placement.INVALID, 0, 0, 0, 0);
        }
    }

    /**
     * Stores one model note with its message, kind and resolved first-label location.
     *
     * @param message plain note message
     * @param kind note or help kind
     * @param location resolved first-label location
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ActualNote(@NotNull String message, @NotNull NoteKind kind, @NotNull Location location) {

        /**
         * Validates required note fields.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        ActualNote {
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(location, "location");
        }
    }
}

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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Computes small test contexts directly as mark lists without production interning or memoization.
 *
 * <p>Property generators bound their maps to a handful of units, so recursive source walking remains safely bounded and
 * intentionally differs from the production table's explicit stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceHygiene {

    /**
     * Source map interpreted by the model.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Creates a list-based reference model.
     *
     * @param sources the generated source map
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    ReferenceHygiene(@NotNull final SourceMap sources) {
        this.sources = Objects.requireNonNull(sources, "sources");
    }

    /**
     * Computes a location's complete mark list.
     *
     * @param unit the queried live unit
     * @param offset the valid offset in the unit
     * @return an immutable root-to-leaf mark list
     */
    @NotNull
    @Unmodifiable
    List<HygieneTable.Mark> contextOf(@NotNull final SourceUnit unit, final int offset) {
        if (!(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
            return List.of();
        }
        final SegmentMap segments = expanded.segments();
        if (segments.size() == 0) {
            return List.of();
        }
        final int segment = segments.indexAt(offset);
        final Span resolvedAt = segments.resolvedAt(segment);
        final SegmentRole role = segments.role(segment);
        if (resolvedAt == null && role == SegmentRole.ARGUMENT) {
            return this.location(segments.origin(segment));
        }

        final List<HygieneTable.Mark> base;
        if (resolvedAt != null) {
            base = this.location(resolvedAt);
        } else if (role == SegmentRole.SYNTHESIZED) {
            base = List.of();
        } else {
            base = this.location(segments.origin(segment));
        }
        final Transparency transparency = Transparency.of(expanded.hygiene());
        if (transparency == null) {
            return this.location(expanded.callSite());
        }
        final List<HygieneTable.Mark> callSite = transparency == Transparency.OPAQUE
                ? List.of()
                : this.location(expanded.callSite());
        return applyMark(base, callSite, unit, transparency);
    }

    /**
     * Filters a mark list to opaque marks.
     *
     * @param marks the complete mark list
     * @return an immutable filtered list
     */
    @NotNull
    @Unmodifiable
    static List<HygieneTable.Mark> normalizeOpaque(@NotNull final List<HygieneTable.Mark> marks) {
        return marks.stream()
                .filter(mark -> mark.transparency() == Transparency.OPAQUE)
                .toList();
    }

    /**
     * Filters a mark list to opaque and semi-opaque marks.
     *
     * @param marks the complete mark list
     * @return an immutable filtered list
     */
    @NotNull
    @Unmodifiable
    static List<HygieneTable.Mark> normalizeSemiOpaque(@NotNull final List<HygieneTable.Mark> marks) {
        return marks.stream()
                .filter(mark -> mark.transparency() != Transparency.TRANSPARENT)
                .toList();
    }

    /**
     * Resolves a nullable location to its mark list.
     *
     * @param location the source location, or {@code null}
     * @return root for a missing or non-expanded location, otherwise its derived marks
     */
    @NotNull
    @Unmodifiable
    private List<HygieneTable.Mark> location(@Nullable final Span location) {
        if (location == null) {
            return List.of();
        }
        final SourceUnit unit = this.sources.findUnit(location.unit());
        if (unit == null) {
            return List.of();
        }
        return this.contextOf(unit, location.start());
    }

    /**
     * Applies one mark to list contexts with the transplantation rule.
     *
     * @param base the context being marked
     * @param callSite the expansion call-site context
     * @param expansion the expansion unit
     * @param transparency the applied transparency
     * @return a new immutable mark list
     */
    @NotNull
    @Unmodifiable
    private static List<HygieneTable.Mark> applyMark(@NotNull final List<HygieneTable.Mark> base,
            @NotNull final List<HygieneTable.Mark> callSite,
            @NotNull final SourceUnit expansion,
            @NotNull final Transparency transparency) {
        final List<HygieneTable.Mark> call = switch (transparency) {
            case OPAQUE -> List.of();
            case SEMI_OPAQUE -> normalizeOpaque(callSite);
            case TRANSPARENT -> normalizeSemiOpaque(callSite);
        };
        final ArrayList<HygieneTable.Mark> result = new ArrayList<>(call.size() + base.size() + 1);
        if (transparency != Transparency.OPAQUE && !call.isEmpty()) {
            result.addAll(call);
        }
        result.addAll(base);
        result.add(new HygieneTable.Mark(expansion.id(), transparency));
        return List.copyOf(result);
    }
}

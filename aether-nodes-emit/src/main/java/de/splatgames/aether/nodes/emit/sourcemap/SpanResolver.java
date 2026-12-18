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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves mapping spans to source units and zero-based coordinates for one export call.
 *
 * <p>Unknown, removed and no-longer-materializable units become absent origins instead of exceptions. Line maps are
 * cached by source id for the lifetime of the exporter. The cache is used only for lookup and is never iterated into
 * output, preserving deterministic source order in the writers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SpanResolver {

    /**
     * Source-map lineage against which spans are interpreted.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Whether provenance is followed to editable display source.
     */
    @NotNull
    private final SpanResolution resolution;

    /**
     * Lazily obtained line map per resolved live unit.
     */
    @NotNull
    private final Map<SourceId, LineMap> lines = new HashMap<>();

    /**
     * Creates a resolver confined to one export operation.
     *
     * @param sources the source-map lineage owning mapping ids
     * @param resolution the location selection
     * @throws NullPointerException if either argument is {@code null}
     */
    SpanResolver(@NotNull final SourceMap sources, @NotNull final SpanResolution resolution) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.resolution = Objects.requireNonNull(resolution, "resolution");
    }

    /**
     * Resolves a span start to a live source coordinate.
     *
     * @param span the mapping span whose start is requested
     * @return a resolved origin, or {@code null} when the selected location cannot be used
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @Nullable
    Origin resolve(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        final Span target;
        if (this.resolution == SpanResolution.DISPLAY) {
            target = Provenance.resolve(span, this.sources).display();
            if (target == null) {
                return null;
            }
        } else {
            target = span;
        }
        final SourceUnit unit = this.sources.findUnit(target.unit());
        if (unit == null) {
            return null;
        }
        final SourceText text;
        try {
            text = unit.text();
        } catch (final IllegalStateException _) {
            return null;
        }
        if (target.start() > text.length()) {
            return null;
        }
        final LineMap lineMap = this.lines.computeIfAbsent(unit.id(), _ -> text.lines());
        final int line = lineMap.lineOf(target.start());
        return new Origin(unit, line, target.start() - lineMap.lineStart(line));
    }

    /**
     * Holds a live source unit and a zero-based UTF-16 coordinate inside it.
     *
     * @param unit the resolved live source unit
     * @param line the zero-based source line
     * @param column the zero-based UTF-16 source column
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Origin(@NotNull SourceUnit unit, int line, int column) {
    }
}

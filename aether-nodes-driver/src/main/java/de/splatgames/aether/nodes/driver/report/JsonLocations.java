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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.render.OriginFrame;
import de.splatgames.aether.nodes.diagnostic.render.OriginKind;
import de.splatgames.aether.nodes.diagnostic.render.PathFormatter;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.ResolvedSpan;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.ToIntFunction;

/**
 * Writes JSON Lines location objects while preserving unit-number emission order.
 *
 * <p>Resolved locations, physical origin-frame locations and explicitly paired edit locations share one implementation
 * so malformed-span degradation and presumed-position handling cannot drift apart. Every unit number is requested only
 * when its {@code unit} key is emitted.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonLocations {

    /**
     * Source lineage used for live unit and provenance lookup.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Callback that presents live source-unit paths.
     */
    @NotNull
    private final PathFormatter pathFormatter;

    /**
     * Callback assigning or translating emitted unit numbers.
     */
    @NotNull
    private final ToIntFunction<SourceId> numbering;

    /**
     * Whether resolved origin frames are included.
     */
    private final boolean origins;

    /**
     * Creates one location writer with fixed formatting policy.
     *
     * @param sources source lineage
     * @param pathFormatter callback for live units
     * @param numbering output unit-number callback
     * @param origins whether to include provenance frames
     * @throws NullPointerException if a reference argument is {@code null}
     */
    JsonLocations(@NotNull final SourceMap sources,
            @NotNull final PathFormatter pathFormatter,
            @NotNull final ToIntFunction<SourceId> numbering,
            final boolean origins) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.pathFormatter = Objects.requireNonNull(pathFormatter, "pathFormatter");
        this.numbering = Objects.requireNonNull(numbering, "numbering");
        this.origins = origins;
    }

    /**
     * Writes a location after resolving its display span and provenance.
     *
     * @param json open JSON object position
     * @param span model span to resolve
     * @throws NullPointerException if an argument is {@code null}
     */
    void write(@NotNull final JsonWriter json, @NotNull final Span span) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(span, "span");
        final ResolvedSpan resolved = Provenance.resolve(span, this.sources);
        final Span display = resolved.display() == null ? span : resolved.display();
        final Span original = resolved.relocated() ? span : null;
        this.writeLocation(json, display, original, resolved.frames(), this.origins);
    }

    /**
     * Writes an editable suggestion target and an optional differing model span.
     *
     * @param json open JSON object position
     * @param target editable target span
     * @param original model span, or {@code null} when it is identical
     * @throws NullPointerException if {@code json} or {@code target} is {@code null}
     */
    void writeEdit(@NotNull final JsonWriter json, @NotNull final Span target, @Nullable final Span original) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(target, "target");
        this.writeLocation(json, target, original, java.util.List.of(), false);
    }

    /**
     * Writes an origin site physically without resolving it again or nesting provenance.
     *
     * @param json open JSON object position
     * @param span physical origin span
     * @throws NullPointerException if an argument is {@code null}
     */
    void writePhysical(@NotNull final JsonWriter json, @NotNull final Span span) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(span, "span");
        this.writeLocation(json, span, null, java.util.List.of(), false);
    }

    /**
     * Writes one location object in its fixed schema key order.
     *
     * @param json open JSON object position
     * @param span span used for physical coordinates
     * @param original optional original model span
     * @param frames resolved provenance frames
     * @param includeOrigins whether non-empty frames are emitted
     */
    private void writeLocation(@NotNull final JsonWriter json,
            @NotNull final Span span,
            @Nullable final Span original,
            @NotNull final java.util.List<OriginFrame> frames,
            final boolean includeOrigins) {
        final SourceUnit unit = this.sources.findUnit(span.unit());
        json.beginObject();
        if (unit == null || span.end() > unit.length()) {
            if (unit != null) {
                json.name("path").value(this.formatPath(unit));
            }
            json.name("unit").value(this.number(span.unit()))
                    .name("start").value(span.start())
                    .name("end").value(span.end())
                    .name("invalidSpan").value(true)
                    .endObject();
            return;
        }
        final String path = this.formatPath(unit);
        final LineMap lines = unit.text().lines();
        json.name("path").value(path)
                .name("unit").value(this.number(span.unit()))
                .name("start").value(span.start())
                .name("end").value(span.end())
                .name("line").value(incrementSaturated(lines.lineOf(span.start())))
                .name("column").value(incrementSaturated(lines.column(span.start(), ColumnUnit.CODE_POINT)))
                .name("endLine").value(incrementSaturated(lines.lineOf(span.end())))
                .name("endColumn").value(incrementSaturated(lines.column(span.end(), ColumnUnit.CODE_POINT)));
        this.writePresumed(json, unit, span.start(), path);
        if (original != null) {
            this.writeOriginal(json, original);
        }
        if (includeOrigins && !frames.isEmpty()) {
            json.name("origins").beginArray();
            for (final OriginFrame frame : frames) {
                this.writeOrigin(json, frame);
            }
            json.endArray();
        }
        json.endObject();
    }

    /**
     * Appends presumed path and line when the live unit carries line remaps.
     *
     * <p>A concurrent sweep between the live lookup and remap query omits both keys.
     *
     * @param json open location object
     * @param unit live physical unit
     * @param offset start offset
     * @param path already formatted physical path
     */
    private void writePresumed(@NotNull final JsonWriter json,
            @NotNull final SourceUnit unit,
            final int offset,
            @NotNull final String path) {
        try {
            if (this.sources.lineRemaps(unit.id()).isEmpty()) {
                return;
            }
            final PresumedPosition position = this.sources.presumedPosition(
                    unit.id(), offset, ColumnUnit.CODE_POINT);
            final String presumedPath = position.name().equals(unit.name()) ? path : position.name();
            json.name("presumedPath").value(presumedPath)
                    .name("presumedLine").value(position.line());
        } catch (final IllegalArgumentException ignored) {
            // A concurrent source-map sweep can remove the unit between the live lookup and remap query.
        }
    }

    /**
     * Appends the compact unit-and-offset form of an original span.
     *
     * @param json open location object
     * @param original model span before relocation
     */
    private void writeOriginal(@NotNull final JsonWriter json, @NotNull final Span original) {
        json.name("original").beginObject()
                .name("unit").value(this.number(original.unit()))
                .name("start").value(original.start())
                .name("end").value(original.end())
                .endObject();
    }

    /**
     * Appends one resolved provenance frame and its physical nested locations.
     *
     * @param json open origins array
     * @param frame provenance frame
     */
    private void writeOrigin(@NotNull final JsonWriter json, @NotNull final OriginFrame frame) {
        json.beginObject()
                .name("kind").value(WireNames.kebab(frame.kind()))
                .name("name").value(frame.name());
        if (frame.kind() == OriginKind.EXPANDED) {
            json.name("argument").value(frame.argument());
        }
        if (frame.site() != null) {
            json.name("site");
            this.writePhysical(json, frame.site());
        }
        if (frame.definition() != null) {
            json.name("definition");
            this.writePhysical(json, frame.definition());
        }
        json.endObject();
    }

    /**
     * Invokes the configured path callback and diagnoses a null contract violation by unit name.
     *
     * @param unit live unit to present
     * @return non-null formatted path
     * @throws NullPointerException if the callback returns {@code null}
     */
    @NotNull
    private String formatPath(@NotNull final SourceUnit unit) {
        final String result = this.pathFormatter.format(unit);
        return Objects.requireNonNull(result, "pathFormatter returned null for " + unit.name());
    }

    /**
     * Obtains one emitted unit number and rejects invalid negative callback results.
     *
     * @param unit source id at the current {@code unit} key
     * @return non-negative wire number
     * @throws IllegalStateException if the callback returns a negative value
     */
    private int number(@NotNull final SourceId unit) {
        final int number = this.numbering.applyAsInt(unit);
        if (number < 0) {
            throw new IllegalStateException("unit numbering returned " + number + " for " + unit);
        }
        return number;
    }

    /**
     * Converts a zero-based line-map coordinate to a saturated one-based wire coordinate.
     *
     * @param value non-negative zero-based coordinate
     * @return {@code value + 1}, saturated at the maximum integer
     */
    private static int incrementSaturated(final int value) {
        return value == Integer.MAX_VALUE ? Integer.MAX_VALUE : value + 1;
    }
}

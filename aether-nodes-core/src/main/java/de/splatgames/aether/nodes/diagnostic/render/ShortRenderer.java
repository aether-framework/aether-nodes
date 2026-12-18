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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.render.internal.TextSanitizer;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import java.io.IOException;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Renders one compiler-style location and headline line per diagnostic.
 *
 * <p>The standard form is {@code path:line:column: severity[code]: message}. Locationless diagnostics omit the path
 * prefix. Unknown units and invalid spans remain visible as explicit text. Messages are sanitized to one line, so line
 * terminators and bidi controls cannot alter the output structure. Optional child-note lines use the same location
 * rules. The compact form never synthesizes notes from provenance.
 *
 * <h2>Locations</h2>
 * Locations resolve through {@link Provenance}. By default, a registered source line remap supplies the presented line
 * and optional name while columns still use physical text. {@link Builder#presumedLocations(boolean)} selects physical
 * positions instead. Columns default to {@link ColumnUnit#CODE_POINT}. Paths are delegated to a
 * {@link PathFormatter}; a null callback result is rejected with a unit-identifying exception. If a concurrent source
 * map sweep removes a display unit after it is captured but before its presumed position is queried, rendering uses the
 * captured unit's physical line and column instead.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=shortRender :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port");
 * return ShortRenderer.standard().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread. Rendering uses stack-local
 * state and is linear in the headline and enabled note text, with logarithmic physical line lookup per location. No
 * cancellation overload is offered because the package has no control-module dependency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticRenderer
 * @see RawRenderer
 */
public final class ShortRenderer implements DiagnosticRenderer {

    /**
     * Shared renderer carrying every documented default.
     */
    @NotNull
    private static final ShortRenderer STANDARD = new ShortRenderer(
            ColumnUnit.CODE_POINT, false, true, PathFormatter.unitName());

    /**
     * Column unit used by both physical and presumed positions.
     */
    @NotNull
    private final ColumnUnit columnUnit;

    /**
     * Whether diagnostic note and help children receive lines.
     */
    private final boolean includeNotes;

    /**
     * Whether registered presentation-only line remaps are applied.
     */
    private final boolean presumedLocations;

    /**
     * User-supplied path presentation policy.
     */
    @NotNull
    private final PathFormatter pathFormatter;

    /**
     * Stores one immutable renderer configuration.
     *
     * @param columnUnit the source column unit
     * @param includeNotes whether child notes are rendered
     * @param presumedLocations whether line remaps are applied
     * @param pathFormatter the source-unit path formatter
     */
    private ShortRenderer(@NotNull final ColumnUnit columnUnit, final boolean includeNotes,
                          final boolean presumedLocations, @NotNull final PathFormatter pathFormatter) {
        this.columnUnit = columnUnit;
        this.includeNotes = includeNotes;
        this.presumedLocations = presumedLocations;
        this.pathFormatter = pathFormatter;
    }

    /**
     * Returns the shared renderer with code-point columns, no note lines, presumed locations and unit-name paths.
     *
     * @return the same immutable standard renderer on every call
     */
    @NotNull
    @Contract(pure = true)
    public static ShortRenderer standard() {
        return STANDARD;
    }

    /**
     * Starts an independent builder carrying the standard defaults.
     *
     * @return a new thread-confined builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Writes one headline and, when enabled, its note and help children.
     *
     * <p>Every emitted line ends in LF. The target receives each complete line as an immutable string in a separate
     * append operation; a user path formatter exception propagates before that line is written.
     *
     * @param diagnostic the immutable diagnostic to render
     * @param sources the source-map lineage that owns its spans
     * @param out the appendable receiving deterministic output
     * @throws NullPointerException if an argument is {@code null}, or the path formatter returns {@code null}
     * @throws IOException if {@code out} rejects a write
     */
    @Override
    @Blocking
    public void render(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                       @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(out, "out");

        final StringBuilder line = new StringBuilder();
        final Location location = this.location(diagnostic.anchorSpan(), sources);
        line.append(location.prefix()).append(diagnostic.severity().label());
        if (diagnostic.code() != null) {
            line.append('[').append(diagnostic.code().id()).append(']');
        }
        line.append(": ").append(TextSanitizer.sanitizeMessage(
                diagnostic.message().toPlainString(), GlyphSet.UNICODE));
        line.append(location.suffix()).append('\n');
        out.append(line.toString());

        if (this.includeNotes) {
            for (final Note note : diagnostic.notes()) {
                line.setLength(0);
                final Span noteSpan = note.isLocated()
                        ? note.labels().getFirst().span()
                        : diagnostic.anchorSpan();
                final Location noteLocation = this.location(noteSpan, sources);
                line.append(noteLocation.prefix())
                        .append(note.kind() == NoteKind.NOTE ? "note" : "help")
                        .append(": ")
                        .append(TextSanitizer.sanitizeMessage(
                                note.message().toPlainString(), GlyphSet.UNICODE))
                        .append(noteLocation.suffix())
                        .append('\n');
                out.append(line.toString());
            }
        }
    }

    /**
     * Returns a bounded summary of options that affect compact output.
     *
     * @return text such as
     *         {@code ShortRenderer[columnUnit=CODE_POINT, includeNotes=false, presumedLocations=true]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "ShortRenderer[columnUnit=" + this.columnUnit
                + ", includeNotes=" + this.includeNotes
                + ", presumedLocations=" + this.presumedLocations + "]";
    }

    /**
     * Resolves and formats the prefix and optional malformed-span suffix for one span.
     *
     * <p>A display unit captured before a concurrent sweep remains sufficient for physical positioning when the
     * presumed-position query rejects its now-removed id.
     *
     * @param span the span to locate, or {@code null} for no location
     * @param sources the owning source map
     * @return the complete prefix/suffix pair
     */
    @NotNull
    private Location location(@Nullable final Span span, @NotNull final SourceMap sources) {
        if (span == null) {
            return Location.EMPTY;
        }
        final SourceUnit originalUnit = sources.findUnit(span.unit());
        if (originalUnit == null) {
            return new Location("<unknown source " + span.unit() + ">: ",
                    " (" + span.start() + ".." + span.end() + ")");
        }
        final ResolvedSpan resolved = Provenance.resolve(span, sources);
        final Span display = resolved.display();
        if (display == null) {
            return Location.EMPTY;
        }
        final SourceUnit unit = sources.findUnit(display.unit());
        if (unit == null) {
            return new Location("<unknown source " + display.unit() + ">: ",
                    " (" + display.start() + ".." + display.end() + ")");
        }
        final String path = this.formatPath(unit);
        if (display.end() > unit.length()) {
            return new Location(path + ": ",
                    " (invalid span " + display.start() + ".." + display.end() + ")");
        }
        if (this.presumedLocations) {
            try {
                if (!sources.lineRemaps(unit.id()).isEmpty()) {
                    final PresumedPosition position = sources.presumedPosition(
                            unit.id(), display.start(), this.columnUnit);
                    final String presentedPath = position.name().equals(unit.name()) ? path : position.name();
                    return new Location(presentedPath + ':' + position.line() + ':' + position.column() + ": ", "");
                }
            } catch (final IllegalArgumentException ignored) {
                // A concurrent source-map sweep can remove the unit between the live lookup and the remap query.
            }
        }
        final LineMap lines = unit.text().lines();
        final int line = incrementSaturated(lines.lineOf(display.start()));
        final int column = incrementSaturated(lines.column(display.start(), this.columnUnit));
        return new Location(path + ':' + line + ':' + column + ": ", "");
    }

    /**
     * Invokes the configured formatter and names a callback contract violation precisely.
     *
     * @param unit the live editable unit to format
     * @return the non-null formatted path
     * @throws NullPointerException if the formatter returns {@code null}
     */
    @NotNull
    private String formatPath(@NotNull final SourceUnit unit) {
        final String result = this.pathFormatter.format(unit);
        return Objects.requireNonNull(result, "pathFormatter returned null for " + unit.name());
    }

    /**
     * Converts a zero-based non-negative position to one-based form without integer overflow.
     *
     * @param value the zero-based value
     * @return {@code value + 1}, saturated at {@link Integer#MAX_VALUE}
     */
    @Contract(pure = true)
    private static int incrementSaturated(final int value) {
        return value == Integer.MAX_VALUE ? value : value + 1;
    }

    /**
     * Holds the text placed before and after one short-renderer message.
     *
     * @param prefix the location prefix, including trailing separator when present
     * @param suffix the malformed-span suffix, including leading space when present
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Location(@NotNull String prefix, @NotNull String suffix) {

        /**
         * Shared empty location for locationless and unresolvable diagnostics.
         */
        @NotNull
        private static final Location EMPTY = new Location("", "");

        /**
         * Validates the two required text components.
         *
         * @throws NullPointerException if {@code prefix} or {@code suffix} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Location {
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(suffix, "suffix");
        }
    }

    /**
     * Builds immutable short renderers from progressively selected options.
     *
     * <p>A new builder uses code-point columns, excludes child-note lines, applies presumed line locations and uses
     * registered unit names. Builders are mutable and confined to one thread; built renderers are independent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Selected source-column unit.
         */
        @NotNull
        private ColumnUnit columnUnit = ColumnUnit.CODE_POINT;

        /**
         * Whether child note and help lines are emitted.
         */
        private boolean includeNotes;

        /**
         * Whether presentation-only line remaps are used.
         */
        private boolean presumedLocations = true;

        /**
         * Selected path presentation policy.
         */
        @NotNull
        private PathFormatter pathFormatter = PathFormatter.unitName();

        /**
         * Creates a builder carrying the documented defaults.
         */
        private Builder() {
        }

        /**
         * Selects the source column unit used in locations.
         *
         * @param unit the replacement column unit
         * @return this builder
         * @throws NullPointerException if {@code unit} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder columnUnit(@NotNull final ColumnUnit unit) {
            this.columnUnit = Objects.requireNonNull(unit, "unit");
            return this;
        }

        /**
         * Selects whether flat note and help children receive output lines.
         *
         * @param enabled {@code true} to render child lines
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder includeNotes(final boolean enabled) {
            this.includeNotes = enabled;
            return this;
        }

        /**
         * Selects presumed line-remap locations or always-physical locations.
         *
         * @param enabled {@code true} to apply registered remaps
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder presumedLocations(final boolean enabled) {
            this.presumedLocations = enabled;
            return this;
        }

        /**
         * Selects the source-unit path formatter.
         *
         * @param formatter the replacement formatter
         * @return this builder
         * @throws NullPointerException if {@code formatter} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder pathFormatter(@NotNull final PathFormatter formatter) {
            this.pathFormatter = Objects.requireNonNull(formatter, "formatter");
            return this;
        }

        /**
         * Copies the current options into a new immutable renderer.
         *
         * @return a new renderer independent from later builder changes
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public ShortRenderer build() {
            return new ShortRenderer(this.columnUnit, this.includeNotes,
                    this.presumedLocations, this.pathFormatter);
        }
    }
}

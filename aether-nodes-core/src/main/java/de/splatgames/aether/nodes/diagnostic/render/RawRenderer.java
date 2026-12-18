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
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.LabelStyle;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Renders diagnostics as a wording-independent line-oriented semantic form for tests and tools.
 *
 * <p>The header contains physical, provenance-resolved location; lower-case severity constant; optional code; and the
 * message's raw form. Indented lines then preserve label, note, suggestion, trace and tag order. Suggestions are mapped
 * atomically to editable argument spellings; an unsafe alternative becomes one {@code fix unmappable} line. Optional
 * origin lines expose the anchor's bounded provenance frames.
 *
 * <h2>Locations and escaping</h2>
 * Every displayed span resolves through {@link Provenance}, but registered presumed line remaps are never applied.
 * Lines and {@link ColumnUnit#CODE_POINT} columns are one-based and the end remains exclusive. Unknown and invalid
 * ranges use explicit stable spellings. Raw messages and replacement text use {@link Message#toRawString()} escaping,
 * including upper-case Unicode escapes for controls and lone surrogates. Location and origin-name fields remain
 * bare only when they are single raw tokens. Fields containing whitespace, quotes, backslashes or an escape-required
 * code point use the quoted {@link Message#toRawString()} representation; quoted locations contain the complete
 * location spelling and are followed directly by the header's colon when applicable.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=rawRender :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port");
 * return RawRenderer.standard().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread. Rendering is iterative and
 * linear in the diagnostic parts, with each distinct span resolved once. No cancellation overload is offered because
 * the package has no control-module dependency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticRenderer
 * @see ShortRenderer
 */
public final class RawRenderer implements DiagnosticRenderer {

    /**
     * Shared renderer carrying every documented default.
     */
    @NotNull
    private static final RawRenderer STANDARD = new RawRenderer(PathFormatter.unitName(), false);

    /**
     * User-supplied path presentation policy.
     */
    @NotNull
    private final PathFormatter pathFormatter;

    /**
     * Whether anchor provenance frames receive child lines.
     */
    private final boolean includeOrigins;

    /**
     * Stores one immutable renderer configuration.
     *
     * @param pathFormatter the source-unit path formatter
     * @param includeOrigins whether anchor origin frames are rendered
     */
    private RawRenderer(@NotNull final PathFormatter pathFormatter, final boolean includeOrigins) {
        this.pathFormatter = pathFormatter;
        this.includeOrigins = includeOrigins;
    }

    /**
     * Returns the shared renderer with unit-name paths and no origin lines.
     *
     * @return the same immutable standard renderer on every call
     */
    @NotNull
    @Contract(pure = true)
    public static RawRenderer standard() {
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
     * Writes one semantic header and all ordered child records.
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

        final StringBuilder result = new StringBuilder();
        final Map<Span, Located> locations = new HashMap<>();
        final Located anchorLocation = this.location(diagnostic.anchorSpan(), sources, locations);
        result.append(rawField(anchorLocation.text())).append(": ")
                .append(severityName(diagnostic.severity())).append(' ')
                .append(diagnostic.code() == null ? "-" : diagnostic.code().id()).append(' ')
                .append(diagnostic.message().toRawString()).append('\n');

        final Label anchor = diagnostic.anchor();
        final int anchorIndex = anchor == null ? -1 : diagnostic.labels().indexOf(anchor);
        for (int index = 0; index < diagnostic.labels().size(); index++) {
            if (index == anchorIndex) {
                continue;
            }
            final Label label = diagnostic.labels().get(index);
            result.append("  label ")
                    .append(label.style() == LabelStyle.PRIMARY ? "primary" : "secondary").append(' ')
                    .append(rawField(this.location(label.span(), sources, locations).text())).append(' ')
                    .append(label.message() == null ? "-" : label.message().toRawString()).append('\n');
        }
        for (final Note note : diagnostic.notes()) {
            final Span noteSpan = note.isLocated() ? note.labels().getFirst().span() : null;
            result.append("  ").append(note.kind() == NoteKind.NOTE ? "note" : "help").append(' ')
                    .append(rawField(this.location(noteSpan, sources, locations).text())).append(' ')
                    .append(note.message().toRawString()).append('\n');
        }
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            final Suggestion mapped = Provenance.mapToEditable(suggestion, sources);
            if (mapped == null) {
                result.append("  fix unmappable\n");
            } else {
                for (final TextEdit edit : mapped.edits()) {
                    result.append("  fix ").append(mapped.applicability().name()).append(' ')
                            .append(rawField(this.location(edit.span(), sources, locations).text())).append(' ')
                            .append(Message.text(edit.replacement()).toRawString()).append('\n');
                }
            }
        }
        for (final TraceFrame frame : diagnostic.trace()) {
            final Located location = this.location(frame.span(), sources, locations);
            result.append("  trace ").append(rawField(location.text())).append(' ')
                    .append(frame.description().toRawString()).append('\n');
        }
        for (final DiagnosticTag tag : diagnostic.tags()) {
            result.append("  tag ").append(tagName(tag)).append('\n');
        }
        if (this.includeOrigins && anchorLocation.resolved() != null) {
            for (final OriginFrame frame : anchorLocation.resolved().frames()) {
                result.append("  origin ").append(originName(frame.kind())).append(' ')
                        .append(rawField(frame.name())).append(' ')
                        .append(rawField(this.location(frame.site(), sources, locations).text())).append('\n');
            }
        }
        out.append(result);
    }

    /**
     * Returns a bounded summary of the option that affects semantic output.
     *
     * @return {@code RawRenderer[includeOrigins=false]} or the enabled equivalent
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "RawRenderer[includeOrigins=" + this.includeOrigins + "]";
    }

    /**
     * Resolves and formats one physical source location once per distinct span.
     *
     * @param span the source span, or {@code null} for the locationless sentinel
     * @param sources the owning source map
     * @param locations render-local results keyed by exact source span
     * @return the location text and reusable resolution result
     */
    @NotNull
    private Located location(@Nullable final Span span, @NotNull final SourceMap sources,
                             @NotNull final Map<Span, Located> locations) {
        if (span == null) {
            return Located.NONE;
        }
        final Located cached = locations.get(span);
        if (cached != null) {
            return cached;
        }
        final Located resolved = this.resolveLocation(span, sources);
        locations.put(span, resolved);
        return resolved;
    }

    /**
     * Computes one uncached physical source location.
     *
     * @param span the non-null source span
     * @param sources the owning source map
     * @return the location text and reusable resolution result
     */
    @NotNull
    private Located resolveLocation(@NotNull final Span span, @NotNull final SourceMap sources) {
        final SourceUnit originalUnit = sources.findUnit(span.unit());
        if (originalUnit == null) {
            return new Located("<unknown source " + span.unit() + ">:" + span.start() + ".." + span.end(), null);
        }
        final ResolvedSpan resolved = Provenance.resolve(span, sources);
        final Span display = resolved.display();
        if (display == null) {
            return new Located("-", resolved);
        }
        final SourceUnit unit = sources.findUnit(display.unit());
        if (unit == null) {
            return new Located("<unknown source " + display.unit() + ">:"
                    + display.start() + ".." + display.end(), resolved);
        }
        final String path = this.formatPath(unit);
        if (display.end() > unit.length()) {
            return new Located(path + ":(invalid span " + display.start() + ".." + display.end() + ')', resolved);
        }
        final LineMap lines = unit.text().lines();
        final int startLine = incrementSaturated(lines.lineOf(display.start()));
        final int startColumn = incrementSaturated(lines.column(display.start(), ColumnUnit.CODE_POINT));
        final int endLine = incrementSaturated(lines.lineOf(display.end()));
        final int endColumn = incrementSaturated(lines.column(display.end(), ColumnUnit.CODE_POINT));
        return new Located(path + ':' + startLine + ':' + startColumn + '-'
                + endLine + ':' + endColumn, resolved);
    }

    /**
     * Encodes one raw grammar field without letting its contents split a record into extra fields.
     *
     * <p>Simple tokens remain unquoted for readable stable output. A field containing whitespace, quotes,
     * backslashes, controls, formats, noncharacters or lone surrogates is encoded by the existing raw-message
     * convention instead. This applies to the complete computed location, not just its path portion.
     *
     * @param value the complete field value
     * @return a bare token or a quoted raw-string field
     */
    @NotNull
    @Contract(pure = true)
    private static String rawField(@NotNull final String value) {
        for (int index = 0; index < value.length();) {
            final int codePoint = value.codePointAt(index);
            if (codePoint < 0x20 || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                    || codePoint == '"' || codePoint == '\\' || TextWidth.requiresEscape(codePoint)) {
                return Message.text(value).toRawString();
            }
            index += Character.charCount(codePoint);
        }
        return value;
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
     * Converts a severity to the stable single-token raw grammar spelling.
     *
     * @param severity the severity to encode
     * @return {@code hint}, {@code info}, {@code warning}, {@code error} or {@code bug}
     */
    @NotNull
    @Contract(pure = true)
    private static String severityName(@NotNull final Severity severity) {
        return switch (severity) {
            case HINT -> "hint";
            case INFO -> "info";
            case WARNING -> "warning";
            case ERROR -> "error";
            case BUG -> "bug";
        };
    }

    /**
     * Converts a diagnostic tag to its stable raw grammar spelling.
     *
     * @param tag the tag to encode
     * @return the lower-case single-token name
     */
    @NotNull
    @Contract(pure = true)
    private static String tagName(@NotNull final DiagnosticTag tag) {
        return switch (tag) {
            case UNNECESSARY -> "unnecessary";
            case DEPRECATED -> "deprecated";
        };
    }

    /**
     * Converts a provenance kind to its stable raw grammar spelling.
     *
     * @param kind the kind to encode
     * @return {@code included}, {@code expanded} or {@code synthetic}
     */
    @NotNull
    @Contract(pure = true)
    private static String originName(@NotNull final OriginKind kind) {
        return switch (kind) {
            case INCLUDED -> "included";
            case EXPANDED -> "expanded";
            case SYNTHETIC -> "synthetic";
        };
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
     * Keeps formatted location text together with a resolution reusable for origin lines.
     *
     * @param text the complete raw location field
     * @param resolved the resolution result, or {@code null} when no lookup was possible
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Located(@NotNull String text, @Nullable ResolvedSpan resolved) {

        /**
         * Shared locationless field value.
         */
        @NotNull
        private static final Located NONE = new Located("-", null);

        /**
         * Validates the required text component.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Located {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Builds immutable raw renderers from progressively selected options.
     *
     * <p>A new builder uses registered unit names and omits origin records. Builders are mutable and confined to one
     * thread; built renderers are independent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Selected path presentation policy.
         */
        @NotNull
        private PathFormatter pathFormatter = PathFormatter.unitName();

        /**
         * Whether anchor provenance frames are emitted.
         */
        private boolean includeOrigins;

        /**
         * Creates a builder carrying the documented defaults.
         */
        private Builder() {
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
         * Selects whether anchor provenance frames receive child records.
         *
         * @param enabled {@code true} to render origin records
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder includeOrigins(final boolean enabled) {
            this.includeOrigins = enabled;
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
        public RawRenderer build() {
            return new RawRenderer(this.pathFormatter, this.includeOrigins);
        }
    }
}

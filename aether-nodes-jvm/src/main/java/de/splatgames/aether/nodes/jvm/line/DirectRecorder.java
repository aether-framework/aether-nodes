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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.CodeBuilder;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Maps display spans to physical one-based lines of one editable source unit.
 *
 * <p>Display-span resolution mirrors the few provenance and line-map operations used by the source-map writer's
 * package-private span resolver. Keeping the source unit and line map captured at construction makes every mark bounded
 * and gives one class an unambiguous physical-line namespace.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectRecorder extends LineRecorder {

    /**
     * Source lineage used for display-provenance resolution.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Editable unit whose physical lines become JVM line numbers.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Captured line map of the bound unit's immutable text.
     */
    @NotNull
    private final LineMap lines;

    /**
     * Physical-line content spans keyed by one-based line number.
     */
    @NotNull
    private final SortedMap<Integer, Span> entries = new TreeMap<>();

    /**
     * Captures the direct source unit and its immutable line map.
     *
     * @param sourceFileName the validated class-file source name
     * @param sources the lineage used to resolve display provenance
     * @param unit the editable unit bound to this mapper
     */
    DirectRecorder(@NotNull final String sourceFileName, @NotNull final SourceMap sources,
                   @NotNull final SourceUnit unit) {
        super(sourceFileName);
        this.sources = sources;
        this.unit = unit;
        this.lines = unit.text().lines();
    }

    /**
     * Resolves one mark and records the complete content span of its physical line.
     *
     * @param code the already ownership-checked builder, unused because the unit owns line calculation
     * @param span the marked source span before provenance resolution
     * @return the one-based physical line
     * @throws IllegalArgumentException if a resolved bound-unit span extends beyond the unit text
     * @throws de.splatgames.aether.nodes.jvm.internal.LineAbort if the display unit differs or the line exceeds 65,535
     */
    @Override
    int lineOf(@NotNull final CodeBuilder code, @NotNull final Span span) {
        final Span display = Provenance.resolve(span, this.sources).display();
        if (display == null || !display.unit().equals(this.unit.id())) {
            final Diagnostic diagnostic = Diagnostic.builder(
                            JvmCodes.FOREIGN_UNIT,
                            JvmCodes.FOREIGN_UNIT.template().bind(
                                    Arg.path("unit", this.foreignUnitName(span, display)),
                                    Arg.path("bound", this.unit.name())))
                    .primary(span, null)
                    .help("use synthetic line mapping with LineMapper.synthetic()")
                    .build();
            return this.abort(JvmEmitFailure.FOREIGN_UNIT, diagnostic);
        }
        if (display.end() > this.unit.length()) {
            throw new IllegalArgumentException("span " + display + " lies outside unit " + this.unit.name());
        }
        final int zeroBasedLine = this.lines.lineOf(display.start());
        final int line = zeroBasedLine + 1;
        if (line > 65_535) {
            final Diagnostic diagnostic = Diagnostic.builder(
                            JvmCodes.LINE_OUT_OF_RANGE,
                            JvmCodes.LINE_OUT_OF_RANGE.template().bind(
                                    Arg.number("line", line), Arg.path("unit", this.unit.name())))
                    .primary(span, null)
                    .help("use synthetic line mapping with LineMapper.synthetic()")
                    .build();
            return this.abort(JvmEmitFailure.LINE_OUT_OF_RANGE, diagnostic);
        }
        this.entries.putIfAbsent(line, Span.of(
                this.unit.id(), this.lines.lineStart(zeroBasedLine), this.lines.lineContentEnd(zeroBasedLine)));
        return line;
    }

    /**
     * Returns the most specific available name for a span outside the bound direct unit.
     *
     * @param original the mark before provenance resolution
     * @param display the resolved display span, or {@code null}
     * @return a live unit name or the unresolved source id spelling
     */
    @NotNull
    private String foreignUnitName(@NotNull final Span original, @Nullable final Span display) {
        final Span selected = display == null ? original : display;
        final SourceUnit foreign = this.sources.findUnit(selected.unit());
        return foreign == null ? selected.unit().toString() : foreign.name();
    }

    /**
     * Copies the deterministic physical-line mapping.
     *
     * @return a fresh ascending map
     */
    @NotNull
    @Override
    SortedMap<Integer, Span> copyEntries() {
        return new TreeMap<>(this.entries);
    }

    /**
     * Returns the factory spelling used in lifecycle errors.
     *
     * @return {@code LineMapper.direct(...)}
     */
    @NotNull
    @Override
    String factoryDisplay() {
        return "LineMapper.direct(...)";
    }

    /**
     * Returns the bound source id in a source-like factory spelling.
     *
     * @return a bounded direct factory invocation
     */
    @NotNull
    @Override
    String mapperDisplay() {
        return "LineMapper.direct(" + this.unit.id() + ")";
    }
}

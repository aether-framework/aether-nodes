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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.render.OriginFrame;
import de.splatgames.aether.nodes.diagnostic.render.OriginKind;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeCodes;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.diagnostics.RelatedLocation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Maps accumulated source-lineage diagnostics to host-local files and UTF-16 ranges.
 *
 * <p>Mapping runs while the analysis snapshot still holds the writer gate, so no concurrent apply can sweep a source
 * unit between validation and conversion. Unmappable primary spans keep the original diagnostic visible at the
 * requested file start and add {@code AN0953} immediately after it. Unmappable secondary labels, located notes, trace
 * frames, expansion sites and include directives are omitted.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DiagnosticLocator {

    /**
     * Cancellation polling interval for accumulated diagnostics.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     */
    private DiagnosticLocator() {
        throw new AssertionError("no instances");
    }

    /**
     * Maps and deterministically sorts accumulated diagnostics.
     *
     * @param accumulated diagnostics in query accumulation order
     * @param requested the file whose diagnostics were requested
     * @param environment the current host generation
     * @param cancellation the open snapshot cancellation token
     * @return an immutable list sorted by target path, range and accumulation sequence
     * @throws NullPointerException if an argument or diagnostic element is {@code null}
     * @throws IllegalArgumentException if {@code requested} is unknown
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    public static List<FileDiagnostic> map(@NotNull final List<Diagnostic> accumulated,
                                           @NotNull final FileId requested,
                                           @NotNull final HostEnvironment environment,
                                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(accumulated, "accumulated");
        Objects.requireNonNull(requested, "requested");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(cancellation, "cancellation");
        if (environment.registry().path(requested) == null) {
            throw new IllegalArgumentException("unknown file " + requested);
        }

        final TextRange fallbackRange = TextRange.of(0, 0);
        final ArrayList<LocatedDiagnostic> mapped = new ArrayList<>(accumulated.size());
        int index = 0;
        for (final Diagnostic diagnostic : accumulated) {
            Objects.requireNonNull(diagnostic, "accumulated[" + index + "]");
            if (index % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Span anchor = diagnostic.anchorSpan();
            final FileRange primary = anchor == null ? null : SpanLocator.locate(anchor, environment);
            final FileId targetFile = primary == null ? requested : primary.file();
            final TextRange targetRange = primary == null ? fallbackRange : primary.range();
            final ArrayList<RelatedLocation> related = new ArrayList<>();
            final Label anchorLabel = diagnostic.anchor();
            for (final Label label : diagnostic.labels()) {
                if (label == anchorLabel) {
                    continue;
                }
                final FileRange secondary = SpanLocator.locate(label.span(), environment);
                if (secondary != null) {
                    final String message = label.message() == null ? "" : label.message().toPlainString();
                    related.add(new RelatedLocation(secondary, message));
                }
            }
            final ArrayList<FileRange> includedFrom = new ArrayList<>();
            addExtendedLocations(diagnostic, anchor, related, includedFrom, environment);
            mapped.add(new LocatedDiagnostic(
                    new FileDiagnostic(targetFile, targetRange, diagnostic, related, includedFrom), 2L * index));
            if (anchor != null && primary == null) {
                final SourceUnit live = environment.sources().findUnit(anchor.unit());
                final String unitName = live == null ? "#" + anchor.unit().index() : live.name();
                final Diagnostic warning = Diagnostic.builder(
                        IdeCodes.UNMAPPED_LOCATION,
                        IdeCodes.UNMAPPED_LOCATION.template().bind(Arg.text("unit", unitName)))
                        .build();
                mapped.add(new LocatedDiagnostic(
                        new FileDiagnostic(requested, fallbackRange, warning, List.of()), 2L * index + 1));
            }
            index++;
        }

        mapped.sort(Comparator
                .comparing((final LocatedDiagnostic item) -> pathOf(item.diagnostic().file(), environment))
                .thenComparingInt(item -> item.diagnostic().range().start())
                .thenComparingInt(item -> item.diagnostic().range().end())
                .thenComparingLong(LocatedDiagnostic::sequence));
        final ArrayList<FileDiagnostic> result = new ArrayList<>(mapped.size());
        for (final LocatedDiagnostic item : mapped) {
            result.add(item.diagnostic());
        }
        return List.copyOf(result);
    }

    /**
     * Appends mapped note, trace, expansion and include locations without changing primary-location handling.
     *
     * @param diagnostic source diagnostic
     * @param anchor optional primary source span
     * @param related destination for related locations in presentation order
     * @param includedFrom destination for include directives in innermost-first order
     * @param environment the current host generation
     */
    private static void addExtendedLocations(@NotNull final Diagnostic diagnostic,
            @Nullable final Span anchor,
            @NotNull final List<RelatedLocation> related,
            @NotNull final List<FileRange> includedFrom,
            @NotNull final HostEnvironment environment) {
        for (final Note note : diagnostic.notes()) {
            final String kind = switch (note.kind()) {
                case NOTE -> "note";
                case HELP -> "help";
            };
            final String message = kind + ": " + note.message().toPlainString();
            for (final Label label : note.labels()) {
                addRelated(related, label.span(), message, environment);
            }
        }
        for (final TraceFrame frame : diagnostic.trace()) {
            if (frame.span() != null) {
                addRelated(related, frame.span(), frame.description().toPlainString(), environment);
            }
        }
        if (anchor == null) {
            return;
        }
        boolean reachedInclude = false;
        for (final OriginFrame frame : Provenance.resolve(anchor, environment.sources()).frames()) {
            if (frame.kind() == OriginKind.INCLUDED) {
                reachedInclude = true;
                addIncludedFrom(includedFrom, frame.site(), environment);
            } else if (!reachedInclude && frame.kind() == OriginKind.EXPANDED) {
                addRelated(related, frame.site(), "in this expansion of `" + frame.name() + "`", environment);
                if (frame.definition() != null) {
                    addRelated(related, frame.definition(),
                            "in the definition of `" + frame.name() + "`", environment);
                }
            }
        }
    }

    /**
     * Appends one mapped related location and silently drops an absent or unmappable span.
     *
     * @param related destination in presentation order
     * @param span optional source-lineage span
     * @param message text attached to the location
     * @param environment the current host generation
     */
    private static void addRelated(@NotNull final List<RelatedLocation> related, @Nullable final Span span,
                                   @NotNull final String message, @NotNull final HostEnvironment environment) {
        if (span == null) {
            return;
        }
        final FileRange located = SpanLocator.locate(span, environment);
        if (located != null) {
            related.add(new RelatedLocation(located, message));
        }
    }

    /**
     * Appends one mapped include directive and silently drops an absent or unmappable span.
     *
     * @param includedFrom destination in innermost-first order
     * @param span optional include-directive span
     * @param environment the current host generation
     */
    private static void addIncludedFrom(@NotNull final List<FileRange> includedFrom, @Nullable final Span span,
                                        @NotNull final HostEnvironment environment) {
        if (span == null) {
            return;
        }
        final FileRange located = SpanLocator.locate(span, environment);
        if (located != null) {
            includedFrom.add(located);
        }
    }

    /**
     * Resolves a registered file's path for sorting.
     *
     * @param file the registered host-local file
     * @param environment the current host generation
     * @return the canonical path spelling
     * @throws IllegalStateException if the registry is internally inconsistent
     */
    @NotNull
    private static String pathOf(@NotNull final FileId file, @NotNull final HostEnvironment environment) {
        final VfsPath path = environment.registry().path(file);
        if (path == null) {
            throw new IllegalStateException("located diagnostic names unknown file " + file);
        }
        return path.value();
    }

    /**
     * Retains accumulation sequence while diagnostics are sorted.
     *
     * @param diagnostic the mapped diagnostic
     * @param sequence twice its accumulation index, plus one for an unmapped warning
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LocatedDiagnostic(@NotNull FileDiagnostic diagnostic, long sequence) {
    }
}

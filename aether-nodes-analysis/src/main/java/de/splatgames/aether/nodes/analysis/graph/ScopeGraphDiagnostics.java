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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.AnalysisCodes;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Converts deferred-edge build outcomes into framework diagnostics at language-supplied spans.
 *
 * <p>The scope graph stores no source locations. A language associates its own spans with
 * {@link DeferredEdgeId deferred-edge ids}, inspects {@link BuildResult#unresolved()},
 * {@link BuildResult#unstable()} and {@link BuildResult#iterationLimitReached()}, and emits the corresponding helper.
 * The helpers report {@code AN0524}, {@code AN0525} and {@code AN0526}; they add no child notes.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisScopeGraphDiagnostics :
 * enum Label {
 *     PARENT,
 *     NAMED_IMPORT,
 *     STAR_IMPORT
 * }
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.mod", "import missing.*"));
 * final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
 * final ScopeId main = builder.newScope("main");
 * final Map<DeferredEdgeId, Span> sites = new HashMap<>();
 * sites.put(builder.deferredEdge(main, Label.STAR_IMPORT, view -> null), unit.span(7, 14));
 * final BuildResult<Item, Label> result = builder.build();
 * final Diagnostics diagnostics = Diagnostics.create();
 * final List<ErrorReported> proofs = new ArrayList<>();
 * for (final DeferredEdgeId edge : result.unresolved()) {
 *     proofs.add(ScopeGraphDiagnostics.unresolved(
 *             diagnostics, Objects.requireNonNull(sites.get(edge), "site"), "import"));
 * }
 * return diagnostics.finish().all().getFirst().code() + " " + proofs.size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The helpers are stateless and thread-safe. The supplied diagnostics collector remains confined to its owning thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuildResult
 */
public final class ScopeGraphDiagnostics {

    /**
     * Primary label for an unresolved target.
     */
    @NotNull
    private static final MessageTemplate UNRESOLVED_PRIMARY = MessageTemplate.of("not found");

    /**
     * Primary label for an order-dependent target.
     */
    @NotNull
    private static final MessageTemplate UNSTABLE_PRIMARY =
            MessageTemplate.of("resolves differently once all edges are added");

    /**
     * Prevents construction of the static conversion container.
     */
    private ScopeGraphDiagnostics() {
    }

    /**
     * Emits {@code AN0524} for a deferred target that did not resolve.
     *
     * @param diagnostics the open collector
     * @param site the language-supplied edge span
     * @param label the language's non-empty edge word, such as {@code import}
     * @return the non-null error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code label} is empty
     * @throws IllegalStateException if the collector is finished
     */
    @NotNull
    public static ErrorReported unresolved(@NotNull final Diagnostics diagnostics,
            @NotNull final Span site,
            @NotNull final String label) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(label, "label");
        if (label.isEmpty()) {
            throw new IllegalArgumentException("label must not be empty");
        }
        final Message headline = AnalysisCodes.UNRESOLVED_EDGE_TARGET.template().bind(Arg.text("label", label));
        final Message primary = UNRESOLVED_PRIMARY.bind();
        return diagnostics.build(AnalysisCodes.UNRESOLVED_EDGE_TARGET, site, headline)
                .primaryLabel(primary)
                .emitError();
    }

    /**
     * Emits {@code AN0525} for a deferred target that changes against the final graph.
     *
     * @param diagnostics the open collector
     * @param site the language-supplied edge span
     * @param label the language's non-empty edge word, such as {@code import}
     * @return the non-null error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code label} is empty
     * @throws IllegalStateException if the collector is finished
     */
    @NotNull
    public static ErrorReported unstable(@NotNull final Diagnostics diagnostics,
            @NotNull final Span site,
            @NotNull final String label) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(label, "label");
        if (label.isEmpty()) {
            throw new IllegalArgumentException("label must not be empty");
        }
        final Message headline = AnalysisCodes.UNSTABLE_EDGE_TARGET.template().bind(Arg.text("label", label));
        final Message primary = UNSTABLE_PRIMARY.bind();
        return diagnostics.build(AnalysisCodes.UNSTABLE_EDGE_TARGET, site, headline)
                .primaryLabel(primary)
                .emitError();
    }

    /**
     * Emits {@code AN0526} after a build stops with unresolved edges at its pass limit.
     *
     * @param diagnostics the open collector
     * @param site the language-supplied location representing the resolution phase
     * @param iterations the positive configured pass limit reached by the build
     * @return the non-null error proof
     * @throws NullPointerException if {@code diagnostics} or {@code site} is {@code null}
     * @throws IllegalArgumentException if {@code iterations} is not positive
     * @throws IllegalStateException if the collector is finished
     */
    @NotNull
    public static ErrorReported limitReached(@NotNull final Diagnostics diagnostics,
            @NotNull final Span site,
            @Range(from = 1, to = Integer.MAX_VALUE) final int iterations) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(site, "site");
        if (iterations < 1) {
            throw new IllegalArgumentException("iterations must be positive: " + iterations);
        }
        final Message headline = AnalysisCodes.RESOLUTION_NOT_CONVERGED.template().bind(
                Arg.number("iterations", iterations));
        return diagnostics.build(AnalysisCodes.RESOLUTION_NOT_CONVERGED, site, headline).emitError();
    }
}

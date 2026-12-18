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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.IdeQueries;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Emits language diagnostics for one parsed file and its tracked dependencies.
 *
 * <p>The host invokes a provider inside {@link IdeQueries#CHECK_FILE}, potentially concurrently for different files.
 * The supplied collector is owned by the query and must not be finished. Source locations use spans from the host
 * lineage, normally through {@link FeatureContext#unit()} and {@link FeatureContext#resolver()}. All changing state is
 * read through the context so incremental dependencies remain complete.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=languageFeaturesDiagnostics :
 * final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
 *         Diagnostic.warning(context.unit().span(0, 1), "first token"));
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .syntax(SYNTAX)
 *         .diagnostics(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final VfsPath path = VfsPath.of("mem:///diagnostics.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
 *     final Analysis analysis = host.snapshot();
 *     final FileId file = analysis.fileId(path);
 *     return features.supports(LanguageFeatures.Feature.DIAGNOSTICS)
 *             && analysis.diagnostics(file, Cancellation.NONE).stream().anyMatch(item ->
 *             item.range().equals(TextRange.of(0, 1))
 *                     && item.diagnostic().message().toPlainString().equals("first token"));
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Failures and cancellation</h2>
 * A runtime exception becomes {@code AN0950} after diagnostics already emitted by the provider. A cancellation
 * exception propagates only when {@link FeatureContext#cancellation()} is cancelled; one raised independently also
 * becomes {@code AN0950}. Query and cancellation exceptions from context reads must propagate unchanged and must not
 * be caught. Providers never run for missing or over-limit text.
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe. Each context and collector is confined to its individual provider call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FeatureContext
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface DiagnosticsProvider {

    /**
     * Emits diagnostics for the current file.
     *
     * @param context the active tracked feature context
     * @param diagnostics the open query-owned collector
     * @throws NullPointerException if {@code context} or {@code diagnostics} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the context cancellation is observed
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if a tracked query read fails
     */
    void diagnostics(@NotNull final FeatureContext context, @NotNull final Diagnostics diagnostics);
}

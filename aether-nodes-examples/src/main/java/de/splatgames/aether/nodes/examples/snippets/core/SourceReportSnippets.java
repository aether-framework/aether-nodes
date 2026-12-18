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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete source-diagnostic examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SourceReportSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private SourceReportSnippets() {
    }

    /**
     * Loads a source and converts its loading outcome to diagnostics.
     *
     * @param file the source file to load
     * @return plain diagnostic headlines in emission order
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static List<String> reportLoadFailure(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        // @formatter:off
        // @start region="reportLoadFailure"
        final Diagnostics diagnostics = Diagnostics.create();
        final SourceMap sources = SourceMap.create();
        final LoadResult result = SourceLoader.strict().load(file);
        switch (result) {
            case LoadResult.Loaded loaded -> {
                SourceReports.loaded(diagnostics, loaded, null);
                sources.addRoot(loaded.text(), ResourceId.file(file));
            }
            case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
        }
        return diagnostics.finish().all().stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
        // @end
        // @formatter:on
    }

    /**
     * Resolves a resource and converts every unsuccessful outcome to a diagnostic.
     *
     * @param resolver the resource resolver to query
     * @param request the resource request
     * @return plain diagnostic headlines in emission order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static List<String> reportLookupFailure(@NotNull final ResourceResolver resolver,
                                                   @NotNull final String request) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(request, "request");
        // @formatter:off
        // @start region="reportLookupFailure"
        final Diagnostics diagnostics = Diagnostics.create();
        final ResourceLookup lookup = resolver.resolve(request, null);
        if (!(lookup instanceof ResourceLookup.Found)) {
            SourceReports.lookupFailed(diagnostics, lookup, request, null);
        }
        return diagnostics.finish().all().stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
        // @end
        // @formatter:on
    }

    /**
     * Reads the heading of the explanation packaged for one source code.
     *
     * @return {@code # AN0001}
     */
    @NotNull
    public static String explainSourceCode() {
        // @formatter:off
        // @start region="explainSourceCode"
        final String explanation = Objects.requireNonNull(
                SourceCodes.CANNOT_READ.space().explanation(SourceCodes.CANNOT_READ));
        return explanation.lines().findFirst().orElseThrow();
        // @end
        // @formatter:on
    }
}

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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.include.IncludeGraph;
import de.splatgames.aether.nodes.preprocess.include.IncludeLoader;
import de.splatgames.aether.nodes.preprocess.include.IncludeNode;
import de.splatgames.aether.nodes.preprocess.include.IncludeParse;
import de.splatgames.aether.nodes.preprocess.include.IncludeRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Supplies structural include graph and cycle examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IncludeSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private IncludeSnippets() {
    }

    /**
     * Resolves a diamond-shaped in-memory include graph in deterministic order.
     *
     * @return canonical node ids followed by include-edge kinds
     */
    @NotNull
    public static String includeGraph() {
        // @formatter:off
        // @start region="includeGraph"
        final Map<String, String> files = Map.of(
                "/main.conf", "include common.conf\ninclude local.conf\n",
                "/common.conf", "",
                "/local.conf", "include common.conf\n");
        final ResourceResolver resolver = ResourceResolvers.inMemory(files);
        final IncludeLoader<Integer> loader = (unit, diagnostics, cancellation) -> {
            final String text = unit.text().asString();
            final List<IncludeRequest> requests = new ArrayList<>();
            int lineStart = 0;
            while (lineStart < text.length()) {
                cancellation.checkCancelled();
                int lineEnd = text.indexOf('\n', lineStart);
                if (lineEnd < 0) {
                    lineEnd = text.length();
                }
                if (text.startsWith("include ", lineStart)) {
                    final int requestStart = lineStart + 8;
                    requests.add(new IncludeRequest(
                            unit.span(requestStart, lineEnd),
                            text.substring(requestStart, lineEnd)));
                }
                lineStart = lineEnd + 1;
            }
            return new IncludeParse<>(requests.size(), requests);
        };
        final SourceUnit root = SourceMap.create().addRoot(
                SourceText.of("main.conf", files.get("/main.conf")),
                ResourceId.parse("mem:/main.conf"));
        final IncludeGraph<Integer> graph = IncludeGraph
                .builder(resolver, loader)
                .resolve(root, Diagnostics.create());
        return graph.nodes().stream().map(IncludeNode::resource).toList()
                + " " + graph.edges().stream().map(IncludeEdge::kind).toList();
        // @end
        // @formatter:on
    }

    /**
     * Resolves a cycle as a diagnostic and a queryable graph failure.
     *
     * @return the cycle message, include-chain note, and failure classification
     */
    @NotNull
    public static String includeCycle() {
        // @formatter:off
        // @start region="includeCycle"
        final Map<String, String> files = Map.of(
                "/a.conf", "include b.conf\n",
                "/b.conf", "include a.conf\n");
        final ResourceResolver resolver = ResourceResolvers.inMemory(files);
        final IncludeLoader<Integer> loader = (unit, diagnostics, cancellation) -> {
            final String text = unit.text().asString();
            final List<IncludeRequest> requests = new ArrayList<>();
            int lineStart = 0;
            while (lineStart < text.length()) {
                cancellation.checkCancelled();
                int lineEnd = text.indexOf('\n', lineStart);
                if (lineEnd < 0) {
                    lineEnd = text.length();
                }
                if (text.startsWith("include ", lineStart)) {
                    final int requestStart = lineStart + 8;
                    requests.add(new IncludeRequest(
                            unit.span(requestStart, lineEnd),
                            text.substring(requestStart, lineEnd)));
                }
                lineStart = lineEnd + 1;
            }
            return new IncludeParse<>(requests.size(), requests);
        };
        final SourceUnit root = SourceMap.create().addRoot(
                SourceText.of("a.conf", files.get("/a.conf")),
                ResourceId.parse("mem:/a.conf"));
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<Integer> graph = IncludeGraph
                .builder(resolver, loader)
                .resolve(root, diagnostics);
        final IncludeNode<Integer> b = Objects.requireNonNull(
                graph.node(ResourceId.parse("mem:/b.conf")));
        final IncludeRequest cycle = new IncludeRequest(b.unit().span(8, 14), "a.conf");
        final Diagnostic diagnostic = diagnostics.finish().get(0);
        return diagnostic.message().toPlainString()
                + " | " + diagnostic.notes().get(0).message().toPlainString()
                + " | " + graph.failure(cycle);
        // @end
        // @formatter:on
    }
}

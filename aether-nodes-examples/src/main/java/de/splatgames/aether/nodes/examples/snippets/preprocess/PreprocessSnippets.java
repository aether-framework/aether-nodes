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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Supplies preprocessing request and report examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PreprocessSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private PreprocessSnippets() {
    }

    /**
     * Configures the mutable collaborators for one preprocessing run.
     *
     * @return whether the request exposes the expected source map and default cancellation
     */
    @NotNull
    public static String preprocessRequest() {
        // @formatter:off
        // @start region="preprocessRequest"
        final SourceUnit root = SourceMap.create().addRoot(
                SourceText.of("main.conf", ""),
                ResourceId.parse("mem:/main.conf"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/main.conf", ""));
        final Budget budget = Budget.defaults();
        final PreprocessRequest request = PreprocessRequest
                .of(root, diagnostics)
                .withResolver(resolver)
                .withBudget(budget);
        return (request.sources() == root.map())
                + " " + (request.cancellation() == Cancellation.NONE);
        // @end
        // @formatter:on
    }

    /**
     * Builds a report whose inactive ranges are sorted independently of insertion order.
     *
     * @return the sorted inactive ranges
     */
    @NotNull
    public static String preprocessReport() {
        // @formatter:off
        // @start region="preprocessReport"
        final PreprocessReport report = PreprocessReport.builder()
                .addInactiveRange(Span.of(0, 10, 12))
                .addInactiveRange(Span.of(0, 2, 4))
                .addInclude(new IncludeEdge(
                        Span.of(0, 0, 1),
                        "common.conf",
                        ResourceId.parse("mem:/common.conf"),
                        SourceId.of(1),
                        IncludeEdgeKind.ENTERED))
                .build();
        return report.inactiveRanges().toString();
        // @end
        // @formatter:on
    }
}

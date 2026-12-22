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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves maximum-depth structural resolution is iterative on a deliberately small thread stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class IncludeGraphDeepTest {

    /**
     * Maximum bounded wait for each deep traversal thread.
     */
    private static final long JOIN_MILLIS = 60_000L;

    /**
     * Small stack size that exposes accidental Java recursion quickly.
     */
    private static final long STACK_BYTES = 256L * 1_024L;

    @Test
    @DisplayName("4,096 nested includes complete on a 256 KiB stack without overflow")
    void resolvesMaximumDepthIteratively() throws InterruptedException {
        final AtomicReference<IncludeGraph<java.util.List<String>>> result = new AtomicReference<>();
        final AtomicReference<DiagnosticList> diagnosticsResult = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final Diagnostics diagnostics = Diagnostics.create();
                result.set(resolveChain(4_096, diagnostics));
                diagnosticsResult.set(diagnostics.finish());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "include-depth-4096", STACK_BYTES);
        thread.setDaemon(true);

        thread.start();
        thread.join(JOIN_MILLIS);

        assertThat(thread.isAlive()).as("deep traversal thread must finish within the bounded wait").isFalse();
        assertThat(failure.get()).isNull();
        final IncludeGraph<java.util.List<String>> graph = result.get();
        assertThat(graph).isNotNull();
        assertThat(graph.nodes()).hasSize(4_097);
        assertThat(graph.node(ResourceId.parse("mem:/r4096"))).isNotNull();
        assertThat(graph.root()).isSameAs(graph.nodes().getLast());
        assertThat(diagnosticsResult.get()).isNotNull();
        assertThat(diagnosticsResult.get().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("the 4,097th nested include reports depth with an elided seven-note chain")
    void reportsOneBeyondMaximumDepthIteratively() throws InterruptedException {
        final AtomicReference<IncludeGraph<java.util.List<String>>> result = new AtomicReference<>();
        final AtomicReference<DiagnosticList> diagnosticsResult = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final Diagnostics diagnostics = Diagnostics.create();
                result.set(resolveChain(4_097, diagnostics));
                diagnosticsResult.set(diagnostics.finish());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "include-depth-4097", STACK_BYTES);
        thread.setDaemon(true);

        thread.start();
        thread.join(JOIN_MILLIS);

        assertThat(thread.isAlive()).as("deep traversal thread must finish within the bounded wait").isFalse();
        assertThat(failure.get()).isNull();
        final IncludeGraph<java.util.List<String>> graph = result.get();
        final DiagnosticList diagnostics = diagnosticsResult.get();
        assertThat(graph).isNotNull();
        assertThat(graph.nodes()).hasSize(4_097);
        assertThat(graph.node(ResourceId.parse("mem:/r4096"))).isNotNull();
        assertThat(graph.node(ResourceId.parse("mem:/r4097"))).isNull();
        assertThat(diagnostics).isNotNull();
        assertThat(diagnostics.all())
                .extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("AN0403");
        assertThat(diagnostics.get(0).notes()).hasSize(7);
    }

    /**
     * Resolves a generated linear chain at the maximum graph and source-map limits.
     *
     * @param includeCount the number of requests in the chain
     * @param diagnostics the open collector
     * @return the resolved graph
     */
    @NotNull
    private static IncludeGraph<java.util.List<String>> resolveChain(final int includeCount,
            @NotNull final Diagnostics diagnostics) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < includeCount; index++) {
            files.put("/r" + index, "include r" + (index + 1) + "\n");
        }
        files.put("/r" + includeCount, "");
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxIncludeDepth(4_096));
        final SourceUnit root = sources.addRoot(
                SourceText.of("r0", files.get("/r0")), ResourceId.parse("mem:/r0"));
        return IncludeGraph.builder(ResourceResolvers.inMemory(files), new LineIncludeLoader())
                .maxDepth(4_096)
                .resolve(root, diagnostics);
    }
}

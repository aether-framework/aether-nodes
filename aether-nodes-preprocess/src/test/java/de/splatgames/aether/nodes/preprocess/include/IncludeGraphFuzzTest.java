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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded structural graphs against a small independent depth-first reference walk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeGraphFuzzTest {

    /**
     * Maximum fuzz specification length retained from one input.
     */
    private static final int MAX_INPUT_CHARS = 512;

    /**
     * Relative directory containing named regression seeds.
     */
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/include/"
                    + "IncludeGraphFuzzTestInputs/resolutionIsDeterministic");

    @FuzzTest
    @DisplayName("structural resolution is total, bounded, cycle-correct, and deterministic")
    void resolutionIsDeterministic(@NotNull final FuzzedDataProvider data) {
        final String remaining = data.consumeRemainingAsAsciiString();
        final String specification = remaining.substring(0, Math.min(remaining.length(), MAX_INPUT_CHARS));
        verify(specification);
    }

    @Test
    @DisplayName("named fuzz seeds replay their intended graph shapes")
    void namedSeedsReachIntendedShapes() throws IOException {
        final FuzzRun diamond = run(readSeed("diamond"));
        final FuzzRun cycle = run(readSeed("cycle"));
        final FuzzRun self = run(readSeed("self"));
        final FuzzRun spellings = run(readSeed("spellings"));
        final FuzzRun missing = run(readSeed("missing"));
        final FuzzRun deep = run(readSeed("deep"));

        assertAll(
                () -> assertThat(diamond.graph().edges())
                        .extracting(IncludeEdge::kind)
                        .contains(IncludeEdgeKind.CACHED),
                () -> assertThat(cycle.cycleCount()).isEqualTo(1),
                () -> assertThat(self.cycleCount()).isEqualTo(1),
                () -> assertThat(spellings.graph().edges())
                        .extracting(IncludeEdge::kind)
                        .contains(IncludeEdgeKind.CACHED),
                () -> assertThat(missing.codes()).containsExactly("AN0400", "AN0404"),
                () -> assertThat(deep.graph().edges()).hasSize(7));
    }

    /**
     * Applies every invariant oracle to one bounded graph specification.
     *
     * @param specification the compact graph text
     */
    private static void verify(@NotNull final String specification) {
        final FuzzRun first = run(specification);
        final FuzzRun second = run(specification);
        final Reference reference = Reference.compute(first.files());
        final Map<SourceId, Integer> nodeIndices = new HashMap<>();
        for (int index = 0; index < first.graph().nodes().size(); index++) {
            nodeIndices.put(first.graph().nodes().get(index).unit().id(), index);
        }

        for (final IncludeNode<List<String>> node : first.graph().nodes()) {
            assertThat(first.loader().calls(node.resource().canonical())).isLessThanOrEqualTo(1);
        }
        for (final IncludeEdge edge : first.graph().edges()) {
            if (edge.kind() == IncludeEdgeKind.ENTERED) {
                final Integer child = nodeIndices.get(edge.unit());
                final Integer parent = nodeIndices.get(edge.directive().unit());
                assertThat(child).isNotNull();
                assertThat(parent).isNotNull();
                assertThat(child).isLessThan(parent);
            }
        }

        assertAll(
                () -> assertThat(first.graph().root()).isSameAs(first.graph().nodes().getLast()),
                () -> assertThat(first.cycleCount()).isEqualTo(reference.backEdges()),
                () -> assertThat(first.graph().edges()).hasSize(reference.edgeCount()),
                () -> assertThat(second.graph().edges()).isEqualTo(first.graph().edges()),
                () -> assertThat(second.messages()).isEqualTo(first.messages()));
    }

    /**
     * Resolves one compact specification on a fresh source map.
     *
     * @param specification the graph specification
     * @return graph, diagnostics, files, and loader observations
     */
    @NotNull
    private static FuzzRun run(@NotNull final String specification) {
        final Map<String, String> files = files(specification);
        final ResourceResolver resolver = ResourceResolvers.inMemory(files);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("a", files.get("/a")), ResourceId.parse("mem:/a"));
        final LineIncludeLoader loader = new LineIncludeLoader();
        final Diagnostics diagnostics = Diagnostics.create();
        final IncludeGraph<List<String>> graph = IncludeGraph.builder(resolver, loader).resolve(root, diagnostics);
        final List<Diagnostic> reported = diagnostics.finish().all();
        final List<String> messages = reported.stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
        final List<String> codes = reported.stream()
                .map(diagnostic -> diagnostic.code() == null ? "" : diagnostic.code().id())
                .toList();
        final long cycles = codes.stream().filter("AN0402"::equals).count();
        return new FuzzRun(graph, messages, codes, Math.toIntExact(cycles), files, loader);
    }

    /**
     * Decodes at most eight named file specifications into line-loader input.
     *
     * @param specification the compact form {@code a>b,c;b>a}
     * @return absolute in-memory files {@code /a} through {@code /h}
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String specification) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (char name = 'a'; name <= 'h'; name++) {
            files.put("/" + name, "");
        }
        final String[] specs = specification.split(";", -1);
        final int count = Math.min(specs.length, 8);
        for (int index = 0; index < count; index++) {
            final String spec = specs[index];
            if (spec.isEmpty()) {
                continue;
            }
            final char name = (char) ('a' + Math.floorMod(spec.charAt(0) - 'a', 8));
            final int separator = spec.indexOf('>');
            if (separator < 0 || separator == spec.length() - 1) {
                files.put("/" + name, "");
                continue;
            }
            final String requestText = spec.substring(separator + 1);
            final StringBuilder text = new StringBuilder();
            for (final String request : requestText.split(",", -1)) {
                text.append("include ").append(request).append('\n');
            }
            files.put("/" + name, text.toString());
        }
        return Map.copyOf(files);
    }

    /**
     * Parses request lines using the same line-ending grammar as the test loader, without invoking the callback.
     *
     * @param text generated file text
     * @return request strings in processing order
     */
    @NotNull
    private static List<String> requests(@NotNull final String text) {
        final List<String> requests = new ArrayList<>();
        int lineStart = 0;
        while (lineStart <= text.length()) {
            int lineEnd = lineStart;
            while (lineEnd < text.length() && text.charAt(lineEnd) != '\r' && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }
            if (text.startsWith("include ", lineStart) && lineStart + 8 <= lineEnd) {
                requests.add(text.substring(lineStart + 8, lineEnd));
            }
            if (lineEnd == text.length()) {
                break;
            }
            lineStart = lineEnd + 1;
            if (text.charAt(lineEnd) == '\r' && lineStart < text.length() && text.charAt(lineStart) == '\n') {
                lineStart++;
            }
        }
        return List.copyOf(requests);
    }

    /**
     * Reads one named regression seed with an explicit charset.
     *
     * @param name the seed file name
     * @return the exact seed text without a trailing line terminator
     * @throws IOException if the committed seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.US_ASCII).stripTrailing();
    }

    /**
     * Holds one resolved fuzz run and the observations used by invariant oracles.
     *
     * @param graph the resolved graph
     * @param messages top-level diagnostic messages in order
     * @param codes diagnostic ids in order
     * @param cycleCount the number of cycle diagnostics
     * @param files the generated in-memory files
     * @param loader the callback counter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzRun(@NotNull IncludeGraph<List<String>> graph,
            @NotNull List<String> messages,
            @NotNull List<String> codes,
            int cycleCount,
            @NotNull Map<String, String> files,
            @NotNull LineIncludeLoader loader) {
    }

    /**
     * Performs a recursive reference DFS over at most eight canonical resources.
     *
     * <p>Recursion is safe here because generated files are restricted to {@code /a} through {@code /h}; production
     * resolution remains iterative.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reference {

        /**
         * Stores the snapshot used for canonical resolution and loading.
         */
        @NotNull
        private final ResourceSnapshot snapshot;

        /**
         * Stores canonical resources on the current path.
         */
        @NotNull
        private final Set<ResourceId> active = new HashSet<>();

        /**
         * Stores canonical resources completed by the reference walk.
         */
        @NotNull
        private final Set<ResourceId> done = new HashSet<>();

        /**
         * Counts every processed include request.
         */
        private int edgeCount;

        /**
         * Counts found targets already present on the active path.
         */
        private int backEdges;

        /**
         * Creates a reference over one resolver snapshot.
         *
         * @param snapshot the deterministic in-memory snapshot
         */
        private Reference(@NotNull final ResourceSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        /**
         * Walks the root specification and returns its accumulated counters.
         *
         * @param files the generated in-memory files
         * @return the completed reference state
         */
        @NotNull
        private static Reference compute(@NotNull final Map<String, String> files) {
            final Reference reference = new Reference(ResourceResolvers.snapshot(ResourceResolvers.inMemory(files)));
            reference.walk(ResourceId.parse("mem:/a"), files.get("/a"));
            return reference;
        }

        /**
         * Walks one resource in request order.
         *
         * @param resource the current canonical resource
         * @param text the current resource text
         */
        private void walk(@NotNull final ResourceId resource, @NotNull final String text) {
            this.active.add(resource);
            for (final String request : requests(text)) {
                this.edgeCount++;
                final ResourceLookup lookup = this.snapshot.resolve(request, resource);
                if (lookup instanceof ResourceLookup.Found found) {
                    final ResourceId target = found.resource();
                    if (this.active.contains(target)) {
                        this.backEdges++;
                    } else if (!this.done.contains(target)) {
                        final LoadResult load = this.snapshot.load(target, Cancellation.NONE);
                        if (load instanceof LoadResult.Loaded loaded) {
                            this.walk(target, loaded.text().asString());
                        }
                    }
                }
            }
            this.active.remove(resource);
            this.done.add(resource);
        }

        /**
         * Returns the number of processed requests.
         *
         * @return the reference edge count
         */
        private int edgeCount() {
            return this.edgeCount;
        }

        /**
         * Returns the number of active-stack back edges.
         *
         * @return the expected cycle diagnostic count
         */
        private int backEdges() {
            return this.backEdges;
        }
    }
}

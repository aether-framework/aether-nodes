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

import de.splatgames.aether.nodes.pipeline.ArtifactKey;
import de.splatgames.aether.nodes.pipeline.ArtifactSet;
import de.splatgames.aether.nodes.pipeline.GraphPhase;
import de.splatgames.aether.nodes.pipeline.PhaseGraph;
import de.splatgames.aether.nodes.pipeline.PipelineResult;
import de.splatgames.aether.nodes.pipeline.RunOptions;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete artifact-graph examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PipelineGraphSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private PipelineGraphSnippets() {
    }

    /**
     * Runs two producer-ordered phases from a seed and reads the completed artifact set.
     *
     * @return {@code "3:[source, words, count]"}
     */
    @NotNull
    public static String graphRun() {
        // @formatter:off
        // @start region="graphRun"
        final ArtifactKey<String> source = ArtifactKey.of("source");
        final ArtifactKey<List<String>> words = ArtifactKey.of("words");
        final ArtifactKey<Integer> count = ArtifactKey.of("count");
        final GraphPhase tokenize = GraphPhase.builder("tokenize")
                .requires(source)
                .produces(words)
                .action(context -> context.produce(words, List.of(context.require(source).split("\\s+"))))
                .build();
        final GraphPhase measure = GraphPhase.builder("measure")
                .requires(words)
                .produces(count)
                .action(context -> context.produce(count, context.require(words).size()))
                .build();
        final PhaseGraph graph = PhaseGraph.builder()
                .seed(source)
                .add(measure)
                .add(tokenize)
                .build();
        final PipelineResult<ArtifactSet> result = graph.run(
                RunOptions.defaults().withSeed(source, "alpha beta gamma"));
        final ArtifactSet artifacts = result.outputOrThrow();
        return artifacts.get(count) + ":"
                + artifacts.keys().stream().map(ArtifactKey::name).toList();
        // @end
        // @formatter:on
    }

    /**
     * Captures the validation message for an unresolved graph requirement.
     *
     * @return the literal unresolved-requirement message
     */
    @NotNull
    public static String graphValidation() {
        // @formatter:off
        // @start region="graphValidation"
        final ArtifactKey<String> missing = ArtifactKey.of("missing");
        final ArtifactKey<Integer> output = ArtifactKey.of("output");
        final GraphPhase consume = GraphPhase.builder("consume")
                .requires(missing)
                .produces(output)
                .action(context -> context.produce(output, context.require(missing).length()))
                .build();
        try {
            final PhaseGraph graph = PhaseGraph.builder().add(consume).build();
            return graph.toString();
        } catch (final IllegalStateException exception) {
            return exception.getMessage();
        }
        // @end
        // @formatter:on
    }
}

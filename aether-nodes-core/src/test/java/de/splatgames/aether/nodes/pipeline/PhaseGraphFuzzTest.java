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

package de.splatgames.aether.nodes.pipeline;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded graph declarations and checks validation or topological execution invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseGraphFuzzTest {

    /**
     * Maximum generated phase count.
     */
    private static final int MAX_PHASES = 12;

    /**
     * Maximum generated artifact-key count.
     */
    private static final int MAX_KEYS = 8;

    @FuzzTest
    @DisplayName("generated graph validation preserves ordering and artifact invariants")
    void graphValidationHoldsInvariants(@NotNull final FuzzedDataProvider data) {
        final int keyCount = data.consumeInt(1, MAX_KEYS);
        final List<ArtifactKey<Integer>> keys = new ArrayList<>(keyCount);
        for (int index = 0; index < keyCount; index++) {
            keys.add(ArtifactKey.of("k" + index));
        }
        final int phaseCount = data.consumeInt(0, MAX_PHASES);
        final int[] products = new int[phaseCount];
        final int[] requirementMasks = new int[phaseCount];
        final PhaseGraph.Builder builder = PhaseGraph.builder();
        final Set<ArtifactKey<?>> seeds = new LinkedHashSet<>();
        for (int keyIndex = 0; keyIndex < keyCount; keyIndex++) {
            if (data.consumeBoolean()) {
                seeds.add(keys.get(keyIndex));
                builder.seed(keys.get(keyIndex));
            }
        }
        final List<GraphPhase> phases = new ArrayList<>(phaseCount);
        for (int phaseIndex = 0; phaseIndex < phaseCount; phaseIndex++) {
            final int productIndex = data.consumeInt(0, keyCount - 1);
            products[phaseIndex] = productIndex;
            int requirementMask = data.consumeInt(0, (1 << keyCount) - 1);
            requirementMask &= ~(1 << productIndex);
            requirementMasks[phaseIndex] = requirementMask;
            final ArtifactKey<Integer> product = keys.get(productIndex);
            final GraphPhase.Builder phaseBuilder = GraphPhase.builder("p" + phaseIndex).produces(product);
            for (int keyIndex = 0; keyIndex < keyCount; keyIndex++) {
                if ((requirementMask & (1 << keyIndex)) != 0) {
                    phaseBuilder.requires(keys.get(keyIndex));
                }
            }
            final int value = phaseIndex;
            final GraphPhase phase = phaseBuilder
                    .action(context -> context.produce(product, value))
                    .build();
            phases.add(phase);
            builder.add(phase);
        }

        final PhaseGraph graph;
        try {
            graph = builder.build();
        } catch (final IllegalStateException invalid) {
            assertThat(namesMessageCanReference(invalid.getMessage(), phases, keys)).isTrue();
            return;
        }

        assertTopologicalOrder(graph, phases, products, requirementMasks, keys);
        RunOptions options = RunOptions.defaults();
        for (final ArtifactKey<?> seed : seeds) {
            options = withIntegerSeed(options, seed);
        }
        final PipelineResult<ArtifactSet> result = graph.run(options);

        assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED);
        assertThat(result.output()).isNotNull();
        assertThat(new LinkedHashSet<>(result.output().keys())).hasSameSizeAs(result.output().keys());
        for (final ArtifactKey<?> seed : seeds) {
            assertThat(result.output().keys()).contains(seed);
        }
        for (final int product : products) {
            assertThat(result.output().keys()).contains(keys.get(product));
        }
    }

    /**
     * Checks that a validation message identifies at least one generated phase or key.
     *
     * @param message validation message
     * @param phases generated phases
     * @param keys generated keys
     * @return whether a generated stable name occurs
     */
    private static boolean namesMessageCanReference(@NotNull final String message,
                                                    @NotNull final List<GraphPhase> phases,
                                                    @NotNull final List<ArtifactKey<Integer>> keys) {
        for (final GraphPhase phase : phases) {
            if (message.contains(phase.name())) {
                return true;
            }
        }
        for (final ArtifactKey<Integer> key : keys) {
            if (message.contains(key.name())) {
                return true;
            }
        }
        return phases.isEmpty();
    }

    /**
     * Checks that every generated producer precedes each of its consumers.
     *
     * @param graph valid graph
     * @param phases insertion-order phases
     * @param products product key index per phase
     * @param requirementMasks requirement bit set per phase
     * @param keys generated keys
     */
    private static void assertTopologicalOrder(@NotNull final PhaseGraph graph,
                                               @NotNull final List<GraphPhase> phases,
                                               @NotNull final int[] products,
                                               @NotNull final int[] requirementMasks,
                                               @NotNull final List<ArtifactKey<Integer>> keys) {
        assertThat(graph.order()).containsExactlyInAnyOrderElementsOf(
                phases.stream().map(GraphPhase::name).toList());
        for (int consumer = 0; consumer < phases.size(); consumer++) {
            for (int keyIndex = 0; keyIndex < keys.size(); keyIndex++) {
                if ((requirementMasks[consumer] & (1 << keyIndex)) == 0) {
                    continue;
                }
                for (int producer = 0; producer < phases.size(); producer++) {
                    if (products[producer] == keyIndex) {
                        assertThat(graph.order().indexOf(phases.get(producer).name()))
                                .isLessThan(graph.order().indexOf(phases.get(consumer).name()));
                    }
                }
            }
        }
    }

    /**
     * Adds one generated integer seed after recovering its erased key type.
     *
     * @param options current immutable options
     * @param key generated integer key
     * @return options containing the seed value
     */
    @NotNull
    @SuppressWarnings("unchecked") // Every key in the generated seed set was created as ArtifactKey<Integer>.
    private static RunOptions withIntegerSeed(@NotNull final RunOptions options,
                                              @NotNull final ArtifactKey<?> key) {
        return options.withSeed((ArtifactKey<Integer>) key, 1);
    }
}

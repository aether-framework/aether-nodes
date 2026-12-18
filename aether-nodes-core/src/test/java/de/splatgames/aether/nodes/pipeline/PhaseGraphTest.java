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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph validation, cycle rendering and insertion-stable topological order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseGraphTest {

    @Test
    @DisplayName("diamond dependencies produce a stable topological order")
    void ordersDiamondGraph() {
        final ArtifactKey<String> a = ArtifactKey.of("a");
        final ArtifactKey<String> b = ArtifactKey.of("b");
        final ArtifactKey<String> c = ArtifactKey.of("c");
        final ArtifactKey<String> d = ArtifactKey.of("d");
        final PhaseGraph graph = PhaseGraph.builder()
                .add(phase("a", a))
                .add(phase("b", b, a))
                .add(phase("c", c, a))
                .add(phase("d", d, b, c))
                .build();

        assertThat(graph.order()).containsExactly("a", "b", "c", "d");
    }

    @Test
    @DisplayName("independent phases use insertion order as the ready tie-breaker")
    void usesInsertionOrderForTies() {
        final PhaseGraph graph = PhaseGraph.builder()
                .add(phase("b", ArtifactKey.of("b")))
                .add(phase("a", ArtifactKey.of("a")))
                .build();

        assertThat(graph.order()).containsExactly("b", "a");
    }

    @Test
    @DisplayName("build validation reports name producer seed and requirement conflicts literally")
    void validatesGraphContracts() {
        final ArtifactKey<String> shared = ArtifactKey.of("shared");
        final ArtifactKey<String> missing = ArtifactKey.of("missing");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> PhaseGraph.builder()
                                .add(phase("same", ArtifactKey.of("one")))
                                .add(phase("same", ArtifactKey.of("two"))).build())
                        .withMessage("a phase named \"same\" already exists in this graph"),
                () -> assertThatIllegalStateException().isThrownBy(() -> PhaseGraph.builder()
                                .add(phase("first", shared)).add(phase("second", shared)).build())
                        .withMessage("artifact \"shared\" is produced by both phase \"first\" and phase \"second\""),
                () -> assertThatIllegalStateException().isThrownBy(() -> PhaseGraph.builder()
                                .seed(shared).add(phase("producer", shared)).build())
                        .withMessage("artifact \"shared\" is declared as a seed and produced by phase \"producer\""),
                () -> assertThatIllegalStateException().isThrownBy(() -> PhaseGraph.builder()
                                .add(phase("consumer", ArtifactKey.of("out"), missing)).build())
                        .withMessage("phase \"consumer\" requires artifact \"missing\", which no phase produces "
                                + "and no seed declares"));
    }

    @Test
    @DisplayName("two-phase and three-phase cycles render one closed traversal")
    void rendersCycles() {
        final ArtifactKey<String> a = ArtifactKey.of("a-key");
        final ArtifactKey<String> b = ArtifactKey.of("b-key");
        final ArtifactKey<String> c = ArtifactKey.of("c-key");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> PhaseGraph.builder()
                                .add(phase("a", a, b)).add(phase("b", b, a)).build())
                        .withMessage("the phase graph contains a cycle: a -> b -> a"),
                () -> assertThatIllegalStateException().isThrownBy(() -> PhaseGraph.builder()
                                .add(phase("a", a, c))
                                .add(phase("b", b, a))
                                .add(phase("c", c, b)).build())
                        .withMessage("the phase graph contains a cycle: a -> b -> c -> a"));
    }

    @Test
    @DisplayName("empty graphs and builder reuse preserve independent seed snapshots")
    void supportsEmptyGraphAndBuilderReuse() {
        final ArtifactKey<String> firstSeed = ArtifactKey.of("first");
        final ArtifactKey<String> secondSeed = ArtifactKey.of("second");
        final PhaseGraph.Builder builder = PhaseGraph.builder().seed(firstSeed).seed(firstSeed);
        final PhaseGraph first = builder.build();
        builder.seed(secondSeed).add(phase("phase", ArtifactKey.of("out")));
        final PhaseGraph second = builder.build();

        assertAll(
                () -> assertThat(first.order()).isEmpty(),
                () -> assertThat(first.seeds()).containsExactly(firstSeed),
                () -> assertThat(first.toString()).isEqualTo("PhaseGraph[phases=[], seeds=[first]]"),
                () -> assertThat(second.order()).containsExactly("phase"),
                () -> assertThat(second.seeds()).containsExactly(firstSeed, secondSeed),
                () -> assertThatThrownBy(() -> second.seeds().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("builder methods reject null arguments by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final PhaseGraph.Builder builder = PhaseGraph.builder();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.seed(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.add(null)).withMessage("phase"));
    }

    /**
     * Creates one phase that publishes its output key after reading all requirements.
     *
     * @param name phase name
     * @param output produced key
     * @param requirements required keys
     * @return a new valid graph phase
     */
    @NotNull
    private static GraphPhase phase(@NotNull final String name,
                                    @NotNull final ArtifactKey<String> output,
                                    @NotNull final ArtifactKey<?>... requirements) {
        return GraphPhase.builder(name)
                .requires(requirements)
                .produces(output)
                .action(context -> context.produce(output, name))
                .build();
    }
}

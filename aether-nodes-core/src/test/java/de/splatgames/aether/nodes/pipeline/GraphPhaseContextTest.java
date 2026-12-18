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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph-context visibility, production declarations and lifecycle enforcement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GraphPhaseContextTest {

    @Test
    @DisplayName("requirements override seeds and undeclared prior products remain invisible")
    void resolvesVisibleArtifactsOnly() {
        final ArtifactKey<String> required = ArtifactKey.of("required");
        final ArtifactKey<String> seed = ArtifactKey.of("seed");
        final ArtifactKey<String> hidden = ArtifactKey.of("hidden");
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final Map<ArtifactKey<?>, Object> sink = new LinkedHashMap<>();
        sink.put(hidden, "prior");
        final GraphPhaseContext context = new GraphPhaseContext(
                "resolve", Diagnostics.create(), Cancellation.NONE,
                ArtifactView.fromSnapshots(Map.of(required, "product"), Map.of(required, "seed-copy", seed, "option")),
                Set.of(output), sink);

        assertAll(
                () -> assertThat(context.require(required)).isEqualTo("product"),
                () -> assertThat(context.find(seed)).isEqualTo("option"),
                () -> assertThat(context.find(hidden)).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.require(hidden))
                        .withMessage("artifact \"hidden\" is not available to phase \"resolve\": "
                                + "declare it with requires(...) or supply it as a seed"));
    }

    @Test
    @DisplayName("declared products publish once in call order")
    void producesDeclaredArtifactsOnce() {
        final ArtifactKey<String> first = ArtifactKey.of("first");
        final ArtifactKey<Integer> second = ArtifactKey.of("second");
        final Map<ArtifactKey<?>, Object> sink = new LinkedHashMap<>();
        final Set<ArtifactKey<?>> declared = new LinkedHashSet<>();
        declared.add(first);
        declared.add(second);
        final GraphPhaseContext context = context(declared, sink);

        context.produce(second, 2);
        context.produce(first, "one");

        assertAll(
                () -> assertThat(context.producedHere()).containsExactly(second, first),
                () -> assertThat(sink.keySet()).containsExactly(second, first),
                () -> assertThat(sink.get(second)).isEqualTo(2),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.produce(first, "again"))
                        .withMessage("phase \"phase\" already produced artifact \"first\""));
    }

    @Test
    @DisplayName("production rejects undeclared keys and null arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidProduction() {
        final ArtifactKey<String> declared = ArtifactKey.of("declared");
        final ArtifactKey<String> undeclared = ArtifactKey.of("other");
        final GraphPhaseContext context = context(Set.of(declared), new LinkedHashMap<>());

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> context.produce(undeclared, "value"))
                        .withMessage("phase \"phase\" may not produce artifact \"other\": "
                                + "declare it with produces(...)"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.produce(null, "value"))
                        .withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.produce(declared, null))
                        .withMessage("value"));
    }

    @Test
    @DisplayName("invalidation closes services while preserving name and whole-input metadata")
    void invalidatesContext() {
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final GraphPhaseContext context = context(Set.of(output), new LinkedHashMap<>());
        context.invalidate();

        assertAll(
                () -> assertThat(context.phaseName()).isEqualTo("phase"),
                () -> assertThat(context.unitIndex()).isEqualTo(-1),
                () -> assertThatIllegalStateException().isThrownBy(context::diagnostics)
                        .withMessage("the phase context of phase is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.find(output))
                        .withMessage("the phase context of phase is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.produce(output, "value"))
                        .withMessage("the phase context of phase is no longer valid"));
    }

    /**
     * Creates one active graph context with an empty read view.
     *
     * @param declared declared product identities
     * @param sink mutable production sink
     * @return a new active context
     */
    @NotNull
    private static GraphPhaseContext context(@NotNull final Set<ArtifactKey<?>> declared,
                                             @NotNull final Map<ArtifactKey<?>, Object> sink) {
        return new GraphPhaseContext("phase", Diagnostics.create(), Cancellation.NONE,
                ArtifactView.fromSnapshots(Map.of(), Map.of()), declared, sink);
    }
}

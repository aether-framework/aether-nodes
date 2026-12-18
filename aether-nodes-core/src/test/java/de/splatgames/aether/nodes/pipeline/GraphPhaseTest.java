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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph-phase declarations, validation order and immutable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GraphPhaseTest {

    @Test
    @DisplayName("builder defaults create a whole-input stop-on-error phase")
    void buildsWithDocumentedDefaults() {
        final ArtifactKey<String> output = ArtifactKey.of("ast");
        final GraphPhase phase = GraphPhase.builder("parse")
                .produces(output)
                .action(context -> context.produce(output, "tree"))
                .build();

        assertAll(
                () -> assertThat(phase.name()).isEqualTo("parse"),
                () -> assertThat(phase.requires()).isEmpty(),
                () -> assertThat(phase.produces()).containsExactly(output),
                () -> assertThat(phase.errorPolicy()).isSameAs(ErrorPolicy.STOP_ON_ERROR),
                () -> assertThat(phase.isPerUnit()).isFalse(),
                () -> assertThat(phase.toString()).isEqualTo(
                        "GraphPhase[name=parse, requires=[], produces=[ast], policy=STOP_ON_ERROR]"),
                () -> assertThatThrownBy(() -> phase.produces().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("requirements and products preserve first declaration order across calls")
    void preservesDeclarationOrder() {
        final ArtifactKey<String> k0 = ArtifactKey.of("k0");
        final ArtifactKey<String> k1 = ArtifactKey.of("k1");
        final ArtifactKey<String> k2 = ArtifactKey.of("k2");
        final ArtifactKey<String> k3 = ArtifactKey.of("k3");
        final ArtifactKey<String> k4 = ArtifactKey.of("k4");
        final ArtifactKey<String> p0 = ArtifactKey.of("p0");
        final ArtifactKey<String> p1 = ArtifactKey.of("p1");
        final GraphPhase phase = GraphPhase.builder("ordered")
                .requires(k0, k1, k2)
                .requires(k3, k4, k1)
                .produces(p0)
                .produces(p1, p0)
                .action(context -> {
                    context.produce(p0, "zero");
                    context.produce(p1, "one");
                })
                .build();

        assertAll(
                () -> assertThat(phase.requires()).containsExactly(k0, k1, k2, k3, k4),
                () -> assertThat(phase.produces()).containsExactly(p0, p1));
    }

    @Test
    @DisplayName("builder validation reports the first contract violation literally")
    void validatesBuildContracts() {
        final ArtifactKey<String> key = ArtifactKey.of("ast");
        final ArtifactKey<String> other = ArtifactKey.of("symbols");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> GraphPhase.builder("parse").build())
                        .withMessage("phase \"parse\" has no action; call action(...) or use GraphPhase.forEach"),
                () -> assertThatIllegalStateException().isThrownBy(() -> GraphPhase.builder("parse")
                                .action(context -> { }).build())
                        .withMessage("phase \"parse\" produces nothing; declare at least one artifact with "
                                + "produces(...)"),
                () -> assertThatIllegalStateException().isThrownBy(() -> GraphPhase.builder("parse")
                                .requires(key).produces(key).action(context -> { }).build())
                        .withMessage("phase \"parse\" both requires and produces artifact \"ast\""),
                () -> assertThatIllegalStateException().isThrownBy(() -> GraphPhase.builder("parse")
                                .produces(key).dumper(other, (artifact, out) -> out.append(artifact))
                                .action(context -> context.produce(key, "tree")).build())
                        .withMessage("phase \"parse\" has a dumper for artifact \"symbols\", "
                                + "which it does not produce"));
    }

    @Test
    @DisplayName("builder remains reusable and returns independent snapshots")
    void reusesBuilderIndependently() {
        final ArtifactKey<String> firstKey = ArtifactKey.of("first");
        final ArtifactKey<String> secondKey = ArtifactKey.of("second");
        final GraphPhase.Builder builder = GraphPhase.builder("phase")
                .produces(firstKey)
                .action(context -> context.produce(firstKey, "one"));
        final GraphPhase first = builder.build();
        builder.produces(secondKey).errorPolicy(ErrorPolicy.CONTINUE)
                .action(context -> {
                    context.produce(firstKey, "one");
                    context.produce(secondKey, "two");
                });
        final GraphPhase second = builder.build();

        assertAll(
                () -> assertThat(first.produces()).containsExactly(firstKey),
                () -> assertThat(first.errorPolicy()).isSameAs(ErrorPolicy.STOP_ON_ERROR),
                () -> assertThat(second.produces()).containsExactly(firstKey, secondKey),
                () -> assertThat(second.errorPolicy()).isSameAs(ErrorPolicy.CONTINUE));
    }

    @Test
    @DisplayName("forEach declares one input and output and rejects one identity in both roles")
    void createsPerUnitPhase() {
        final ArtifactKey<List<String>> input = ArtifactKey.of("input");
        final ArtifactKey<List<Integer>> output = ArtifactKey.of("output");
        final GraphPhase phase = GraphPhase.forEach("length", input, output,
                (context, value) -> value.length());
        final ArtifactKey<List<String>> same = ArtifactKey.of("same");

        assertAll(
                () -> assertThat(phase.requires()).containsExactly(input),
                () -> assertThat(phase.produces()).containsExactly(output),
                () -> assertThat(phase.isPerUnit()).isTrue(),
                () -> assertThat(phase.errorPolicy()).isSameAs(ErrorPolicy.STOP_ON_ERROR),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GraphPhase.forEach("same", same, same,
                                (context, value) -> value))
                        .withMessage("phase \"same\" both requires and produces artifact \"same\""));
    }

    @Test
    @DisplayName("factories and builder methods reject null and blank arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidArguments() {
        final ArtifactKey<String> key = ArtifactKey.of("key");
        final GraphPhase.Builder builder = GraphPhase.builder("phase");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GraphPhase.builder(null))
                        .withMessage("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> GraphPhase.builder(" \t"))
                        .withMessage("phase name must not be blank"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.requires((ArtifactKey<?>[]) null))
                        .withMessage("keys"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.requires(key, null))
                        .withMessage("keys[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.produces((ArtifactKey<?>[]) null))
                        .withMessage("keys"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.produces(key, null))
                        .withMessage("keys[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.errorPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.dumper(null,
                                (artifact, out) -> { }))
                        .withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.dumper(key, null))
                        .withMessage("dumper"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.action(null))
                        .withMessage("action"),
                () -> assertThatNullPointerException().isThrownBy(() -> GraphPhase.forEach(
                                null, ArtifactKey.of("in"), ArtifactKey.of("out"),
                                (context, value) -> value))
                        .withMessage("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> GraphPhase.forEach(
                                " ", ArtifactKey.of("in"), ArtifactKey.of("out"),
                                (context, value) -> value))
                        .withMessage("phase name must not be blank"),
                () -> assertThatNullPointerException().isThrownBy(() -> GraphPhase.forEach(
                                "phase", null, ArtifactKey.of("out"), (context, value) -> value))
                        .withMessage("in"),
                () -> assertThatNullPointerException().isThrownBy(() -> GraphPhase.forEach(
                                "phase", ArtifactKey.of("in"), null, (context, value) -> value))
                        .withMessage("out"),
                () -> assertThatNullPointerException().isThrownBy(() -> GraphPhase.forEach(
                                "phase", ArtifactKey.of("in"), ArtifactKey.of("out"), null))
                        .withMessage("function"));
    }
}

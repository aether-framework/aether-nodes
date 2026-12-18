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

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable phase descriptors, defaults and name validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseTest {

    @Test
    @DisplayName("factory defaults describe one whole-input stop-on-error phase")
    void usesDocumentedDefaults() {
        final Phase<String, Integer> phase = Phase.of("measure", (context, input) -> input.length());

        assertAll(
                () -> assertThat(phase.name()).isEqualTo("measure"),
                () -> assertThat(phase.errorPolicy()).isSameAs(ErrorPolicy.STOP_ON_ERROR),
                () -> assertThat(phase.dumper()).isNull(),
                () -> assertThat(phase.isPerUnit()).isFalse(),
                () -> assertThat(phase.toString())
                        .isEqualTo("Phase[name=measure, perUnit=false, policy=STOP_ON_ERROR, dumper=none]"));
    }

    @Test
    @DisplayName("forEach creates a per-unit list phase and copy methods preserve its mode")
    void createsPerUnitPhase() {
        final PhaseFunction<String, Integer> function = (context, input) -> input.length();
        final Phase<List<String>, List<Integer>> original = Phase.forEach("measure", function);
        final Phase<List<String>, List<Integer>> copied = original
                .withErrorPolicy(ErrorPolicy.CONTINUE)
                .withDumper((artifact, out) -> out.append(artifact.toString()));

        assertAll(
                () -> assertThat(original.isPerUnit()).isTrue(),
                () -> assertThat(original.unitFunction()).isSameAs(function),
                () -> assertThat(copied.isPerUnit()).isTrue(),
                () -> assertThat(copied.unitFunction()).isSameAs(function),
                () -> assertThat(copied.toString())
                        .isEqualTo("Phase[name=measure, perUnit=true, policy=CONTINUE, dumper=present]"));
    }

    @Test
    @DisplayName("copy methods replace one setting without changing the receiver")
    void copiesIndependentSettings() {
        final PhaseFunction<String, Integer> function = (context, input) -> input.length();
        final ArtifactDumper<Integer> firstDumper = (artifact, out) -> out.append(Integer.toString(artifact));
        final ArtifactDumper<Integer> secondDumper = (artifact, out) -> out.append("value=").append(
                Integer.toString(artifact));
        final Phase<String, Integer> original = Phase.of("measure", function);
        final Phase<String, Integer> continued = original.withErrorPolicy(ErrorPolicy.CONTINUE);
        final Phase<String, Integer> dumped = continued.withDumper(firstDumper);
        final Phase<String, Integer> replaced = dumped.withDumper(secondDumper);

        assertAll(
                () -> assertThat(original.errorPolicy()).isSameAs(ErrorPolicy.STOP_ON_ERROR),
                () -> assertThat(original.dumper()).isNull(),
                () -> assertThat(continued.errorPolicy()).isSameAs(ErrorPolicy.CONTINUE),
                () -> assertThat(continued.dumper()).isNull(),
                () -> assertThat(dumped.dumper()).isSameAs(firstDumper),
                () -> assertThat(replaced.dumper()).isSameAs(secondDumper),
                () -> assertThat(replaced.function()).isSameAs(function),
                () -> assertThat(replaced.toString())
                        .isEqualTo("Phase[name=measure, perUnit=false, policy=CONTINUE, dumper=present]"));
    }

    @Test
    @DisplayName("factory and copy methods reject null arguments by parameter name")
    void rejectsNullArguments() {
        final Phase<String, String> phase = Phase.of("p", (context, input) -> input);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Phase.of(null, (context, input) -> input)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Phase.<String, String>of("p", null)).withMessage("function"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Phase.forEach(null, (context, input) -> input)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Phase.<String, String>forEach("p", null)).withMessage("function"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> phase.withErrorPolicy(null)).withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> phase.withDumper(null)).withMessage("dumper"));
    }

    @Test
    @DisplayName("factory rejects blank names but accepts a non-breaking space")
    void validatesBlankness() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Phase.of("", (context, input) -> input))
                        .withMessage("phase name must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Phase.of(" \t", (context, input) -> input))
                        .withMessage("phase name must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Phase.forEach(" \t", (context, input) -> input))
                        .withMessage("phase name must not be blank"),
                () -> assertThat(Phase.of(" ", (context, input) -> input).name()).isEqualTo(" "));
    }

    @Test
    @DisplayName("descriptors with equal names and callbacks still compare by identity")
    void usesIdentityEquality() {
        final PhaseFunction<String, String> function = (context, input) -> input;
        final Phase<String, String> first = Phase.of("p", function);
        final Phase<String, String> second = Phase.of("p", function);

        assertThat(first).isNotEqualTo(second);
    }
}

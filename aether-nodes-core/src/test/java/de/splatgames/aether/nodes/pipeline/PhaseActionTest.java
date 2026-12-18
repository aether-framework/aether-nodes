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

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph phase-action invocation, lifecycle, and functional-interface shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseActionTest {

    @Test
    @DisplayName("a graph invokes an action once per run with a whole-input context that expires after the call")
    void invokesActionWithExpiringWholeInputContext() {
        final ArtifactKey<String> output = ArtifactKey.of("output");
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<PhaseContext> seen = new AtomicReference<>();
        final PhaseAction action = context -> {
            calls.incrementAndGet();
            seen.set(context);
            assertThat(context.unitIndex()).isEqualTo(-1);
            context.produce(output, "value");
        };
        final GraphPhase phase = GraphPhase.builder("produce").produces(output).action(action).build();
        final PhaseGraph graph = PhaseGraph.builder().add(phase).build();

        final PipelineResult<ArtifactSet> first = graph.run(RunOptions.defaults());
        final PhaseContext firstContext = Objects.requireNonNull(seen.get(), "first context");
        final PipelineResult<ArtifactSet> second = graph.run(RunOptions.defaults());
        final PhaseContext secondContext = Objects.requireNonNull(seen.get(), "second context");

        assertAll(
                () -> assertThat(first.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(first.output().get(output)).isEqualTo("value"),
                () -> assertThat(second.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(second.output().get(output)).isEqualTo("value"),
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(secondContext).isNotSameAs(firstContext),
                () -> assertThatIllegalStateException().isThrownBy(firstContext::diagnostics)
                        .withMessage("the phase context of produce is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(secondContext::diagnostics)
                        .withMessage("the phase context of produce is no longer valid"));
    }

    @Test
    @DisplayName("the interface declares exactly one abstract method")
    void remainsFunctional() {
        final Method[] abstractMethods = Arrays.stream(PhaseAction.class.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toArray(Method[]::new);

        assertAll(
                () -> assertThat(abstractMethods).hasSize(1),
                () -> assertThat(abstractMethods[0].getName()).isEqualTo("run"));
    }
}

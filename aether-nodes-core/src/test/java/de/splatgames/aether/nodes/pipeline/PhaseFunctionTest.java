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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies phase-function invocation and functional-interface shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseFunctionTest {

    @Test
    @DisplayName("a lambda receives the exact context and input and returns its value")
    void invokesLambda() {
        final Diagnostics diagnostics = Diagnostics.create();
        final RunPhaseContext context = new RunPhaseContext("measure", diagnostics, Cancellation.NONE);
        final PhaseFunction<String, Integer> function = (seen, input) -> {
            assertThat(seen).isSameAs(context);
            return input.length();
        };

        assertThat(function.apply(context, "value")).isEqualTo(5);
    }

    @Test
    @DisplayName("the interface declares exactly one abstract method")
    void remainsFunctional() {
        final Method[] abstractMethods = Arrays.stream(PhaseFunction.class.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toArray(Method[]::new);

        assertAll(
                () -> assertThat(abstractMethods).hasSize(1),
                () -> assertThat(abstractMethods[0].getName()).isEqualTo("apply"));
    }
}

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

package de.splatgames.aether.nodes.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the JVM-wide evaluator facade and explicit per-run limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluationsTest {

    @Test
    @DisplayName("the default facade run receives the shared default limits")
    void defaultRunUsesDefaultLimits() {
        final EvaluationResult<Boolean> result = Evaluations.run(
                context -> context.limits() == ExecutionLimits.DEFAULTS);

        assertThat(result.valueOrThrow()).isTrue();
    }

    @Test
    @DisplayName("the explicit-limits facade overload enforces those limits")
    void explicitLimitsAreApplied() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(10L);
        final EvaluationResult<String> result = Evaluations.run(limits, context -> {
            context.step(11L);
            return "unreachable";
        });

        assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted ->
                assertThat(aborted.diagnostics().codeIds()).containsExactly("AN0650"));
    }

    @Test
    @DisplayName("facade overloads reject null arguments")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluations.run(null))
                        .withMessage("evaluation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluations.run(null, context -> "unused"))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Evaluations.run(ExecutionLimits.DEFAULTS, null))
                        .withMessage("evaluation"));
    }
}

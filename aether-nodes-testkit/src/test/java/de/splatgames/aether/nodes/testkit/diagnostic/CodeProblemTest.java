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

package de.splatgames.aether.nodes.testkit.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies code-problem validation, rendering and total ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeProblemTest {

    @Test
    @DisplayName("render includes the numeric rule, id and problem text")
    void rendersStableAssertionText() {
        assertThat(new CodeProblem(4, "MC2004", "summary is blank").render())
                .isEqualTo("V4 MC2004: summary is blank");
    }

    @Test
    @DisplayName("ordering uses numeric rule before id and text")
    void ordersByRuleIdAndText() {
        final List<CodeProblem> problems = new ArrayList<>(List.of(
                new CodeProblem(14, "MC0002", "a"),
                new CodeProblem(2, "MC0009", "b"),
                new CodeProblem(2, "MC0001", "z"),
                new CodeProblem(2, "MC0001", "a")));

        problems.sort(CodeProblem::compareTo);

        assertThat(problems).extracting(CodeProblem::render).containsExactly(
                "V2 MC0001: a",
                "V2 MC0001: z",
                "V2 MC0009: b",
                "V14 MC0002: a");
    }

    @Test
    @DisplayName("comparison is consistent with structural equality")
    void comparisonIsConsistentWithEquality() {
        final CodeProblem left = new CodeProblem(5, "MC2004", "outside range");
        final CodeProblem equal = new CodeProblem(5, "MC2004", "outside range");
        final CodeProblem different = new CodeProblem(5, "MC2005", "outside range");

        assertAll(
                () -> assertThat(left.compareTo(equal)).isZero(),
                () -> assertThat(left).isEqualTo(equal),
                () -> assertThat(left.compareTo(different)).isNegative(),
                () -> assertThat(left).isNotEqualTo(different));
    }

    @Test
    @DisplayName("construction rejects rules outside one through fifteen and null text")
    void validatesComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CodeProblem(0, "MC2004", "x"))
                        .withMessage("invalid code-verifier rule: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CodeProblem(16, "MC2004", "x"))
                        .withMessage("invalid code-verifier rule: 16"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CodeProblem(1, null, "x"))
                        .withMessage("id"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CodeProblem(1, "MC2004", null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CodeProblem(1, "MC2004", "x").compareTo(null))
                        .withMessage("other"));
    }
}

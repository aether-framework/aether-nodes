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

package de.splatgames.aether.nodes.ir.cfg;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies CFG problem validation, rendering and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgProblemTest {

    @Test
    @DisplayName("required fields reject null and blank detail text")
    void rejectsInvalidRequiredFields() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CfgProblem(null, null, null, "detail"))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CfgProblem(
                                CfgProblem.Kind.MISSING_TERMINATOR, null, null, null))
                        .withMessage("detail"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CfgProblem(
                                CfgProblem.Kind.MISSING_TERMINATOR, null, null, " "))
                        .withMessage("detail must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CfgProblem(
                                CfgProblem.Kind.MISSING_TERMINATOR, null, null, "two\nlines"))
                        .withMessage("detail must fit on one line"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CfgProblem(
                                CfgProblem.Kind.MISSING_TERMINATOR, null, null, "Upper case"))
                        .withMessage("detail must not start with an upper-case English letter"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CfgProblem(
                                CfgProblem.Kind.MISSING_TERMINATOR, null, null, "trailing period."))
                        .withMessage("detail must not end with a period"));
    }

    @Test
    @DisplayName("an IR identifier may precede capitalized user text")
    void acceptsCapitalizedTextAfterIrIdentifier() {
        final CfgProblem problem = new CfgProblem(
                CfgProblem.Kind.UNDEFINED_VALUE,
                null,
                null,
                "%4 Foo is not defined");

        assertThat(problem.detail()).isEqualTo("%4 Foo is not defined");
    }

    @Test
    @DisplayName("render includes each combination of optional locations exactly")
    void rendersLocationCombinations() {
        final CfgProblem.Kind kind = CfgProblem.Kind.USE_NOT_DOMINATED;
        assertAll(
                () -> assertThat(new CfgProblem(kind, null, null, "detail").render())
                        .isEqualTo("USE_NOT_DOMINATED: detail"),
                () -> assertThat(new CfgProblem(kind, new BlockId(2), null, "detail").render())
                        .isEqualTo("USE_NOT_DOMINATED in bb2: detail"),
                () -> assertThat(new CfgProblem(kind, null, new InstId(6), "detail").render())
                        .isEqualTo("USE_NOT_DOMINATED at inst6: detail"),
                () -> assertThat(new CfgProblem(
                        kind,
                        new BlockId(2),
                        new InstId(6),
                        "%5 is not defined on every path to this use").render())
                        .isEqualTo("USE_NOT_DOMINATED in bb2 at inst6: "
                                + "%5 is not defined on every path to this use"));
    }

    @Test
    @DisplayName("detail and instruction fields contribute to hash distribution")
    void hashesDifferingFieldsApart() {
        final Set<Integer> detailHashes = new HashSet<>();
        final Set<Integer> instructionHashes = new HashSet<>();
        for (int index = 0; index < 256; index++) {
            detailHashes.add(new CfgProblem(
                    CfgProblem.Kind.ARGUMENT_COUNT,
                    new BlockId(1),
                    null,
                    "detail " + index).hashCode());
            instructionHashes.add(new CfgProblem(
                    CfgProblem.Kind.ARGUMENT_COUNT,
                    new BlockId(1),
                    new InstId(index),
                    "detail").hashCode());
        }

        assertAll(
                () -> assertThat(detailHashes).hasSize(256),
                () -> assertThat(instructionHashes).hasSize(256));
    }
}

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

package de.splatgames.aether.nodes.source.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies loading-problem validation, value semantics and frozen categories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadProblemTest {

    @Test
    @DisplayName("minus one is the smallest accepted byte offset")
    void validatesByteOffset() {
        final LoadProblem problem = new LoadProblem("n", LoadProblem.Kind.IO, -1, "no such file");

        assertAll(
                () -> assertThat(problem.byteOffset()).isEqualTo(-1),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LoadProblem("n", LoadProblem.Kind.IO, -2, "bad"))
                        .withMessage("byteOffset must not be below -1: -2"));
    }

    @Test
    @DisplayName("reference components reject null by component name")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LoadProblem(null, LoadProblem.Kind.IO, -1, "bad"))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LoadProblem("n", null, -1, "bad"))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LoadProblem("n", LoadProblem.Kind.IO, -1, null))
                        .withMessage("detail"));
    }

    @Test
    @DisplayName("loading problems use structural record equality")
    void hasStructuralValueSemantics() {
        final LoadProblem first = new LoadProblem("n", LoadProblem.Kind.MALFORMED_INPUT, 3, "C3");
        final LoadProblem equal = new LoadProblem("n", LoadProblem.Kind.MALFORMED_INPUT, 3, "C3");
        final LoadProblem different = new LoadProblem("n", LoadProblem.Kind.MALFORMED_INPUT, 4, "C3");

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.toString()).isEqualTo(
                        "LoadProblem[name=n, kind=MALFORMED_INPUT, byteOffset=3, detail=C3]"));
    }

    @Test
    @DisplayName("problem kinds have their frozen declaration order")
    void kindsAreFrozen() {
        assertThat(LoadProblem.Kind.values()).containsExactly(
                LoadProblem.Kind.IO,
                LoadProblem.Kind.TOO_LARGE,
                LoadProblem.Kind.MALFORMED_INPUT,
                LoadProblem.Kind.UNMAPPABLE_CHARACTER,
                LoadProblem.Kind.UNEXPECTED_BYTE_ORDER_MARK);
    }
}

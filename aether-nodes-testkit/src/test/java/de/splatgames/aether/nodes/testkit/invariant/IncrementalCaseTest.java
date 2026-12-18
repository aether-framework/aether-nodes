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

package de.splatgames.aether.nodes.testkit.invariant;

import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies incremental case validation, application and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalCaseTest {

    @Test
    @DisplayName("computes edited text on demand")
    void computesAfterText() {
        final IncrementalCase testCase = new IncrementalCase("abc", new GeneratedEdit(1, 2, "XY"), 42L);

        assertThat(testCase.after()).isEqualTo("aXYc");
        assertThat(testCase.toString()).isEqualTo(
                "IncrementalCase[before=3 chars, edit="
                        + "GeneratedEdit[start=1, end=2, replacement=\"XY\"], seed=42]");
    }

    @Test
    @DisplayName("rejects an edit extending beyond the original text")
    void rejectsOversizedEdit() {
        final GeneratedEdit edit = new GeneratedEdit(0, 3, "");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new IncrementalCase("ab", edit, 1L))
                .withMessage("edit end 3 exceeds text length 2");
    }

    @Test
    @DisplayName("rejects null original text and edit")
    void rejectsNulls() {
        final GeneratedEdit edit = new GeneratedEdit(0, 0, "");

        assertThatNullPointerException()
                .isThrownBy(() -> new IncrementalCase(null, edit, 1L))
                .withMessage("before");
        assertThatNullPointerException()
                .isThrownBy(() -> new IncrementalCase("", null, 1L))
                .withMessage("edit");
    }

    @Test
    @DisplayName("hashing distinguishes equal edits carried under different seeds")
    void hashesSeedsApart() {
        final GeneratedEdit edit = new GeneratedEdit(0, 0, "x");
        final IncrementalCase first = new IncrementalCase("", edit, 1L);
        final IncrementalCase second = new IncrementalCase("", edit, 2L);

        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }
}

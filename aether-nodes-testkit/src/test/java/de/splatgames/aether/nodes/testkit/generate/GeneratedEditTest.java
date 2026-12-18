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

package de.splatgames.aether.nodes.testkit.generate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies generated edit validation, application and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GeneratedEditTest {

    @Test
    @DisplayName("applies a half-open replacement")
    void appliesReplacement() {
        final GeneratedEdit edit = new GeneratedEdit(1, 2, "XY");

        assertThat(edit.applyTo("abc")).isEqualTo("aXYc");
    }

    @Test
    @DisplayName("rejects invalid ranges")
    void rejectsInvalidRanges() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GeneratedEdit(-1, 0, ""))
                .withMessage("start must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GeneratedEdit(3, 2, ""))
                .withMessage("end 2 precedes start 3");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GeneratedEdit(1, 3, "").applyTo("ab"))
                .withMessage("edit end 3 exceeds text length 2");
    }

    @Test
    @DisplayName("rejects null replacement and target text")
    void rejectsNulls() {
        assertThatNullPointerException()
                .isThrownBy(() -> new GeneratedEdit(0, 0, null))
                .withMessage("replacement");
        assertThatNullPointerException()
                .isThrownBy(() -> new GeneratedEdit(0, 0, "").applyTo(null))
                .withMessage("text");
    }

    @Test
    @DisplayName("renders escaped and capped replacement text")
    void rendersBoundedReplacement() {
        final GeneratedEdit shortEdit = new GeneratedEdit(0, 0, "\n");
        final GeneratedEdit longEdit = new GeneratedEdit(0, 0, "a".repeat(64) + "\uD83D\uDE00");

        assertThat(shortEdit.toString()).isEqualTo(
                "GeneratedEdit[start=0, end=0, replacement=\"\\n\"]");
        assertThat(longEdit.toString()).isEqualTo("GeneratedEdit[start=0, end=0, replacement=\""
                + "a".repeat(64) + "\"...(66 chars)]");
    }

    @Test
    @DisplayName("hashing distinguishes replacements at the same range")
    void hashesReplacementApart() {
        final GeneratedEdit first = new GeneratedEdit(0, 0, "a");
        final GeneratedEdit second = new GeneratedEdit(0, 0, "b");

        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }
}

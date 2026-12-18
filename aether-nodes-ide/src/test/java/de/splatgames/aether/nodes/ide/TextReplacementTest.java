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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies source-text replacement values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextReplacementTest {

    @Test
    @DisplayName("the canonical constructor rejects null components")
    void rejectsNullComponents() {
        assertThatNullPointerException()
                .isThrownBy(() -> new TextReplacement(null, "x"))
                .withMessage("range");
        assertThatNullPointerException()
                .isThrownBy(() -> new TextReplacement(TextRange.empty(0), null))
                .withMessage("newText");
    }

    @Test
    @DisplayName("applyTo replaces the selected half-open range")
    void appliesReplacement() {
        final TextReplacement replacement = new TextReplacement(TextRange.of(4, 5), "cd");

        assertThat(replacement.applyTo("a + b")).isEqualTo("a + cd");
    }

    @Test
    @DisplayName("applyTo rejects null and a range beyond the text")
    void rejectsInvalidApplication() {
        final TextReplacement replacement = new TextReplacement(TextRange.of(3, 5), "x");

        assertThatNullPointerException()
                .isThrownBy(() -> replacement.applyTo(null))
                .withMessage("text");
        assertThatThrownBy(() -> replacement.applyTo("abcd"))
                .isInstanceOf(IndexOutOfBoundsException.class)
                .hasMessage("replacement end 5 exceeds text length 4");
    }

    @Test
    @DisplayName("equality compares each component symmetrically")
    void comparesComponents() {
        final TextReplacement value = new TextReplacement(TextRange.of(2, 4), "xy");
        final TextReplacement equal = new TextReplacement(TextRange.of(2, 4), "xy");
        final TextReplacement otherRange = new TextReplacement(TextRange.of(2, 5), "xy");
        final TextReplacement otherText = new TextReplacement(TextRange.of(2, 4), "xz");

        assertThat(value).isEqualTo(equal);
        assertThat(equal).isEqualTo(value);
        assertThat(value.hashCode()).isEqualTo(equal.hashCode());
        assertThat(value).isNotEqualTo(otherRange).isNotEqualTo(otherText).isNotEqualTo(null).isNotEqualTo("value");
    }

    @Test
    @DisplayName("offset-grid replacements hash apart")
    void hashesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int start = 0; start < 2_000; start++) {
            for (int end = start; end < start + 200; end++) {
                final TextReplacement replacement = new TextReplacement(TextRange.of(start, end), "x");
                assertThat(hashes.add(replacement.hashCode())).isTrue();
            }
        }
        assertThat(hashes).hasSize(400_000);
    }

    @Test
    @DisplayName("toString reports only the range and replacement length")
    void rendersBoundedDescription() {
        final TextReplacement replacement = new TextReplacement(TextRange.of(3, 5), "x".repeat(100_000));

        assertThat(replacement.toString()).isEqualTo("TextReplacement[3..5, 100000 chars]");
    }
}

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

package de.splatgames.aether.nodes.testkit.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies constant-time UTF-16 and CRLF boundary predicates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Utf16BoundariesTest {

    @Test
    @DisplayName("detects only the interior boundary of a surrogate pair")
    void detectsSurrogatePairBoundary() {
        final String text = "😀";

        assertThat(Utf16Boundaries.splitsSurrogatePair(text, 1)).isTrue();
        assertThat(Utf16Boundaries.splitsSurrogatePair(text, 0)).isFalse();
        assertThat(Utf16Boundaries.splitsSurrogatePair(text, 2)).isFalse();
        assertThat(Utf16Boundaries.splitsSurrogatePair(text, -1)).isFalse();
        assertThat(Utf16Boundaries.splitsSurrogatePair(text, 3)).isFalse();
        assertThat(Utf16Boundaries.splitsSurrogatePair("\uD800a", 1)).isFalse();
    }

    @Test
    @DisplayName("detects only carriage-return line-feed boundaries")
    void detectsCrlfBoundary() {
        assertThat(Utf16Boundaries.splitsCrlf("\r\n", 1)).isTrue();
        assertThat(Utf16Boundaries.splitsCrlf("\n\r", 1)).isFalse();
        assertThat(Utf16Boundaries.splitsCrlf("\r\n", -1)).isFalse();
        assertThat(Utf16Boundaries.splitsCrlf("\r\n", 3)).isFalse();
    }

    @Test
    @DisplayName("caps before a pair and returns the complete short text")
    void capsWithoutSplittingPairs() {
        assertThat(Utf16Boundaries.capEnd("a😀", 2)).isEqualTo(1);
        assertThat(Utf16Boundaries.capEnd("abc", 5)).isEqualTo(3);
        assertThat(Utf16Boundaries.capEnd("abc", 2)).isEqualTo(2);
    }

    @Test
    @DisplayName("rejects negative caps and null text")
    void validatesArguments() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Utf16Boundaries.capEnd("x", -1))
                .withMessage("maxLength must be non-negative: -1");
        assertThatNullPointerException()
                .isThrownBy(() -> Utf16Boundaries.capEnd(null, 1))
                .withMessage("text");
        assertThatNullPointerException()
                .isThrownBy(() -> Utf16Boundaries.splitsCrlf(null, 0))
                .withMessage("text");
    }
}

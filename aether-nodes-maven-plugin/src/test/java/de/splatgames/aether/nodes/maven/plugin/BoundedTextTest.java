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

package de.splatgames.aether.nodes.maven.plugin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded compiler-output capture and surrogate-safe truncation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BoundedTextTest {

    @Test
    @DisplayName("text below the cap is retained")
    void retainsTextBelowCap() {
        final BoundedText text = new BoundedText(5);

        text.append("abc");

        assertAll(
                () -> assertThat(text.text()).isEqualTo("abc"),
                () -> assertThat(text.dropped()).isZero());
    }

    @Test
    @DisplayName("text beyond the cap is dropped and counted")
    void dropsAndCountsBeyondCap() {
        final BoundedText text = new BoundedText(4);

        text.append("abcdef");

        assertAll(
                () -> assertThat(text.text()).isEqualTo("abcd"),
                () -> assertThat(text.dropped()).isEqualTo(2L));
    }

    @Test
    @DisplayName("the capture stays closed after its first dropped unit")
    void staysClosedAfterFirstDrop() {
        final BoundedText text = new BoundedText(3);

        text.append("abcd").append("e");

        assertAll(
                () -> assertThat(text.text()).isEqualTo("abc"),
                () -> assertThat(text.dropped()).isEqualTo(2L));
    }

    @Test
    @DisplayName("a surrogate pair that straddles the cap is dropped whole")
    void neverSplitsSurrogatePair() {
        final BoundedText text = new BoundedText(3);

        text.append("ab😀c");

        assertAll(
                () -> assertThat(text.text()).isEqualTo("ab"),
                () -> assertThat(text.dropped()).isEqualTo(3L));
    }

    @Test
    @DisplayName("a surrogate pair that fits is retained")
    void keepsPairThatFits() {
        final BoundedText text = new BoundedText(4);

        text.append("ab😀");

        assertAll(
                () -> assertThat(text.text()).isEqualTo("ab😀"),
                () -> assertThat(text.dropped()).isZero());
    }

    @Test
    @DisplayName("a surrogate pair split across append calls is retained when both units fit")
    void keepsPairSplitAcrossAppends() {
        final BoundedText text = new BoundedText(4);

        text.append('a').append('b').append('\uD83D').append('\uDE00');

        assertAll(
                () -> assertThat(text.text()).isEqualTo("ab😀"),
                () -> assertThat(text.dropped()).isZero());
    }

    @Test
    @DisplayName("a lone surrogate in the input is retained when it fits")
    void retainsExistingLoneSurrogate() {
        final BoundedText text = new BoundedText(2);

        text.append('\uDE00').append('x');

        assertAll(
                () -> assertThat(text.text()).isEqualTo("\uDE00x"),
                () -> assertThat(text.dropped()).isZero());
    }

    @Test
    @DisplayName("a null character sequence is appended as null text")
    void appendsNullAsText() {
        final BoundedText text = new BoundedText(4);

        text.append(null);

        assertThat(text.text()).isEqualTo("null");
    }

    @Test
    @DisplayName("a selected character range is appended")
    void appendsRange() {
        final BoundedText text = new BoundedText(3);

        text.append("abcde", 1, 4);

        assertThat(text.text()).isEqualTo("bcd");
    }

    @Test
    @DisplayName("an invalid range changes neither retained text nor the dropped count")
    void rejectsInvalidRange() {
        final BoundedText text = new BoundedText(3);
        text.append('a');

        assertThatThrownBy(() -> text.append("bc", 0, 3))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertAll(
                () -> assertThat(text.text()).isEqualTo("a"),
                () -> assertThat(text.dropped()).isZero());
    }

    @Test
    @DisplayName("a zero cap drops every unit")
    void zeroCapDropsEverything() {
        final BoundedText text = new BoundedText(0);

        text.append("abc");

        assertAll(
                () -> assertThat(text.text()).isEmpty(),
                () -> assertThat(text.dropped()).isEqualTo(3L));
    }

    @Test
    @DisplayName("a negative cap is rejected")
    void rejectsNegativeCap() {
        assertThatThrownBy(() -> new BoundedText(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("maxChars must not be negative: -1");
    }
}

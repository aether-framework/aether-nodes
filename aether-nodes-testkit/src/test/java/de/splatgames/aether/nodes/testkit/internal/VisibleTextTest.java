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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable visible rendering and hidden-character detection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VisibleTextTest {

    @Test
    @DisplayName("escape renders syntax characters, controls, spaces and unpaired surrogates")
    void escapesInvisibleUnits() {
        final String lowSurrogate = String.valueOf((char) 0xDC00);

        assertAll(
                () -> assertThat(VisibleText.escape("a\\b\"c")).isEqualTo("a\\\\b\\\"c"),
                () -> assertThat(VisibleText.escape("a\tb\nc\rd")).isEqualTo("a\\tb\\nc\\rd"),
                () -> assertThat(VisibleText.escape(" ")).isEqualTo("\\u{00A0}"),
                () -> assertThat(VisibleText.escape("﻿")).isEqualTo("\\u{FEFF}"),
                () -> assertThat(VisibleText.escape(lowSurrogate)).isEqualTo("\\u{DC00}"),
                () -> assertThat(VisibleText.escape("😀")).isEqualTo("😀"));
    }

    @Test
    @DisplayName("hasInvisible detects hidden units and trailing ordinary space")
    void detectsInvisibleDifferences() {
        final String highSurrogate = String.valueOf((char) 0xD800);

        assertAll(
                () -> assertThat(VisibleText.hasInvisible("a\tb")).isTrue(),
                () -> assertThat(VisibleText.hasInvisible("a\rb")).isTrue(),
                () -> assertThat(VisibleText.hasInvisible("a ")).isTrue(),
                () -> assertThat(VisibleText.hasInvisible("a​")).isTrue(),
                () -> assertThat(VisibleText.hasInvisible(highSurrogate)).isTrue(),
                () -> assertThat(VisibleText.hasInvisible("a b")).isFalse(),
                () -> assertThat(VisibleText.hasInvisible("😀")).isFalse(),
                () -> assertThat(VisibleText.hasInvisible("")).isFalse());
    }

    @Test
    @DisplayName("visible text operations reject null input")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> VisibleText.escape(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> VisibleText.hasInvisible(null))
                        .withMessage("line"));
    }
}

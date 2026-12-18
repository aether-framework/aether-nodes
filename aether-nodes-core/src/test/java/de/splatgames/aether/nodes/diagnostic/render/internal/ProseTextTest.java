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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic prose sentence casing and termination.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProseTextTest {

    @Test
    @DisplayName("sentence casing strips trailing spaces and preserves recognized terminators")
    void casesAndTerminatesSentences() {
        assertAll(
                () -> assertThat(ProseText.sentence("")).isEmpty(),
                () -> assertThat(ProseText.sentence("   ")).isEmpty(),
                () -> assertThat(ProseText.sentence("a")).isEqualTo("A."),
                () -> assertThat(ProseText.sentence("A.")).isEqualTo("A."),
                () -> assertThat(ProseText.sentence("is it?")).isEqualTo("Is it?"),
                () -> assertThat(ProseText.sentence("stop!")).isEqualTo("Stop!"),
                () -> assertThat(ProseText.sentence("list:")).isEqualTo("List:"),
                () -> assertThat(ProseText.sentence("`x` is bad")).isEqualTo("`x` is bad."),
                () -> assertThat(ProseText.sentence("x  ")).isEqualTo("X."),
                () -> assertThat(ProseText.sentence("  x")).isEqualTo("  X."),
                () -> assertThat(ProseText.sentence("1 warning emitted")).isEqualTo("1 warning emitted."),
                () -> assertThat(ProseText.sentence("straße")).isEqualTo("Straße."),
                () -> assertThat(ProseText.sentence("ßa")).isEqualTo("ßa."),
                () -> assertThat(ProseText.sentence("𐐨x")).isEqualTo("𐐀x."),
                () -> assertThat(ProseText.sentence("... 3 frames skipped ..."))
                        .isEqualTo("... 3 frames skipped ..."),
                () -> assertThat(ProseText.sentence("x", ':')).isEqualTo("X:"));
    }

    @Test
    @DisplayName("termination recognizes only period question exclamation and colon")
    void recognizesTerminators() {
        assertAll(
                () -> assertThat(ProseText.terminates('.')).isTrue(),
                () -> assertThat(ProseText.terminates('?')).isTrue(),
                () -> assertThat(ProseText.terminates('!')).isTrue(),
                () -> assertThat(ProseText.terminates(':')).isTrue(),
                () -> assertThat(ProseText.terminates(';')).isFalse(),
                () -> assertThat(ProseText.terminates(',')).isFalse(),
                () -> assertThat(ProseText.terminates('`')).isFalse(),
                () -> assertThat(ProseText.terminates(')')).isFalse(),
                () -> assertThat(ProseText.terminated("x:  ")).isTrue(),
                () -> assertThat(ProseText.terminated("   ")).isFalse());
    }

    @Test
    @DisplayName("public text operations reject null with the parameter name")
    void rejectsNullText() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ProseText.sentence(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> ProseText.sentence(null, '.'))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> ProseText.capitalize(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> ProseText.terminated(null))
                        .withMessage("text"));
    }
}

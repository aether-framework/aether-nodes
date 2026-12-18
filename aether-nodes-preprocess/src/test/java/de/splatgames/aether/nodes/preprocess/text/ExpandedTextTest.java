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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expanded text value semantics and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpandedTextTest {

    @Test
    @DisplayName("record retains exact text and provenance span")
    void retainsComponents() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x", "abc"));
        final ExpandedText expanded = new ExpandedText("abc", unit.span());

        assertAll(
                () -> assertThat(expanded.text()).isEqualTo("abc"),
                () -> assertThat(expanded.span()).isEqualTo(unit.span()),
                () -> assertThat(expanded.toString()).isEqualTo("ExpandedText[3 chars, span=#0:0..3]"));
    }

    @Test
    @DisplayName("equal text with different spans hashes apart")
    void hashesDifferentSpansApart() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x", "abcd"));
        final ExpandedText one = new ExpandedText("x", unit.span(0, 1));
        final ExpandedText two = new ExpandedText("x", unit.span(1, 2));

        assertAll(
                () -> assertThat(one).isNotEqualTo(two),
                () -> assertThat(one.hashCode()).isNotEqualTo(two.hashCode()));
    }

    @Test
    @DisplayName("record rejects null components")
    void rejectsNulls() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x", ""));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new ExpandedText(null, unit.span())),
                () -> assertThatNullPointerException().isThrownBy(() -> new ExpandedText("", null)));
    }
}

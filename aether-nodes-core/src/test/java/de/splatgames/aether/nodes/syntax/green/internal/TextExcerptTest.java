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

package de.splatgames.aether.nodes.syntax.green.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quoted debugger escaping, truncation and surrogate-boundary handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextExcerptTest {

    @Test
    @DisplayName("all named and Unicode control escapes use the stable vocabulary")
    void escapesControlCharacters() {
        final String text = new String(new char[]{
                '\\', '"', '\n', '\r', '\t', '\b', '\f', 0, 0x7F, 0x1F
        });

        assertThat(excerpt(text, text.length()))
                .isEqualTo("\"\\\\\\\"\\n\\r\\t\\b\\f\\u0000\\u007f\\u001f\"");
    }

    @Test
    @DisplayName("exactly thirty-two units are untruncated and a longer text gains ellipsis")
    void truncatesAfterConfiguredUnits() {
        final String exact = "x".repeat(32);
        final String longer = exact + "y";

        assertAll(
                () -> assertThat(excerpt(exact, 32)).isEqualTo("\"" + exact + "\""),
                () -> assertThat(excerpt(longer, 32)).isEqualTo("\"" + exact + "...\""));
    }

    @Test
    @DisplayName("truncation never leaves a high surrogate without its low surrogate")
    void avoidsSplittingSurrogatePair() {
        final String text = "a😀b";

        assertAll(
                () -> assertThat(excerpt(text, 2)).isEqualTo("\"a...\""),
                () -> assertThat(excerpt(text, 3)).isEqualTo("\"a😀...\""),
                () -> assertThat(excerpt(text, 4)).isEqualTo("\"a😀b\""));
    }

    @Test
    @DisplayName("append retains destination contents and an empty limit still reports truncation")
    void appendsWithoutReplacing() {
        final StringBuilder out = new StringBuilder("prefix:");

        TextExcerpt.append(out, "x", 0);

        assertThat(out).hasToString("prefix:\"...\"");
    }

    /**
     * Formats one text into a fresh builder.
     *
     * @param text the exact source text
     * @param maximum the source-unit limit
     * @return the quoted excerpt
     */
    @NotNull
    private static String excerpt(@NotNull final String text, final int maximum) {
        final StringBuilder out = new StringBuilder();
        TextExcerpt.append(out, text, maximum);
        return out.toString();
    }
}

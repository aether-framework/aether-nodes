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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the inverse index of C line directives and its candidate bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineDirectivesTest {

    @Test
    @DisplayName("indexes named regions and unnamed line resets in physical order")
    void indexesDirectiveRegions() {
        final String text = """
                  #line 12 "k1"
                first
                second
                #  line 20
                third
                #line 7 "k2"
                fourth
                #line 0 "k1"
                fifth
                """;
        final LineDirectives directives = new LineDirectives(text);

        assertThat(directives.candidates("k1", 12)).containsExactly(1);
        assertThat(directives.candidates("k1", 13)).containsExactly(2);
        assertThat(directives.candidates("k1", 20)).containsExactly(4);
        assertThat(directives.candidates("k2", 7)).containsExactly(6);
        assertThat(directives.candidates("k1", 0)).isEmpty();
        assertThat(directives.candidates("k1", 21)).isEmpty();
    }

    @Test
    @DisplayName("invalid numbers and escaped names end the current mapped region")
    void invalidDirectivesResetMapping() {
        final String text = """
                #line 1 "k1"
                mapped
                #line 99999999999 "k1"
                not mapped
                #line 5 "a\\b"
                not mapped either
                #line 8 "k1"
                mapped again
                """;
        final LineDirectives directives = new LineDirectives(text);

        assertThat(directives.candidates("k1", 1)).containsExactly(1);
        assertThat(directives.candidates("k1", 8)).containsExactly(7);
        assertThat(directives.candidates("k1", 2)).isEmpty();
    }

    @Test
    @DisplayName("escaped quotes in directive names end the current mapped region")
    void escapedQuoteResetsMapping() {
        final String text = """
                #line 1 "k1"
                mapped
                #line 5 "a\\\"b"
                not mapped
                """;
        final LineDirectives directives = new LineDirectives(text);

        assertThat(directives.candidates("k1", 1)).containsExactly(1);
        assertThat(directives.candidates("k1", 2)).isEmpty();
        assertThat(directives.candidates("k1", 3)).isEmpty();
    }

    @Test
    @DisplayName("requires whitespace before a directive name")
    void requiresWhitespaceBeforeName() {
        final LineDirectives directives = new LineDirectives("#line 3 \"k\"\nfirst\n#line 3\"k\"\nsecond\n");

        assertThat(directives.candidates("k", 3)).containsExactly(1);
        assertThat(directives.candidates("k", 4)).containsExactly(2);
        assertThat(directives.candidates("k", 5)).containsExactly(3);
    }

    @Test
    @DisplayName("treats CRLF as one physical line boundary")
    void acceptsCrLfText() {
        final LineDirectives directives = new LineDirectives("#line 3 \"k\"\r\nvalue\r\nnext\r\n");

        assertThat(directives.candidates("k", 3)).containsExactly(1);
        assertThat(directives.candidates("k", 4)).containsExactly(2);
    }

    @Test
    @DisplayName("retains a sixty-fifth candidate as the ambiguity sentinel")
    void capsCandidatesAtOverflowSentinel() {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < 70; index++) {
            text.append("#line 1 \"k\"\nvalue\n");
        }

        final LineDirectives directives = new LineDirectives(text.toString());

        assertThat(directives.candidates("k", 1)).hasSize(65);
        assertThat(directives.candidates("k", 1).get(0)).isEqualTo(1);
        assertThat(directives.candidates("k", 1).get(64)).isEqualTo(129);
    }

    @Test
    @DisplayName("rejects null text and lookup names")
    void rejectsNullInputs() {
        assertThatNullPointerException().isThrownBy(() -> new LineDirectives(null));
        final LineDirectives directives = new LineDirectives("");
        assertThatNullPointerException().isThrownBy(() -> directives.candidates(null, 1));
    }
}

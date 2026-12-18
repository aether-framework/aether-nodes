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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exclusive lexer lookahead tracking independently from token storage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexContextLookaheadTest {

    @Test
    @DisplayName("peek ahead records the furthest inspected UTF-16 index plus one")
    void recordsPeekExtent() {
        final LexContext context = context("abcdef", 0, 6);
        assertThat(context.peek(3)).isEqualTo('d');
        context.advance();

        assertThat(context.lookaheadEnd()).isEqualTo(4);
    }

    @Test
    @DisplayName("lookahead at and past the range end records one past the selected end")
    void recordsEndProbe() {
        final LexContext context = context("abcdef", 2, 5);

        assertThat(context.peek(100)).isEqualTo(-1);

        assertThat(context.lookaheadEnd()).isEqualTo(6);
    }

    @Test
    @DisplayName("failed literal match records its full clamped possible extent")
    void recordsFailedLiteralExtent() {
        final LexContext context = context("abcd", 1, 3);

        assertThat(context.eat("bcd")).isFalse();

        assertAll(
                () -> assertThat(context.offset()).isEqualTo(1),
                () -> assertThat(context.lookaheadEnd()).isEqualTo(4));
    }

    @Test
    @DisplayName("at-end queries count as reads and direct text access does not")
    void tracksOnlyCursorReads() {
        final LexContext direct = context("abcd", 1, 4);
        assertThat(direct.text().charAt(3)).isEqualTo('d');
        final int directExtent = direct.lookaheadEnd();

        final LexContext ended = context("abcd", 4, 4);
        assertThat(ended.atEnd()).isTrue();

        assertAll(
                () -> assertThat(directExtent).isEqualTo(2),
                () -> assertThat(ended.lookaheadEnd()).isEqualTo(5));
    }

    @Test
    @DisplayName("reset never reduces a lookahead extent that is already past the cursor")
    void resetPreservesExtent() {
        final LexContext context = context("abcdef", 0, 6);
        context.advance(2);
        context.peek(3);
        final int before = context.lookaheadEnd();

        context.reset(1);

        assertThat(context.lookaheadEnd()).isEqualTo(before);
    }

    /**
     * Creates and begins one context with lookahead-visible package access.
     *
     * @param text the whole source string
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the active context
     */
    @NotNull
    private static LexContext context(@NotNull final String text, final int start, final int end) {
        final LexContext context = new LexContext(TestLexers.unit(text), LexKind.KINDS.vocabulary(), start, end,
                TestLexers.baseModes(), LexOptions.DEFAULT_MAX_MODE_DEPTH, Cancellation.NONE);
        context.begin(start, 100);
        return context;
    }
}

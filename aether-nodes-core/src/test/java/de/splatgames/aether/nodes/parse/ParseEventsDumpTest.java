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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic parse-event dumps, escaping, truncation and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseEventsDumpTest {

    @Test
    @DisplayName("nested dumps use two spaces per depth and omit trivia lines")
    void dumpsNestedTree() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker root = parser.open();
        final Marker expression = parser.open();
        parser.bump();
        expression.complete(TestParsers.kind(ParseKind.EXPR));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.dump()).isEqualTo("""
                ROOT@1..2
                  EXPR@1..2
                    IDENT@1..2 "a"
                  EOF@2..2 ""
                """);
    }

    @Test
    @DisplayName("token dumps escape special characters and preserve valid surrogate pairs")
    void escapesTokenText() {
        final String text = "a\\\"\n\u0000​😀";
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, text)));

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..8
                  IDENT@0..8 "a\\\\\\\"\\n\\u{0000}\\u{200B}😀"
                  EOF@8..8 ""
                """);
    }

    @Test
    @DisplayName("token excerpts stop after forty UTF-16 units and append an ellipsis")
    void truncatesLongTokenText() {
        final String text = "01234567890123456789012345678901234567890";
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, text)));

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..41
                  IDENT@0..41 "0123456789012345678901234567890123456789..."
                  EOF@41..41 ""
                """);
    }

    @Test
    @DisplayName("excerpt truncation backs up rather than splitting a surrogate pair")
    void keepsSurrogatePairWholeAtLimit() {
        final String text = "x".repeat(39) + "😀z";
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, text)));

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..42
                  IDENT@0..42 "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx..."
                  EOF@42..42 ""
                """);
    }

    @Test
    @DisplayName("dump is deterministic and the bounded summary names events, errors and raw tokens")
    void isDeterministic() {
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")));

        assertAll(
                () -> assertThat(events.dump()).isEqualTo(events.dump()),
                () -> assertThat(events.toString()).isEqualTo("ParseEvents[events=4, errors=0, tokens=2]"));
    }

    @Test
    @DisplayName("independent parses of one input preserve dump and error-table order")
    void isDeterministicAcrossIndependentParses() {
        final ParseEvents first = trailingInputEvents();
        final ParseEvents second = trailingInputEvents();

        assertAll(
                () -> assertThat(first.dump()).isEqualTo(second.dump()),
                () -> assertThat(first.errors()).isEqualTo(second.errors()),
                () -> assertThat(first.toString()).isEqualTo(second.toString()));
    }

    /**
     * Produces a parse with one deterministic trailing-input diagnostic.
     *
     * @return the finalized event stream with its error table
     */
    @NotNull
    private static ParseEvents trailingInputEvents() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        parser.open().complete(TestParsers.kind(ParseKind.ROOT));
        return parser.finish();
    }

    @Test
    @DisplayName("pre-cancelled dump propagates cancellation without a partial string")
    void cancelsDump() {
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")));

        assertThatThrownBy(() -> events.dump(() -> true)).isSameAs(CancelledException.shared());
    }
}

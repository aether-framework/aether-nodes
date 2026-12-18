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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.nodes.syntax.TriviaRun;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import de.splatgames.aether.nodes.syntax.green.SinkFixtures.TestKind;

import static de.splatgames.aether.nodes.syntax.green.SinkFixtures.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies custom trivia-policy split validation and temporary-run lifetime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTreeSinkPolicyTest {

    @Test
    @DisplayName("rejects policy offsets outside the trivia-run length")
    void rejectsOutOfRangeOffsets() {
        final TokenBuffer buffer = singleTrivia("a b", " ");

        assertAll(
                () -> assertThatThrownBy(() -> trigger(buffer, _ -> -1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("trivia policy returned -1, which is outside 0..1 for a trivia run of 1 piece(s)"),
                () -> assertThatThrownBy(() -> trigger(buffer, run -> run.length() + 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("trivia policy returned 2, which is outside 0..1 for a trivia run of 1 piece(s)"));
    }

    @Test
    @DisplayName("rejects a split between CR and LF inside one piece")
    void rejectsCrLfSplitInsidePiece() {
        final TokenBuffer buffer = singleTrivia("a\r\nb", "\r\n");

        assertThatThrownBy(() -> trigger(buffer, _ -> 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("trivia policy returned 1, which separates a carriage return from its line feed");
    }

    @Test
    @DisplayName("rejects a split between CR and LF across two pieces")
    void rejectsCrLfSplitAcrossPieces() {
        final TokenBuffer buffer = SinkFixtures.buffer(
                "a\r\nb",
                List.of(
                        kind(TestKind.IDENT), kind(TestKind.NEWLINE),
                        kind(TestKind.NEWLINE), kind(TestKind.IDENT)),
                0, 1, 2, 3);

        assertThatThrownBy(() -> trigger(buffer, _ -> 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("trivia policy returned 1, which separates a carriage return from its line feed");
    }

    @Test
    @DisplayName("rejects an interior split not immediately after a line terminator")
    void rejectsOrdinaryInteriorSplit() {
        final TokenBuffer buffer = singleTrivia("a   b", "   ");

        assertThatThrownBy(() -> trigger(buffer, _ -> 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("trivia policy returned 1, which is inside a trivia piece and not immediately after a "
                        + "line terminator");
    }

    @Test
    @DisplayName("accepts zero, total length, a piece boundary and an offset after LF")
    void acceptsValidSplits() {
        final TokenBuffer twoPieces = SinkFixtures.buffer(
                "a  b",
                List.of(
                        kind(TestKind.IDENT), kind(TestKind.WHITESPACE),
                        kind(TestKind.WHITESPACE), kind(TestKind.IDENT)),
                0, 1, 2, 3);
        final TokenBuffer afterLf = singleTrivia("ax\nyb", "x\ny");

        final SyntaxTree zero = SinkFixtures.direct(twoPieces, _ -> 0);
        final SyntaxTree length = SinkFixtures.direct(twoPieces, TriviaRun::length);
        final SyntaxTree boundary = SinkFixtures.direct(twoPieces, _ -> 1);
        final SyntaxTree terminator = SinkFixtures.direct(afterLf, _ -> 2);

        assertAll(
                () -> assertThat(zero.text()).isEqualTo("a  b"),
                () -> assertThat(length.text()).isEqualTo("a  b"),
                () -> assertThat(boundary.text()).isEqualTo("a  b"),
                () -> assertThat(terminator.text()).isEqualTo("ax\nyb"));
    }

    @Test
    @DisplayName("propagates a policy exception unchanged and leaves the sink unusable")
    void propagatesPolicyException() {
        final TokenBuffer buffer = singleTrivia("a b", " ");
        final IllegalArgumentException failure = new IllegalArgumentException("policy failed");
        final GreenTreeSink sink = GreenTreeSink.builder(buffer).triviaPolicy(_ -> {
            throw failure;
        }).build();
        sink.startNode(kind(TestKind.ROOT));

        assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 0, 1)).isSameAs(failure);
        assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 2, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("green tree sink already finished");
    }

    @Test
    @DisplayName("invalidates a captured trivia run when the policy call returns")
    void invalidatesCapturedRun() {
        final TriviaRun[] captured = new TriviaRun[1];
        final TriviaPolicy policy = run -> {
            captured[0] = run;
            return 0;
        };
        final SyntaxTree tree = SinkFixtures.direct(singleTrivia("a b", " "), policy);

        assertThat(tree.text()).isEqualTo("a b");
        assertThatThrownBy(() -> captured[0].pieceCount())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("trivia run is valid only during TriviaPolicy.trailingLength");
    }

    /**
     * Builds a three-token buffer whose middle raw token is one trivia piece.
     *
     * @param text complete source text
     * @param trivia exact middle trivia text
     * @return the validated token buffer
     */
    @NotNull
    private static TokenBuffer singleTrivia(@NotNull final String text, @NotNull final String trivia) {
        return SinkFixtures.buffer(
                text,
                List.of(kind(TestKind.IDENT), kind(TestKind.WHITESPACE), kind(TestKind.IDENT)),
                0, 1, 1 + trivia.length());
    }

    /**
     * Drives the first token far enough to invoke a custom policy.
     *
     * @param buffer the token buffer
     * @param policy the policy under test
     */
    private static void trigger(@NotNull final TokenBuffer buffer, @NotNull final TriviaPolicy policy) {
        final GreenTreeSink sink = GreenTreeSink.builder(buffer).triviaPolicy(policy).build();
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.IDENT), 0, 1);
    }
}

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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies positioned trivia ranges, value equality and bounded descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxTriviaTest {

    @Test
    @DisplayName("trailing trivia ranges tile the text after their token")
    void trailingTriviaRangesTileText() {
        final SyntaxToken integer = SyntaxFixtures.config().root().children().getFirst()
                .child(SyntaxFixtures.VALUE).token(SyntaxFixtures.INT);
        final List<SyntaxTrivia> trivia = integer.trailingTrivia();

        assertAll(
                () -> assertThat(trivia).extracting(SyntaxTrivia::range)
                        .containsExactly(TextRange.of(5, 6), TextRange.of(6, 9), TextRange.of(9, 10)),
                () -> assertThat(trivia).extracting(SyntaxTrivia::text).containsExactly(" ", "# c", "\n"),
                () -> assertThat(trivia).extracting(SyntaxTrivia::index).containsExactly(0, 1, 2),
                () -> assertThat(trivia).allMatch(piece -> !piece.isLeading()),
                () -> assertThat(trivia.get(1).token()).isEqualTo(integer));
    }

    @Test
    @DisplayName("leading trivia ends exactly at the zero-width token semantic start")
    void leadingTriviaEndsAtTokenText() {
        final SyntaxToken eof = SyntaxFixtures.commentOnly().root().lastToken();
        final List<SyntaxTrivia> trivia = eof.leadingTrivia();

        assertAll(
                () -> assertThat(trivia).extracting(SyntaxTrivia::range)
                        .containsExactly(TextRange.of(0, 3), TextRange.of(3, 4)),
                () -> assertThat(trivia.getLast().range().end()).isEqualTo(eof.range().start()));
    }

    @Test
    @DisplayName("independently materialized trivia values compare equally")
    void triviaEqualityUsesTokenSideAndIndex() {
        final SyntaxToken integer = SyntaxFixtures.config().root().children().getFirst()
                .child(SyntaxFixtures.VALUE).token(SyntaxFixtures.INT);
        final SyntaxTrivia first = integer.trailingTrivia().get(1);
        final SyntaxTrivia second = integer.trailingTrivia().get(1);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("COMMENT@6..9 \"# c\""));
    }

    @Test
    @DisplayName("leading and trailing pieces at the same local index remain distinct")
    void triviaSideParticipatesInEquality() {
        final GreenToken green = GreenToken.of(
                SyntaxFixtures.IDENT,
                "x",
                List.of(new GreenTrivia(SyntaxFixtures.WHITESPACE, " ")),
                List.of(new GreenTrivia(SyntaxFixtures.WHITESPACE, " ")));
        final SyntaxToken token = (SyntaxToken) SyntaxTree.detached(
                GreenNodeFactory.rootWith(green)).root().element(0);

        assertThat(token.leadingTrivia().getFirst()).isNotEqualTo(token.trailingTrivia().getFirst());
    }

    /**
     * Keeps the one-off green root creation explicit without adding fixture state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GreenNodeFactory {

        /**
         * Prevents construction of the one-off factory.
         */
        private GreenNodeFactory() {
            throw new AssertionError("no instances");
        }

        /**
         * Wraps a token in a list node.
         *
         * @param token the token to wrap
         * @return the green list root
         */
        @org.jetbrains.annotations.NotNull
        private static de.splatgames.aether.nodes.syntax.green.GreenNode rootWith(
                @org.jetbrains.annotations.NotNull final GreenToken token) {
            return de.splatgames.aether.nodes.syntax.green.GreenNode.of(SyntaxFixtures.LIST, List.of(token));
        }
    }
}

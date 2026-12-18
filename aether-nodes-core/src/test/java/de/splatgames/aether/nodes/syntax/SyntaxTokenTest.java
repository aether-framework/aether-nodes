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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies positioned token ranges, trivia materialization and whole-tree navigation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxTokenTest {

    @Test
    @DisplayName("token semantic text and range exclude attached trivia")
    void tokenRangeExcludesTrivia() {
        final SyntaxToken integer = SyntaxFixtures.config().root().children().getFirst()
                .child(SyntaxFixtures.VALUE).token(SyntaxFixtures.INT);

        assertAll(
                () -> assertThat(integer.text()).isEqualTo("1"),
                () -> assertThat(integer.green().text()).isEqualTo("1 # c\n"),
                () -> assertThat(integer.range()).isEqualTo(TextRange.of(4, 5)),
                () -> assertThat(integer.fullRange()).isEqualTo(TextRange.of(4, 10)),
                () -> assertThat(integer.leadingTrivia()).isEmpty(),
                () -> assertThat(integer.trailingTrivia()).extracting(piece -> piece.kind().name())
                        .containsExactly("WHITESPACE", "COMMENT", "NEWLINE"));
    }

    @Test
    @DisplayName("trivia materialization creates distinct lists even when empty")
    void triviaMaterializationCreatesDistinctEmptyLists() {
        final SyntaxToken eof = SyntaxFixtures.empty().root().tokens().getFirst();

        assertAll(
                () -> assertThat(eof.leadingTrivia()).isNotSameAs(eof.leadingTrivia()),
                () -> assertThat(eof.trailingTrivia()).isNotSameAs(eof.trailingTrivia()));
    }

    @Test
    @DisplayName("whole-tree token navigation follows document order through nested nodes")
    void tokenNavigationFollowsDocumentOrder() {
        final SyntaxToken first = SyntaxFixtures.config().root().firstToken();
        final List<String> kinds = new ArrayList<>();
        SyntaxToken token = first;
        while (token != null) {
            kinds.add(token.kind().name());
            token = token.nextToken();
        }

        assertAll(
                () -> assertThat(kinds).containsExactly("IDENT", "EQ", "INT", "IDENT", "EQ", "INT", "EOF"),
                () -> assertThat(first.previousToken()).isNull(),
                () -> assertThat(SyntaxFixtures.config().root().lastToken().nextToken()).isNull());
    }

    @Test
    @DisplayName("materialized trivia lists are unmodifiable")
    void triviaListsAreUnmodifiable() {
        final SyntaxToken integer = SyntaxFixtures.config().root().children().getFirst()
                .child(SyntaxFixtures.VALUE).token(SyntaxFixtures.INT);

        assertThatThrownBy(() -> integer.trailingTrivia().add(integer.trailingTrivia().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}

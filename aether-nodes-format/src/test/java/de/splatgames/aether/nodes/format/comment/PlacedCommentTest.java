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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies placed-comment snapshots, identity semantics, validation and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PlacedCommentTest {

    @Test
    @DisplayName("accessors expose the literal placement and cached trivia facts")
    void exposesPlacementFacts() {
        final CommentMap map = build("x = a /*c*/ + b\n");
        final PlacedComment comment = map.all().getFirst();

        assertAll(
                () -> assertThat(comment.trivia().text()).isEqualTo("/*c*/"),
                () -> assertThat(comment.placement()).isSameAs(CommentPlacement.TRAILING),
                () -> assertThat(comment.owner().kind().name()).isEqualTo("LITERAL"),
                () -> assertThat(comment.text()).isEqualTo("/*c*/"),
                () -> assertThat(comment.range().start()).isEqualTo(6),
                () -> assertThat(comment.range().end()).isEqualTo(11),
                () -> assertThat(comment.lineBreakBefore()).isFalse(),
                () -> assertThat(comment.lineBreakAfter()).isFalse(),
                () -> assertThat(comment.blankLinesBefore()).isZero(),
                () -> assertThat(comment.blankLinesAfter()).isZero(),
                () -> assertThat(comment).hasToString(
                        "TRAILING COMMENT@6..11 \"/*c*/\" -> LITERAL@4..5 \"a\""));
    }

    @Test
    @DisplayName("separate builds retain identity equality but the same deterministic hash")
    void usesIdentityEqualityWithDeterministicHash() {
        final SyntaxNode root = CommentTestLanguage.parse("x = a /*c*/ + b\n").root();
        final PlacedComment first = CommentMap.build(
                root, CommentTestLanguage.comments(), CommentRule.defaults()).all().getFirst();
        final PlacedComment second = CommentMap.build(
                root, CommentTestLanguage.comments(), CommentRule.defaults()).all().getFirst();

        assertAll(
                () -> assertThat(first).isNotSameAs(second).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.hashCode()).isEqualTo(first.trivia().hashCode()));
    }

    @Test
    @DisplayName("positioned trivia hashes distribute across one thousand comments")
    void distributesHashesAcrossComments() {
        final String input = "a=1 /*c*/\n".repeat(1_000);
        final CommentMap map = build(input);
        final HashSet<Integer> hashes = new HashSet<>();
        for (final PlacedComment comment : map.all()) {
            hashes.add(comment.hashCode());
        }

        assertAll(
                () -> assertThat(map.all()).hasSize(1_000),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(990));
    }

    @Test
    @DisplayName("constructor rejects null components and negative blank-line counts")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesConstructor() {
        final PlacedComment valid = build("x = a /*c*/ + b\n").all().getFirst();
        final SyntaxTrivia trivia = valid.trivia();
        final SyntaxNode owner = valid.owner();
        final TextRange range = valid.range();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new PlacedComment(
                                null, CommentPlacement.LEADING, owner, range, false, false, 0, 0))
                        .withMessage("trivia"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new PlacedComment(trivia, null, owner, range, false, false, 0, 0))
                        .withMessage("placement"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new PlacedComment(
                                trivia, CommentPlacement.LEADING, null, range, false, false, 0, 0))
                        .withMessage("owner"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new PlacedComment(
                                trivia, CommentPlacement.LEADING, owner, null, false, false, 0, 0))
                        .withMessage("range"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PlacedComment(
                                trivia, CommentPlacement.LEADING, owner, range, false, false, -1, 0))
                        .withMessage("blankLinesBefore must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PlacedComment(
                                trivia, CommentPlacement.LEADING, owner, range, false, false, 0, -1))
                        .withMessage("blankLinesAfter must be non-negative: -1"));
    }

    /**
     * Builds the default map for one source fixture.
     *
     * @param text exact source text
     * @return the immutable map
     */
    @NotNull
    private static CommentMap build(@NotNull final String text) {
        final SyntaxNode root = CommentTestLanguage.parse(text).root();
        return CommentMap.build(root, CommentTestLanguage.comments(), CommentRule.defaults());
    }
}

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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies decision factories, structural equality and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentDecisionTest {

    @Test
    @DisplayName("factories select their named placement and preserve the owner")
    void factoriesSelectPlacement() {
        final SyntaxNode owner = firstEntry(CommentTestLanguage.parse("a = 1\n"));

        assertAll(
                () -> assertThat(CommentDecision.leading(owner))
                        .isEqualTo(new CommentDecision(CommentPlacement.LEADING, owner)),
                () -> assertThat(CommentDecision.trailing(owner).placement())
                        .isSameAs(CommentPlacement.TRAILING),
                () -> assertThat(CommentDecision.dangling(owner).owner()).isEqualTo(owner),
                () -> assertThat(CommentDecision.leading(owner).toString()).contains("LEADING"));
    }

    @Test
    @DisplayName("value-equal independently navigated owners make equal decisions")
    void comparesOwnersByRedValue() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1\n");
        final SyntaxNode first = (SyntaxNode) tree.root().element(0);
        final SyntaxNode second = (SyntaxNode) tree.root().element(0);

        assertAll(
                () -> assertThat(first).isNotSameAs(second).isEqualTo(second),
                () -> assertThat(CommentDecision.leading(first)).isEqualTo(CommentDecision.leading(second)),
                () -> assertThat(CommentDecision.leading(first).hashCode())
                        .isEqualTo(CommentDecision.leading(second).hashCode()));
    }

    @Test
    @DisplayName("hashes use the owner hash and frozen placement ordinal")
    void hashesBySpecifiedFormulaAndDistributes() {
        final SyntaxTree tree = CommentTestLanguage.parse("a = 1\nb = 2\n");
        final SyntaxNode first = (SyntaxNode) tree.root().element(0);
        final SyntaxNode second = (SyntaxNode) tree.root().element(1);
        final CommentDecision leading = CommentDecision.leading(first);
        final CommentDecision trailing = CommentDecision.trailing(first);
        final CommentDecision dangling = CommentDecision.dangling(first);

        assertAll(
                () -> assertThat(leading.hashCode())
                        .isEqualTo(31 * first.hashCode() + CommentPlacement.LEADING.ordinal()),
                () -> assertThat(trailing.hashCode()).isNotEqualTo(leading.hashCode()),
                () -> assertThat(dangling.hashCode()).isNotEqualTo(trailing.hashCode()),
                () -> assertThat(CommentDecision.leading(second).hashCode()).isNotEqualTo(leading.hashCode()));
    }

    @Test
    @DisplayName("constructor and factories reject null components by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final SyntaxNode owner = firstEntry(CommentTestLanguage.parse("a = 1\n"));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CommentDecision(null, owner)).withMessage("placement"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CommentDecision(CommentPlacement.LEADING, null)).withMessage("owner"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentDecision.leading(null)).withMessage("owner"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentDecision.trailing(null)).withMessage("owner"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentDecision.dangling(null)).withMessage("owner"));
    }

    /**
     * Returns the first parsed entry node.
     *
     * @param tree the parsed fixture tree
     * @return the first root child node
     */
    @NotNull
    private static SyntaxNode firstEntry(@NotNull final SyntaxTree tree) {
        return (SyntaxNode) tree.root().element(0);
    }
}

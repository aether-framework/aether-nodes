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

package de.splatgames.aether.nodes.preprocess.pattern;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token-tree validation and stack-safe value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenTreeTest {

    @Test
    @DisplayName("leaf and group constructors reject invalid indices and null children")
    void validatesRecordComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new TokenTree.Leaf(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TokenTree.Group(null, 0, -1, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TokenTree.Group(MiniRules.PARENS, -1, -1, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TokenTree.Group(MiniRules.PARENS, 3, 3, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TokenTree.Group(MiniRules.PARENS, 3, 2, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TokenTree.Group(MiniRules.PARENS, -2, -1, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new TokenTree.Group(MiniRules.PARENS, 0, -2, List.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new TokenTree.Group(null, -1, -1, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new TokenTree.Group(null, -1, -1, java.util.Arrays.asList((TokenTree) null))));
    }

    @Test
    @DisplayName("groups compare and hash complete structure but render only direct metadata")
    void comparesHashesAndRendersGroups() {
        final TokenTree.Group left = new TokenTree.Group(
                MiniRules.PARENS, 3, 9, List.of(new TokenTree.Leaf(4)));
        final TokenTree.Group equal = new TokenTree.Group(
                MiniRules.PARENS, 3, 9, List.of(new TokenTree.Leaf(4)));
        final TokenTree.Group different = new TokenTree.Group(
                MiniRules.PARENS, 3, 9, List.of(new TokenTree.Leaf(5)));
        final TokenTree.Group root = new TokenTree.Group(null, -1, -1, List.of(left));

        assertAll(
                () -> assertThat(left).isEqualTo(equal).hasSameHashCodeAs(equal).isNotEqualTo(different),
                () -> assertThat(left.toString())
                        .isEqualTo("Group[L_PAREN..R_PAREN, open=3, close=9, 1 children]"),
                () -> assertThat(root.toString()).isEqualTo("Group[root, 1 children]"));
    }

    @Test
    @DisplayName("one hundred thousand nested groups compare and hash on a small stack")
    void handlesDeepStructureOnSmallStack() throws InterruptedException {
        final TokenTree.Group left = chain(100_000, 1);
        final TokenTree.Group right = chain(100_000, 1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(left).isEqualTo(right);
                assertThat(left.hashCode()).isEqualTo(right.hashCode());
                assertThat(left.toString()).isEqualTo("Group[root, 1 children]");
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "token-tree-small-stack", 256 * 1_024L);

        thread.start();
        thread.join(10_000);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep token-tree worker terminated").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("leaf differences deep in equal-shaped chains spread structural hashes")
    void spreadsHashesForDeepLeafDifferences() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(chain(32, index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    /**
     * Builds a root above a delimiter chain and one differing innermost leaf.
     *
     * @param depth delimiter depth
     * @param leafIndex innermost leaf index
     * @return synthetic root
     */
    @NotNull
    private static TokenTree.Group chain(final int depth, final int leafIndex) {
        TokenTree node = new TokenTree.Leaf(leafIndex);
        for (int index = depth - 1; index >= 0; index--) {
            node = new TokenTree.Group(MiniRules.PARENS, index, depth * 2 - index, List.of(node));
        }
        return new TokenTree.Group(null, -1, -1, List.of(node));
    }
}

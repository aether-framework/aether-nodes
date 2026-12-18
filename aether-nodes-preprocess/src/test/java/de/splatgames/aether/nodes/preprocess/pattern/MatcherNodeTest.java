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
 * Verifies matcher-node factories, validation, bounded rendering, and stack-safe value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MatcherNodeTest {

    @Test
    @DisplayName("exact and binding factories validate components and render bounded values")
    void validatesLeafNodes() {
        final String longText = "x".repeat(63) + "😀" + "tail";
        final MatcherNode.Exact exact = MatcherNode.Exact.of(
                MiniRules.kind(MiniRules.Kind.IDENT), longText);

        assertAll(
                () -> assertThat(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT)).toString())
                        .isEqualTo("Exact[IDENT]"),
                () -> assertThat(exact.toString())
                        .isEqualTo("Exact[IDENT \"" + "x".repeat(63) + "…\"]"),
                () -> assertThatNullPointerException().isThrownBy(() -> MatcherNode.Exact.of(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT), null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> MatcherNode.Bind.of("", Fragment.tokenTree())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> MatcherNode.Bind.of("$x", Fragment.tokenTree())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> MatcherNode.Bind.of("x", null)));
    }

    @Test
    @DisplayName("recursive matchers copy bodies and report shallow descriptions")
    void validatesRecursiveNodes() {
        final List<MatcherNode> mutable = new java.util.ArrayList<>();
        mutable.add(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT), "a"));
        final MatcherNode.Delimited delimited = MatcherNode.Delimited.of(MiniRules.PARENS, mutable);
        final MatcherNode.Repeat repeat = MatcherNode.Repeat.of(
                mutable,
                MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.COMMA), ","),
                RepeatKind.ZERO_OR_MORE);
        mutable.clear();

        assertAll(
                () -> assertThat(delimited.body()).hasSize(1),
                () -> assertThat(delimited.toString())
                        .isEqualTo("Delimited[L_PAREN..R_PAREN, 1 nodes]"),
                () -> assertThat(MatcherNode.Delimited.of(null, List.of()).toString())
                        .isEqualTo("Delimited[any, 0 nodes]"),
                () -> assertThat(repeat.toString())
                        .isEqualTo("Repeat[ZERO_OR_MORE, 1 nodes, separator]"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> MatcherNode.Delimited.of(null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> MatcherNode.Repeat.of(List.of(), null, RepeatKind.ZERO_OR_MORE)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MatcherNode.Repeat.of(
                        List.of(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT))),
                        MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.COMMA)),
                        RepeatKind.ZERO_OR_ONE)));
    }

    @Test
    @DisplayName("one hundred thousand nested delimiter matchers compare and hash on a small stack")
    void handlesDeepStructureOnSmallStack() throws InterruptedException {
        final MatcherNode left = chain(100_000, "leaf");
        final MatcherNode right = chain(100_000, "leaf");
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(left).isEqualTo(right);
                assertThat(left.hashCode()).isEqualTo(right.hashCode());
                assertThat(left.toString()).isEqualTo("Delimited[L_PAREN..R_PAREN, 1 nodes]");
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "matcher-node-small-stack", 256 * 1_024L);

        thread.start();
        thread.join(10_000);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep matcher worker terminated").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("innermost literal differences spread delimiter-chain hashes")
    void spreadsHashesForDeepLiteralDifferences() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(chain(32, "leaf" + index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    /**
     * Builds a delimiter chain around one exact leaf.
     *
     * @param depth delimiter depth
     * @param text innermost spelling
     * @return outer matcher node
     */
    @NotNull
    private static MatcherNode chain(final int depth, @NotNull final String text) {
        MatcherNode node = MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT), text);
        for (int index = 0; index < depth; index++) {
            node = MatcherNode.Delimited.of(MiniRules.PARENS, List.of(node));
        }
        return node;
    }
}

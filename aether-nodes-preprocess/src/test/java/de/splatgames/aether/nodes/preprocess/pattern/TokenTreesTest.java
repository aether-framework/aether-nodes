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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative token-tree construction, delimiter reporting, ranges, and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenTreesTest {

    @Test
    @DisplayName("build groups matching delimiter families and skips trivia")
    void buildsLiteralTree() {
        final TokenBuffer tokens = MiniRules.tokens("() [a] {b c}");
        final TokenTrees trees = TokenTrees.build(tokens, 0, tokens.size() - 1);
        final TokenTree.Group expected = new TokenTree.Group(null, -1, -1, List.of(
                new TokenTree.Group(MiniRules.PARENS, 0, 1, List.of()),
                new TokenTree.Group(MiniRules.BRACKETS, 3, 5, List.of(new TokenTree.Leaf(4))),
                new TokenTree.Group(MiniRules.BRACES, 7, 11,
                        List.of(new TokenTree.Leaf(8), new TokenTree.Leaf(10)))));

        assertAll(
                () -> assertThat(trees.tokens()).isSameAs(tokens),
                () -> assertThat(trees.from()).isZero(),
                () -> assertThat(trees.to()).isEqualTo(12),
                () -> assertThat(trees.root()).isEqualTo(expected),
                () -> assertThat(trees.unbalanced()).isEmpty(),
                () -> assertThat(trees.toString()).isEqualTo("TokenTrees[0..12, 0 unbalanced]"));
    }

    @Test
    @DisplayName("build indexes a selected middle range without scaling storage to its input")
    void buildsMiddleRange() {
        final TokenBuffer tokens = MiniRules.tokens("x [a] y");
        final TokenTrees trees = TokenTrees.build(tokens, 2, 5);

        assertAll(
                () -> assertThat(trees.root()).isEqualTo(new TokenTree.Group(null, -1, -1, List.of(
                        new TokenTree.Group(MiniRules.BRACKETS, 2, 4, List.of(new TokenTree.Leaf(3)))))),
                () -> assertThat(trees.unbalanced()).isEmpty());
    }

    @Test
    @DisplayName("one hundred thousand nested input groups build and match on a small stack")
    void handlesDeepInputOnSmallStack() throws InterruptedException {
        final TokenBuffer tokens = MiniRules.tokens("(".repeat(100_000) + "a" + ")".repeat(100_000));
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", ""));
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final TokenTrees first = TokenTrees.build(tokens, 0, tokens.size() - 1);
                final TokenTrees second = TokenTrees.build(tokens, 0, tokens.size() - 1);

                assertAll(
                        () -> assertThat(first.root()).isEqualTo(second.root()),
                        () -> assertThat(first.root().hashCode()).isEqualTo(second.root().hashCode()),
                        () -> assertThat(macro.match(tokens, 0, tokens.size() - 1))
                                .isInstanceOf(MatchResult.Matched.class));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "token-trees-input-small-stack", 256 * 1_024L);

        thread.start();
        thread.join(10_000);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep token-tree worker terminated").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @Timeout(60)
    @DisplayName("short selected ranges do not poll as though scanning the complete input")
    void buildsShortRangeWithRangeBoundedWork() {
        final TokenBuffer tokens = MiniRules.tokens("a ".repeat(49_999) + "a");
        final AtomicLong polls = new AtomicLong();

        for (int index = 0; index < 10_000; index++) {
            TokenTrees.build(tokens, 0, 1, () -> {
                polls.incrementAndGet();
                return false;
            });
        }

        assertThat(polls.get()).as("cancellation polls for 10,000 one-token ranges").isZero();
    }

    @Test
    @DisplayName("stray closers precede unclosed openers in deterministic reporting order")
    void reportsUnbalancedDelimiters() {
        final TokenBuffer tokens = MiniRules.tokens(") ([");
        final TokenTrees trees = TokenTrees.build(tokens, 0, tokens.size() - 1);

        assertAll(
                () -> assertThat(trees.root().children()).containsExactly(
                        new TokenTree.Leaf(0),
                        new TokenTree.Group(MiniRules.PARENS, 2, -1, List.of(
                                new TokenTree.Group(MiniRules.BRACKETS, 3, -1, List.of())))),
                () -> assertThat(trees.unbalanced()).containsExactly(
                        Span.of(tokens.unitId(0), 0, 1),
                        Span.of(tokens.unitId(2), 2, 3),
                        Span.of(tokens.unitId(3), 3, 4)),
                () -> assertThat(trees.toString()).isEqualTo("TokenTrees[0..4, 3 unbalanced]"));
    }

    @Test
    @DisplayName("build validates nulls and the EOF-excluding half-open range")
    void validatesRangeAndNulls() {
        final TokenBuffer tokens = MiniRules.tokens("a");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> TokenTrees.build(null, 0, 0)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> TokenTrees.build(tokens, 0, 0, null)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(
                        () -> TokenTrees.build(tokens, -1, 0)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(
                        () -> TokenTrees.build(tokens, 1, 0)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(
                        () -> TokenTrees.build(tokens, 0, tokens.size())));
    }

    @Test
    @DisplayName("cancellation is first observed after one thousand twenty-four visited input tokens")
    void pollsCancellationAtTheDocumentedBoundary() {
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();
        final TokenBuffer below = MiniRules.tokens("a,".repeat(500));
        final TokenBuffer above = MiniRules.tokens("a,".repeat(1_024));

        assertAll(
                () -> assertThat(TokenTrees.build(
                        below, 0, below.size() - 1, cancellation.token()).root().children()).hasSize(1_000),
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(() -> TokenTrees.build(
                        above, 0, above.size() - 1, cancellation.token())));
    }
}

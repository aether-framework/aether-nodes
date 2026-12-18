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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that marker completion, forward-parent replay and tree building use heap-backed iteration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserDeepNestingTest {

    /**
     * Depth used to distinguish iterative implementations from call-stack recursion.
     */
    private static final int DEPTH = 100_000;

    /**
     * Reduced dump depth because indentation output grows quadratically with nesting.
     */
    private static final int DUMP_DEPTH = 2_000;

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand ordinary nested nodes parse replay and build on a small stack")
    void handlesDeepOrdinaryNestingIteratively() throws InterruptedException {
        runOnSmallStack(ParserDeepNestingTest::verifyOrdinaryNesting, "deep-parser-nodes");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand forward parents parse replay and build on a small stack")
    void handlesDeepPrecedeChainIteratively() throws InterruptedException {
        runOnSmallStack(ParserDeepNestingTest::verifyPrecedeChain, "deep-parser-precede");
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("two thousand nested nodes dump with their complete final indentation on a small stack")
    void dumpsDeepNestingIteratively() throws InterruptedException {
        runOnSmallStack(() -> {
            final ParseEvents events = nestedEvents(DUMP_DEPTH);
            final String dump = events.dump();
            assertThat(dump)
                    .startsWith("ROOT@0..0\n")
                    .endsWith("  EOF@0..0 \"\"\n");
        }, "deep-parser-dump");
    }

    /**
     * Creates and checks an ordinary nested marker stack at {@value #DEPTH} levels.
     */
    private static void verifyOrdinaryNesting() {
        final ParseEvents events = nestedEvents(DEPTH);
        assertThat(events.size()).isEqualTo(2 * DEPTH + 1);
        assertThat(events.replay(new CountingSink())).isEqualTo(2 * DEPTH + 1);
        assertThat(events.replay(SyntaxSink.building(events.tokens(), new CountingFactory())))
                .isEqualTo(DEPTH + 1);
    }

    /**
     * Creates and checks a forward-parent chain at {@value #DEPTH} levels.
     */
    private static void verifyPrecedeChain() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker first = parser.open();
        parser.bump();
        CompletedMarker completed = first.complete(TestParsers.kind(ParseKind.EXPR));
        for (int depth = 1; depth < DEPTH - 1; depth++) {
            completed = completed.precede().complete(TestParsers.kind(ParseKind.EXPR));
        }
        completed.precede().complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.size()).isEqualTo(2 * DEPTH + 2);
        assertThat(events.replay(new CountingSink())).isEqualTo(2 * DEPTH + 2);
        assertThat(events.replay(SyntaxSink.building(events.tokens(), new CountingFactory())))
                .isEqualTo(DEPTH + 2);
    }

    /**
     * Creates an empty-input event stream with the requested ordinary marker nesting.
     *
     * @param depth the number of completed nodes, including the root
     * @return finalized parser events
     */
    @NotNull
    private static ParseEvents nestedEvents(final int depth) {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final List<Marker> markers = new ArrayList<>(depth);
        for (int index = 0; index < depth; index++) {
            markers.add(parser.open());
        }
        for (int index = depth - 1; index > 0; index--) {
            markers.get(index).complete(TestParsers.kind(ParseKind.EXPR));
        }
        markers.getFirst().complete(TestParsers.kind(ParseKind.ROOT));
        return parser.finish();
    }

    /**
     * Runs one depth-sensitive assertion on a deliberately small Java call stack.
     *
     * @param action the complete assertion body
     * @param name the worker thread name
     * @throws InterruptedException if waiting for the worker is interrupted
     */
    private static void runOnSmallStack(@NotNull final Runnable action, @NotNull final String name)
            throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, action, name, 256L * 1024L);
        thread.setUncaughtExceptionHandler((final Thread ignored, final Throwable throwable) -> failure.set(throwable));
        thread.start();
        thread.join();
        assertThat(failure.get()).isNull();
    }

    /**
     * Counts every structural and token callback during replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingSink implements SyntaxSink<Integer> {

        /**
         * Number of start, token and finish callbacks observed.
         */
        private int count;

        /**
         * Creates an empty callback counter.
         */
        private CountingSink() {
        }

        /**
         * Counts one node start.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            this.count++;
        }

        /**
         * Counts one token callback.
         *
         * @param kind the emitted token kind
         * @param firstIndex the first raw token index
         * @param count the number of represented raw tokens
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.count++;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void finishNode() {
            this.count++;
        }

        /**
         * Returns the callback count.
         *
         * @return the number of structural and token callbacks
         */
        @NotNull
        @Override
        public Integer finish() {
            return this.count;
        }
    }

    /**
     * Builds each parser node into the number of token and node values in its subtree.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingFactory implements NodeFactory<Integer> {

        /**
         * Creates a stateless counting factory.
         */
        private CountingFactory() {
        }

        /**
         * Represents one token as a count of one.
         *
         * @param tokens the complete token input
         * @param kind the emitted token kind
         * @param firstIndex the first raw token index
         * @param count the number of represented raw tokens
         * @return one
         */
        @Nullable
        @Override
        public Integer token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                             final int firstIndex, final int count) {
            return 1;
        }

        /**
         * Adds one for a node to the counts of its direct children.
         *
         * @param kind the completed node kind
         * @param children the child subtree counts
         * @param start the inclusive node start offset
         * @param end the exclusive node end offset
         * @return the total number of values in the subtree
         */
        @NotNull
        @Override
        public Integer node(@NotNull final SyntaxKind kind, @NotNull final List<Integer> children,
                            final int start, final int end) {
            int result = 1;
            for (final int child : children) {
                result += child;
            }
            return result;
        }
    }
}

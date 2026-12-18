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
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies replay callback order, trivia, gluing, cancellation and concurrent reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseEventsReplayTest {

    @Test
    @DisplayName("replay delivers leading, interior and trailing trivia before the following significant token")
    void replaysLiteralCallbackOrder() {
        final ParseEvents events = TestParsers.flatEvents(TestParsers.buffer(
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.COMMENT, "/*1*/"),
                TestParsers.piece(ParseKind.PLUS, "+"),
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.IDENT, "b"),
                TestParsers.piece(ParseKind.WHITESPACE, " ")));

        assertThat(events.replay(new RecordingSink())).isEqualTo(List.of(
                "start ROOT",
                "trivia 0",
                "token IDENT 1 1",
                "trivia 2",
                "token PLUS 3 1",
                "trivia 4",
                "token IDENT 5 1",
                "trivia 6",
                "token EOF 7 1",
                "finishNode",
                "finish"));
    }

    @Test
    @DisplayName("replay preserves a glued token's first raw index and count")
    void replaysGluedToken() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.GT, ">"),
                TestParsers.piece(ParseKind.GT, ">")), ParseOptions.tree());
        final Marker root = parser.open();
        parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 2);
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.replay(new RecordingSink())).containsSubsequence(
                "token SHIFT_RIGHT 0 2", "token EOF 2 1");
    }

    @Test
    @DisplayName("value-mode replay calls only finish and still returns the sink result")
    void replaysNoEventsInValueMode() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final ParseEvents events = parser.finish();

        assertThat(events.replay(new RecordingSink())).containsExactly("finish");
    }

    @Test
    @DisplayName("pre-cancelled replay propagates cancellation before callbacks and never calls finish")
    void cancelsBeforeReplay() {
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")));
        final RecordingSink sink = new RecordingSink();

        assertThatThrownBy(() -> events.replay(sink, () -> true)).isSameAs(CancelledException.shared());
        assertThat(sink.calls()).isEmpty();
    }

    @Test
    @DisplayName("pre-cancelled value-mode replay checks cancellation before calling finish")
    void cancelsValueModeBeforeFinish() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final ParseEvents events = parser.finish();
        final RecordingSink sink = new RecordingSink();

        assertThatThrownBy(() -> events.replay(sink, () -> true)).isSameAs(CancelledException.shared());
        assertThat(sink.calls()).isEmpty();
    }

    @Test
    @DisplayName("replay polls again within a forward-parent chain longer than the fixed interval")
    void cancelsWithinLongPrecedeChain() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker root = parser.open();
        CompletedMarker completed = parser.open().complete(TestParsers.kind(ParseKind.EXPR));
        for (int index = 1; index < 70_000; index++) {
            completed = completed.precede().complete(TestParsers.kind(ParseKind.EXPR));
        }
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();
        final RecordingSink sink = new RecordingSink();
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> events.replay(sink, () -> polls.incrementAndGet() >= 2))
                .isSameAs(CancelledException.shared());
        assertThat(polls).hasValue(2);
        assertThat(sink.calls()).containsExactly("start ROOT");
    }

    @Test
    @DisplayName("replay polls within a trivia gap longer than the fixed interval")
    void cancelsWithinLongTriviaGap() {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[70_000];
        for (int index = 0; index < pieces.length; index++) {
            pieces[index] = TestParsers.piece(ParseKind.WHITESPACE, " ");
        }
        final ParseEvents events = TestParsers.flatEvents(TestParsers.buffer(pieces));
        final RecordingSink sink = new RecordingSink();
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> events.replay(sink, () -> polls.incrementAndGet() >= 2))
                .isSameAs(CancelledException.shared());
        assertThat(polls).hasValue(2);
        assertThat(sink.calls())
                .hasSize(ParseEvents.REPLAY_CANCELLATION_INTERVAL + 1)
                .startsWith("start ROOT")
                .endsWith("trivia 65535");
    }

    @Test
    @DisplayName("the same immutable events replay concurrently into independent sinks")
    void replaysConcurrently() throws Exception {
        final ParseEvents events = TestParsers.flatEvents(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.PLUS, "+"),
                TestParsers.piece(ParseKind.IDENT, "b")));
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<List<String>> first = executor.submit(() -> events.replay(new RecordingSink()));
            final Future<List<String>> second = executor.submit(() -> events.replay(new RecordingSink()));

            assertThat(first.get()).isEqualTo(second.get());
        }
    }

    @Test
    @DisplayName("a sink failure leaves immutable events usable for another replay")
    void remainsUsableAfterSinkFailure() {
        final ParseEvents events = TestParsers.flatEvents(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")));
        final SyntaxSink<String> failing = new FailingSink();

        assertThatThrownBy(() -> events.replay(failing)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("sink failure");
        assertThat(events.replay(new RecordingSink())).contains("finish");
    }

    /**
     * Records every replay callback as a literal string.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingSink implements SyntaxSink<List<String>> {

        /**
         * Callback sequence accumulated in order.
         */
        @NotNull
        private final List<String> calls = new ArrayList<>();

        /**
         * Records a node opening.
         *
         * @param kind the opened kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            this.calls.add("start " + kind.name());
        }

        /**
         * Records a significant token callback.
         *
         * @param kind the recorded kind
         * @param firstIndex the first raw index
         * @param count the represented raw token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.calls.add("token " + kind.name() + " " + firstIndex + " " + count);
        }

        /**
         * Records a node closing.
         */
        @Override
        public void finishNode() {
            this.calls.add("finishNode");
        }

        /**
         * Records one trivia token.
         *
         * @param index the raw trivia index
         */
        @Override
        public void trivia(final int index) {
            this.calls.add("trivia " + index);
        }

        /**
         * Records one parser error event.
         *
         * @param error the syntax error entry
         */
        @Override
        public void error(@NotNull final SyntaxError error) {
            this.calls.add("error " + error.diagnostic().code());
        }

        /**
         * Records finalization and returns an immutable callback snapshot.
         *
         * @return the complete callback sequence
         */
        @NotNull
        @Override
        public List<String> finish() {
            this.calls.add("finish");
            return List.copyOf(this.calls);
        }

        /**
         * Returns callbacks observed so far without adding finish.
         *
         * @return an immutable current snapshot
         */
        @NotNull
        private List<String> calls() {
            return List.copyOf(this.calls);
        }
    }

    /**
     * Throws from the first node callback to prove replay has no shared mutable state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingSink implements SyntaxSink<String> {

        /**
         * Throws the deliberate test failure.
         *
         * @param kind the ignored node kind
         * @throws IllegalArgumentException always
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            throw new IllegalArgumentException("sink failure");
        }

        /**
         * Ignores an unreachable token callback.
         *
         * @param kind the token kind
         * @param firstIndex the first raw index
         * @param count the raw token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
        }

        /**
         * Ignores an unreachable finish-node callback.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns an unreachable result.
         *
         * @return {@code unreachable}
         */
        @NotNull
        @Override
        public String finish() {
            return "unreachable";
        }
    }
}

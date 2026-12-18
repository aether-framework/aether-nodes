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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser tracer arguments, expectation classification and value-mode sentinels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseTracerTest {

    @Test
    @DisplayName("cursor, consume and marker hooks fire once with literal event and position arguments")
    void tracesSmallParse() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(tracer));
        final Marker root = parser.open();
        parser.current();
        parser.at(TestParsers.kind(ParseKind.IDENT));
        parser.nth(1);
        parser.nthAt(0, TestParsers.kind(ParseKind.IDENT));
        parser.nthAt(1, TestParsers.kind(ParseKind.EOF));
        parser.peekIs(0, TestParsers.kind(ParseKind.IDENT));
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertThat(tracer.calls()).containsExactly(
                "open 0",
                "peek 0 IDENT false",
                "peek 0 IDENT true",
                "peek 1 EOF false",
                "peek 0 IDENT true",
                "peek 1 EOF false",
                "peek 0 IDENT false",
                "consume 0 IDENT 1",
                "complete 0 ROOT");
    }

    @Test
    @DisplayName("precede and abandon hooks use their concrete event indices")
    void tracesPrecedeAndAbandon() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(tracer));
        final Marker inner = parser.open();
        parser.bump();
        final CompletedMarker completed = inner.complete(TestParsers.kind(ParseKind.ROOT));
        completed.precede().abandon();
        parser.finish();

        assertThat(tracer.calls()).containsExactly(
                "open 0", "consume 0 IDENT 1", "complete 0 ROOT", "precede 0 3", "abandon 3");
    }

    @Test
    @DisplayName("value mode reports minus-one event indices for every marker hook")
    void tracesValueModeSentinels() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withTracer(tracer));
        final Marker marker = parser.open();
        final CompletedMarker completed = marker.complete(TestParsers.kind(ParseKind.ROOT));
        final Marker parent = completed.precede();
        parent.abandon();
        parser.finish();

        assertThat(tracer.calls()).containsExactly(
                "open -1", "complete -1 ROOT", "precede -1 -1", "abandon -1");
    }

    @Test
    @DisplayName("trailing input fires one error hook with the parser diagnostic code")
    void tracesError() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(tracer));
        parser.open().complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertThat(tracer.calls()).contains("error AN0203 0");
    }

    @Test
    @DisplayName("installing no tracer leaves the parse result identical")
    void noTracerChangesNothing() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser traced = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(tracer));
        final Marker tracedRoot = traced.open();
        traced.bump();
        tracedRoot.complete(TestParsers.kind(ParseKind.ROOT));
        final String tracedDump = traced.finish().dump();

        final Parser plain = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker plainRoot = plain.open();
        plain.bump();
        plainRoot.complete(TestParsers.kind(ParseKind.ROOT));

        assertAll(
                () -> assertThat(plain.finish().dump()).isEqualTo(tracedDump),
                () -> assertThat(tracer.calls()).isNotEmpty());
    }

    /**
     * Records every implemented tracer hook as one literal line.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingTracer implements ParseTracer {

        /**
         * Hook calls in exact invocation order.
         */
        @NotNull
        private final List<String> calls = new ArrayList<>();

        /**
         * Records one classification query.
         *
         * @param position the absolute significant position
         * @param kind the observed kind
         * @param recordedExpectation whether the query records an expectation
         */
        @Override
        public void peek(final int position, @NotNull final SyntaxKind kind,
                         final boolean recordedExpectation) {
            this.calls.add("peek " + position + " " + kind.name() + " " + recordedExpectation);
        }

        /**
         * Records one consume operation.
         *
         * @param position the position before consumption
         * @param kind the final recorded kind
         * @param count the significant token count
         */
        @Override
        public void consume(final int position, @NotNull final SyntaxKind kind, final int count) {
            this.calls.add("consume " + position + " " + kind.name() + " " + count);
        }

        /**
         * Records one marker opening.
         *
         * @param eventIndex the START event index or minus one
         */
        @Override
        public void open(final int eventIndex) {
            this.calls.add("open " + eventIndex);
        }

        /**
         * Records one marker completion.
         *
         * @param eventIndex the START event index or minus one
         * @param kind the completed node kind
         */
        @Override
        public void complete(final int eventIndex, @NotNull final SyntaxKind kind) {
            this.calls.add("complete " + eventIndex + " " + kind.name());
        }

        /**
         * Records one preceding-parent link.
         *
         * @param eventIndex the preceded START event index or minus one
         * @param newEventIndex the parent START event index or minus one
         */
        @Override
        public void precede(final int eventIndex, final int newEventIndex) {
            this.calls.add("precede " + eventIndex + " " + newEventIndex);
        }

        /**
         * Records one marker abandonment.
         *
         * @param eventIndex the abandoned START event index or minus one
         */
        @Override
        public void abandon(final int eventIndex) {
            this.calls.add("abandon " + eventIndex);
        }

        /**
         * Records one parser error entry.
         *
         * @param error the immutable entry
         */
        @Override
        public void error(@NotNull final SyntaxError error) {
            this.calls.add("error " + error.diagnostic().code() + " " + error.position());
        }

        /**
         * Returns an immutable hook-call snapshot.
         *
         * @return calls in exact invocation order
         */
        @NotNull
        private List<String> calls() {
            return List.copyOf(this.calls);
        }
    }
}

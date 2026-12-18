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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.parsercaller.PrintingTracerCaller;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic line formatting and indentation repair by the printing parser tracer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrintingTracerTest {

    @Test
    @DisplayName("expect produces the literal open, expected peek, consume and complete trace")
    void printsExpectedTokenParse() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(ParseTracer.printing(trace, false)));

        final Marker root = parser.open();
        parser.expect(TestParsers.kind(ParseKind.IDENT));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertThat(trace.toString()).isEqualTo("""
                open #0
                  peek @0 IDENT (expected)
                  consume @0 IDENT
                complete #0 ROOT
                """);
    }

    @Test
    @DisplayName("bump produces consumption without a preceding peek")
    void bumpOmitsPeekLine() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(ParseTracer.printing(trace, false)));

        final Marker root = parser.open();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertThat(trace.toString()).isEqualTo("""
                open #0
                  consume @0 IDENT
                complete #0 ROOT
                """);
    }

    @Test
    @DisplayName("gluing, preceding and abandonment use compact count and event-index forms")
    void printsGluingPrecedingAndAbandonment() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                        TestParsers.piece(ParseKind.GT, ">"),
                        TestParsers.piece(ParseKind.GT, ">")),
                ParseOptions.tree().withTracer(ParseTracer.printing(trace, false)));

        final Marker root = parser.open();
        final Marker child = parser.open();
        parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 2);
        final CompletedMarker completed = child.complete(TestParsers.kind(ParseKind.EXPR));
        final Marker parent = completed.precede();
        parser.open().abandon();
        parent.complete(TestParsers.kind(ParseKind.BINARY));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertAll(
                () -> assertThat(trace).contains("consume @0 SHIFT_RIGHT x2\n"),
                () -> assertThat(trace).contains("precede #1 -> #4\n"),
                () -> assertThat(trace).contains("abandon #5\n"));
    }

    @Test
    @DisplayName("error lines include codes, token positions, escaped messages and suppression")
    void printsErrorsAndSuppression() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.tree().withTracer(ParseTracer.printing(trace, false)));

        final Marker root = parser.open();
        parser.bump();
        parser.expect(TestParsers.kind(ParseKind.SEMI));
        parser.expect(TestParsers.kind(ParseKind.SEMI));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertThat(trace.toString()).contains(
                "  error AN0200 @1 \"expected `;`, found end of input\"\n",
                "  error AN0200 @1 \"expected `;`, found end of input\" [suppressed]\n");
    }

    @Test
    @DisplayName("a locationless uncoded diagnostic is escaped and truncated with the house ellipsis")
    void printsUncodedEscapedAndTruncatedMessage() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.tree().withTracer(ParseTracer.printing(trace, false)));
        final Marker root = parser.open();
        final String message = "quote \" newline\n control \u0001 " + "x".repeat(100);

        parser.report(Diagnostic.builder(Severity.ERROR, Message.text(message)).build());
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertAll(
                () -> assertThat(trace).contains("error - @0 \"quote \\\" newline\\n control "),
                () -> assertThat(trace).contains("...\"\n"),
                () -> assertThat(trace.toString()).doesNotContain("\r"));
    }

    @Test
    @DisplayName("value mode omits every negative event-index sentinel")
    void omitsIndicesInValueMode() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withTracer(ParseTracer.printing(trace, false)));

        final Marker root = parser.open();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertAll(
                () -> assertThat(trace.toString()).isEqualTo("""
                        open
                        complete ROOT
                        """),
                () -> assertThat(trace).doesNotContain("#-1"));
    }

    @Test
    @DisplayName("an event index reused after rewind repairs stale open-marker indentation")
    void repairsIndentationAfterRewind() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.tree().withTracer(ParseTracer.printing(trace, false)));
        final Marker root = parser.open();
        final Checkpoint checkpoint = parser.checkpoint();
        parser.open();
        parser.open();

        parser.rewind(checkpoint);
        checkpoint.close();
        final Marker replacement = parser.open();
        replacement.complete(TestParsers.kind(ParseKind.EXPR));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertThat(trace.toString()).isEqualTo("""
                open #0
                  checkpoint @0
                  open #1
                    open #2
                      rewind @0
                  open #1
                  complete #1 EXPR
                complete #0 ROOT
                """);
    }

    @Test
    @DisplayName("a value-mode rewind retains indentation for discarded open markers")
    void retainsValueModeIndentationAfterRewind() {
        final StringBuilder trace = new StringBuilder();
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withTracer(ParseTracer.printing(trace, false)));
        final Checkpoint checkpoint = parser.checkpoint();
        parser.open();
        parser.open();

        parser.rewind(checkpoint);
        checkpoint.close();
        parser.open();
        parser.finish();

        assertThat(trace.toString()).isEqualTo("""
                checkpoint @0
                open
                  open
                    rewind @0
                    open
                """);
    }

    @Test
    @DisplayName("closing a non-innermost tracked marker drops leaked indentation without going negative")
    void repairsNonInnermostAbandonment() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer tracer = ParseTracer.printing(trace, false);

        tracer.open(0);
        tracer.open(1);
        tracer.open(2);
        tracer.abandon(1);
        tracer.abandon(99);

        assertThat(trace.toString()).isEqualTo("""
                open #0
                  open #1
                    open #2
                  abandon #1
                  abandon #99
                """);
    }

    @Test
    @DisplayName("factory rejects null and wraps appendable IO failures")
    void handlesDestinationFailures() {
        final ParseTracer tracer = ParseTracer.printing(new FailingAppendable(), false);

        assertAll(
                () -> assertThatThrownBy(() -> ParseTracer.printing(null, false))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("out"),
                () -> assertThatThrownBy(() -> tracer.open(0))
                        .isInstanceOf(UncheckedIOException.class)
                        .hasCauseInstanceOf(IOException.class));
    }

    @Test
    @DisplayName("method-name mode appends a bounded external caller when one is available")
    void appendsExternalMethodName() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer tracer = ParseTracer.printing(trace, true);

        PrintingTracerCaller.open(tracer);

        assertThat(trace.toString()).isEqualTo("open #0 [PrintingTracerCaller.open]\n");
    }

    @Test
    @DisplayName("method-name mode omits brackets when the first 32 frames are parser-package frames")
    void omitsMethodNameWhenBoundedWalkFindsNoCaller() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer tracer = ParseTracer.printing(trace, true);

        traceThroughParserFrames(tracer, 40);

        assertThat(trace.toString()).isEqualTo("open #0\n");
    }

    @Test
    @DisplayName("reusing a completed tracer appends the next parse without a reset marker")
    void appendsConsecutiveParses() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer tracer = ParseTracer.printing(trace, false);

        for (int index = 0; index < 2; index++) {
            final Parser parser = TestParsers.parser(TestParsers.buffer(),
                    ParseOptions.tree().withTracer(tracer));
            parser.open().complete(TestParsers.kind(ParseKind.ROOT));
            parser.finish();
        }

        assertThat(trace.toString()).isEqualTo("""
                open #0
                complete #0 ROOT
                open #0
                complete #0 ROOT
                """);
    }

    /**
     * Builds enough parser-package frames to exhaust the tracer's bounded stack walk.
     *
     * @param tracer the tracer invoked at the recursion base
     * @param remaining number of parser-package frames still to add
     */
    private static void traceThroughParserFrames(@NotNull final ParseTracer tracer, final int remaining) {
        if (remaining == 0) {
            tracer.open(0);
            return;
        }
        traceThroughParserFrames(tracer, remaining - 1);
    }

    /**
     * Rejects every append operation with an {@link IOException}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Creates an appendable that always fails.
         */
        private FailingAppendable() {
        }

        /**
         * Rejects one character sequence.
         *
         * @param sequence the rejected sequence
         * @return no value because the method always throws
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence) throws IOException {
            throw new IOException("closed");
        }

        /**
         * Rejects one character-sequence range.
         *
         * @param sequence the rejected sequence
         * @param start inclusive range start
         * @param end exclusive range end
         * @return no value because the method always throws
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence, final int start, final int end)
                throws IOException {
            throw new IOException("closed");
        }

        /**
         * Rejects one character.
         *
         * @param character the rejected character
         * @return no value because the method always throws
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(final char character) throws IOException {
            throw new IOException("closed");
        }
    }
}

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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies checkpoint rollback, diagnostic deferral and event mutation undo.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckpointTest {

    @Test
    @DisplayName("rewind removes speculative events, errors and diagnostics")
    void rewindsSpeculativeErrors() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.tree(), diagnostics);
        final Marker root = parser.open();
        final Checkpoint checkpoint = parser.checkpoint();
        parser.error("speculative");
        parser.bumpRemap(TestParsers.kind(ParseKind.NUMBER));

        parser.rewind(checkpoint);
        checkpoint.close();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(checkpoint.isRewound()).isTrue(),
                () -> assertThat(checkpoint.isClosed()).isTrue(),
                () -> assertThat(parser.submittedDiagnostics()).isEmpty(),
                () -> assertThat(diagnostics.snapshot().all()).isEmpty(),
                () -> assertThat(events.errors()).isEmpty(),
                () -> assertThat(events.dump()).contains("IDENT@0..1 \"x\"")
                        .doesNotContain("NUMBER", "speculative"));
    }

    @Test
    @DisplayName("outermost commit emits deferred diagnostics in record order")
    void commitsDeferredDiagnosticsInOrder() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(TestParsers.buffer(), ParseOptions.defaults(), diagnostics);
        final Checkpoint outer = parser.checkpoint();
        parser.error("first");
        final Checkpoint inner = parser.checkpoint();
        parser.report(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
                parser.currentSpan(), "second"));
        inner.close();

        assertAll(
                () -> assertThat(parser.errorReported()).isNull(),
                () -> assertThat(diagnostics.snapshot().all()).isEmpty());

        outer.close();
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(parser.submittedDiagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "second"),
                () -> assertThat(diagnostics.snapshot().all()).hasSize(2),
                () -> assertThat(parser.errorReported()).isNotNull(),
                () -> assertThat(events.errors()).hasSize(2));
    }

    @Test
    @DisplayName("rewind restores a marker completed inside the branch")
    void undoesCompletionMutation() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker marker = parser.open();
        final Checkpoint checkpoint = parser.checkpoint();
        marker.complete(TestParsers.kind(ParseKind.ROOT));

        parser.rewind(checkpoint);
        checkpoint.close();
        marker.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertThat(events.dump()).isEqualTo("""
                ROOT@0..0
                  EOF@0..0 ""
                """);
    }

    @Test
    @DisplayName("rewind restores abandoned starts and forward-parent links")
    void undoesAbandonAndPrecedeMutations() {
        final Parser abandonParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker abandoned = abandonParser.open();
        final Checkpoint abandonCheckpoint = abandonParser.checkpoint();
        abandoned.abandon();
        abandonParser.rewind(abandonCheckpoint);
        abandonCheckpoint.close();
        abandoned.complete(TestParsers.kind(ParseKind.ROOT));
        final String abandonDump = abandonParser.finish().dump();

        final Parser precedeParser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.tree());
        final Marker child = precedeParser.open();
        precedeParser.bump();
        final CompletedMarker completed = child.complete(TestParsers.kind(ParseKind.EXPR));
        final Checkpoint precedeCheckpoint = precedeParser.checkpoint();
        completed.precede();
        precedeParser.rewind(precedeCheckpoint);
        precedeCheckpoint.close();
        final Marker parent = completed.precede();
        parent.complete(TestParsers.kind(ParseKind.ROOT));
        final String precedeDump = precedeParser.finish().dump();

        assertAll(
                () -> assertThat(abandonDump).contains("ROOT@0..0"),
                () -> assertThat(precedeDump).isEqualTo("""
                        ROOT@0..1
                          EXPR@0..1
                            IDENT@0..1 "x"
                          EOF@1..1 ""
                        """));
    }

    @Test
    @DisplayName("rewind retains debug creation sites for markers made open again")
    void restoresDebugMarkerTracking() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.forTests().withTreeMode(TreeMode.EVENTS));
        final Marker first = parser.open();
        parser.open();
        final Checkpoint checkpoint = parser.checkpoint();
        first.complete(TestParsers.kind(ParseKind.EXPR));

        parser.rewind(checkpoint);
        checkpoint.close();
        first.complete(TestParsers.kind(ParseKind.ROOT));

        assertThatIllegalStateException().isThrownBy(parser::finish)
                .withMessageContaining("open parser markers at event indices [1]")
                .withMessageContaining("event 1 created at");
    }

    @Test
    @DisplayName("rewind restores whether a visible nesting overflow was already reported")
    void restoresNestingOverflowEmissionState() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")),
                ParseOptions.defaults().withMaxNesting(1));
        final NestingScope outer = parser.nest();
        final Checkpoint checkpoint = parser.checkpoint();
        final NestingScope speculativeOverflow = parser.nest();
        speculativeOverflow.close();

        parser.rewind(checkpoint);
        checkpoint.close();
        final NestingScope retainedOverflow = parser.nest();
        retainedOverflow.close();
        outer.close();
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(parser.submittedDiagnostics()).hasSize(1),
                () -> assertThat(events.errors()).hasSize(1),
                () -> assertThat(events.errors().getFirst().suppressed()).isFalse(),
                () -> assertThat(events.errors().getFirst().diagnostic().code())
                        .isSameAs(ParseCodes.NESTING_TOO_DEEP));
    }

    @Test
    @DisplayName("rewind restores the nesting depth that keys the repeated-error run")
    void restoresRepeatedErrorNestingDepth() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")),
                ParseOptions.defaults().withRepeatedErrorThreshold(2));
        parser.error("first");
        final Checkpoint checkpoint = parser.checkpoint();
        final NestingScope speculative = parser.nest();
        parser.bump();
        parser.error("speculative depth");

        parser.rewind(checkpoint);
        speculative.close();
        checkpoint.close();
        parser.error("second");

        assertThatThrownBy(() -> parser.error("third"))
                .isInstanceOfSatisfying(GrammarException.class,
                        exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS));
    }

    @Test
    @DisplayName("checkpoints enforce ownership, LIFO order and one rewind")
    void enforcesLifecycle() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final Parser foreignParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final Checkpoint outer = parser.checkpoint();
        final Checkpoint inner = parser.checkpoint();
        final Checkpoint foreign = foreignParser.checkpoint();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> parser.rewind(null))
                        .withMessage("checkpoint"),
                () -> assertThatIllegalStateException().isThrownBy(() -> parser.rewind(outer))
                        .withMessageContaining("innermost"),
                () -> assertThatIllegalStateException().isThrownBy(() -> parser.rewind(foreign))
                        .withMessageContaining("another parser"),
                () -> assertThatIllegalStateException().isThrownBy(outer::close)
                        .withMessageContaining("LIFO"));

        parser.rewind(inner);
        assertThatIllegalStateException().isThrownBy(() -> parser.rewind(inner))
                .withMessageContaining("already rewound");
        inner.close();
        outer.close();
        foreign.close();
        assertThatIllegalStateException().isThrownBy(() -> parser.rewind(inner))
                .withMessageContaining("closed");
    }

    @Test
    @DisplayName("checkpoint and rewind tracer hooks fire at the restored position")
    void notifiesTracer() {
        final RecordingTracer tracer = new RecordingTracer();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")),
                ParseOptions.defaults().withTracer(tracer));
        final Checkpoint checkpoint = parser.checkpoint();
        parser.bump();
        parser.rewind(checkpoint);
        checkpoint.close();

        assertThat(tracer.trace.toString()).isEqualTo("checkpoint=0;rewind=0;");
    }

    /**
     * Records only speculation lifecycle callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingTracer implements ParseTracer {

        /**
         * Callback trace in invocation order.
         */
        @NotNull
        private final StringBuilder trace = new StringBuilder();

        /**
         * Records one checkpoint position.
         *
         * @param position the captured significant-token position
         */
        @Override
        public void checkpoint(final int position) {
            this.trace.append("checkpoint=").append(position).append(';');
        }

        /**
         * Records one restored position.
         *
         * @param position the restored significant-token position
         */
        @Override
        public void rewind(final int position) {
            this.trace.append("rewind=").append(position).append(';');
        }
    }

    @Test
    @DisplayName("outermost rewind commits errors recorded after the rewind")
    void commitsErrorsRecordedAfterRewind() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.tree(), diagnostics);
        final Marker root = parser.open();
        final Checkpoint checkpoint = parser.checkpoint();
        parser.error("speculative");

        parser.rewind(checkpoint);
        parser.error("retained");
        checkpoint.close();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(parser.submittedDiagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("retained"),
                () -> assertThat(diagnostics.snapshot().all()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("retained"),
                () -> assertThat(parser.errorReported()).isNotNull(),
                () -> assertThat(events.errors()).extracting(error -> error.diagnostic().message().toPlainString())
                        .containsExactly("retained"));
    }

    @Test
    @DisplayName("error count includes suppressed and explicitly reported entries")
    void countsEveryErrorEntry() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.defaults());

        assertThat(parser.errorCount()).isZero();
        parser.error("first");
        parser.error("suppressed");
        parser.report(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
                parser.currentSpan(), "reported"));

        assertThat(parser.errorCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("rewind restores the captured error count")
    void rewindsErrorCount() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.defaults());
        parser.error("retained");
        final Checkpoint checkpoint = parser.checkpoint();
        parser.error("discarded");

        assertThat(parser.errorCount()).isEqualTo(2);
        parser.rewind(checkpoint);
        checkpoint.close();

        assertThat(parser.errorCount()).isOne();
    }

    @Test
    @DisplayName("error count remains available after finish and includes trailing input")
    void countsTrailingInputAfterFinish() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.defaults());

        parser.finish();

        assertThat(parser.errorCount()).isOne();
    }

    @Test
    @DisplayName("rewind restores an abandoned start below the checkpoint event boundary")
    void restoresAbandonedStartBelowCheckpointEventBoundary() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"), TestParsers.piece(ParseKind.IDENT, "b")), ParseOptions.tree());
        final Marker root = parser.open();
        final Marker child = parser.open();
        final Checkpoint checkpoint = parser.checkpoint();
        child.abandon();
        parser.bump();

        parser.rewind(checkpoint);
        checkpoint.close();
        child.complete(TestParsers.kind(ParseKind.EXPR));
        parser.bump();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));

        assertThat(parser.finish().dump()).isEqualTo("""
                ROOT@0..2
                  EXPR@0..0
                  IDENT@0..1 "a"
                  IDENT@1..2 "b"
                  EOF@2..2 ""
                """);
    }

}

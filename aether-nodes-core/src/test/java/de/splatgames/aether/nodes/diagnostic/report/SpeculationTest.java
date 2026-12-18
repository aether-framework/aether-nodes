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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies speculation buffering, proof delegation, nesting limits and lifecycle rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpeculationTest {

    @Test
    @DisplayName("closing an uncommitted error drops its buffer and invalidates its proof")
    void discardsUncommittedError() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Speculation speculation = diagnostics.speculate();
        final ErrorReported proof = diagnostics.error("tentative error");

        assertAll(
                () -> assertThat(speculation.hasErrors()).isTrue(),
                () -> assertThat(speculation.size()).isOne(),
                () -> assertThat(speculation.buffered()).hasSize(1),
                () -> assertThat(diagnostics.hasErrors()).isFalse(),
                () -> assertThat(diagnostics.vouchesFor(proof)).isFalse());

        speculation.close();

        assertAll(
                () -> assertThat(speculation.buffered()).isEmpty(),
                () -> assertThat(speculation.hasErrors()).isFalse(),
                () -> assertThat(diagnostics.snapshot()).isEmpty(),
                () -> assertThat(diagnostics.vouchesFor(proof)).isFalse(),
                () -> assertThat(speculation.toString()).isEqualTo("Speculation[discarded, size=0]"));
    }

    @Test
    @DisplayName("inner commit delegates proof validity to a discarded outer frame")
    void invalidatesInnerProofWithOuterDiscard() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Speculation outer = diagnostics.speculate();
        final Speculation inner = diagnostics.speculate();
        final ErrorReported proof = diagnostics.error("inner error");

        inner.commit();
        outer.close();

        assertAll(
                () -> assertThat(inner.isCommitted()).isTrue(),
                () -> assertThat(diagnostics.snapshot()).isEmpty(),
                () -> assertThat(diagnostics.vouchesFor(proof)).isFalse());
    }

    @Test
    @DisplayName("nested commits preserve emission order and validate delegated proofs")
    void commitsNestedBuffersInOrder() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Speculation outer = diagnostics.speculate();
        diagnostics.warning(de.splatgames.aether.nodes.source.Span.of(0, 0, 1), "outer first");
        final Speculation inner = diagnostics.speculate();
        final ErrorReported proof = diagnostics.error("inner error");
        inner.commit();
        diagnostics.info(de.splatgames.aether.nodes.source.Span.of(0, 1, 2), "outer last");

        outer.commit();

        assertAll(
                () -> assertThat(diagnostics.snapshot().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("outer first", "inner error", "outer last"),
                () -> assertThat(diagnostics.vouchesFor(proof)).isTrue(),
                () -> assertThat(outer.isCommitted()).isTrue());
    }

    @Test
    @DisplayName("a failed outer commit resumes without replaying retained diagnostics")
    void resumesOutermostCommitAfterSinkFailure() {
        final AtomicInteger sinkCalls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("sink failed");
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.TESTING)
                .sink(diagnostic -> {
                    if (sinkCalls.incrementAndGet() == 2) {
                        throw failure;
                    }
                })
                .build();
        final Speculation speculation = diagnostics.speculate();
        final ErrorReported proof = diagnostics.error("first");
        diagnostics.error("second");
        diagnostics.error("third");

        assertThatThrownBy(speculation::commit).isSameAs(failure);

        assertAll(
                () -> assertThat(diagnostics.snapshot().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "second"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2),
                () -> assertThat(diagnostics.vouchesFor(proof)).isFalse());

        speculation.commit();

        assertAll(
                () -> assertThat(diagnostics.snapshot().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "second", "third"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(3),
                () -> assertThat(diagnostics.vouchesFor(proof)).isTrue(),
                () -> assertThat(sinkCalls).hasValue(3),
                () -> assertThat(speculation.isCommitted()).isTrue());
    }

    @Test
    @DisplayName("closing an interrupted outer commit keeps proof for retained errors")
    void closesInterruptedOutermostCommit() {
        final AtomicInteger sinkCalls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("sink failed");
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.TESTING)
                .sink(diagnostic -> {
                    if (sinkCalls.incrementAndGet() == 2) {
                        throw failure;
                    }
                })
                .build();
        final Speculation speculation = diagnostics.speculate();
        final ErrorReported proof = diagnostics.error("first");
        diagnostics.error("second");

        assertThatThrownBy(speculation::commit).isSameAs(failure);
        speculation.close();

        assertAll(
                () -> assertThat(diagnostics.snapshot().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "second"),
                () -> assertThat(diagnostics.vouchesFor(proof)).isTrue(),
                () -> assertThat(speculation.isCommitted()).isTrue());
    }

    @Test
    @DisplayName("bugs and fatal errors bypass the speculation buffer")
    void bypassesForNonDeferrableDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.create();
        try (Speculation speculation = diagnostics.speculate()) {
            final ErrorReported bug = diagnostics.bug(null, "bug");
            final FatalDiagnosticException fatal = diagnostics.fatal(
                    Diagnostic.builder(Severity.ERROR, Message.text("fatal")).build());

            assertAll(
                    () -> assertThat(speculation.size()).isZero(),
                    () -> assertThat(diagnostics.snapshot().all())
                            .extracting(diagnostic -> diagnostic.message().toPlainString())
                            .containsExactly("bug", "fatal"),
                    () -> assertThat(diagnostics.vouchesFor(bug)).isTrue(),
                    () -> assertThat(diagnostics.vouchesFor(fatal.proof())).isTrue());
        }
    }

    @Test
    @DisplayName("only the innermost frame may commit or close while nested")
    void requiresInnermostFrame() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Speculation outer = diagnostics.speculate();
        final Speculation inner = diagnostics.speculate();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(outer::commit)
                        .withMessageContaining("innermost"),
                () -> assertThatIllegalStateException().isThrownBy(outer::close)
                        .withMessageContaining("innermost"));

        inner.close();
        outer.close();
    }

    @Test
    @DisplayName("close is idempotent while commit after close and repeated commit are rejected")
    void enforcesTerminalLifecycle() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Speculation discarded = diagnostics.speculate();
        discarded.close();
        discarded.close();
        final Speculation committed = diagnostics.speculate();
        committed.commit();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(discarded::commit),
                () -> assertThatIllegalStateException().isThrownBy(committed::commit),
                () -> {
                    committed.close();
                    committed.close();
                    assertThat(committed.isCommitted()).isTrue();
                });
    }

    @Test
    @DisplayName("buffered returns an unmodifiable snapshot independent of later discard")
    void returnsUnmodifiableSnapshot() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Speculation speculation = diagnostics.speculate();
        diagnostics.error("error");
        final List<Diagnostic> snapshot = speculation.buffered();

        assertThatThrownBy(snapshot::clear).isInstanceOf(UnsupportedOperationException.class);
        speculation.close();

        assertAll(
                () -> assertThat(snapshot).hasSize(1),
                () -> assertThat(speculation.buffered()).isEmpty());
    }

    @Test
    @DisplayName("finish reports an interrupted outermost commit that the caller abandons")
    void reportsAbandonedInterruptedOutermostCommit() {
        final AtomicInteger sinkCalls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("sink failed");
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.TESTING)
                .sink(diagnostic -> {
                    if (sinkCalls.incrementAndGet() == 2) {
                        throw failure;
                    }
                })
                .build();
        final Speculation speculation = diagnostics.speculate();
        final ErrorReported proof = diagnostics.error("first");
        diagnostics.error("second");
        diagnostics.error("third");

        assertThatThrownBy(speculation::commit).isSameAs(failure);
        final de.splatgames.aether.nodes.diagnostic.DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(result.all()).extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly(
                                "first",
                                "second",
                                "a diagnostic speculation was never closed; 3 buffered diagnostics were discarded"),
                () -> assertThat(result.codeIds()).containsExactly("AN1111"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(3),
                () -> assertThat(diagnostics.vouchesFor(proof)).isFalse());
    }

    @Test
    @DisplayName("nested speculation frames reject commit and close after collector finish")
    void rejectsNestedFrameClosureAfterFinish() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Speculation outer = diagnostics.speculate();
        final Speculation inner = diagnostics.speculate();
        diagnostics.error("buffered");

        diagnostics.finish();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(inner::commit)
                        .withMessageContaining("not open"),
                () -> assertThatIllegalStateException().isThrownBy(outer::close)
                        .withMessageContaining("not open"));
    }

    @Test
    @DisplayName("exactly one thousand twenty-four nested frames are allowed")
    void capsSpeculationDepth() {
        final Diagnostics diagnostics = Diagnostics.create();
        final List<Speculation> frames = new ArrayList<>();
        for (int index = 0; index < 1_024; index++) {
            frames.add(diagnostics.speculate());
        }

        assertThatIllegalStateException().isThrownBy(diagnostics::speculate)
                .withMessageContaining("1024");

        for (int index = frames.size() - 1; index >= 0; index--) {
            frames.get(index).close();
        }
        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("a full-depth delegated proof chain resolves iteratively")
    void resolvesMaximumProofChain() {
        final Diagnostics diagnostics = Diagnostics.create();
        final List<Speculation> frames = new ArrayList<>();
        for (int index = 0; index < 1_024; index++) {
            frames.add(diagnostics.speculate());
        }
        final ErrorReported proof = diagnostics.error("deep error");
        for (int index = frames.size() - 1; index >= 0; index--) {
            frames.get(index).commit();
        }

        assertAll(
                () -> assertThat(diagnostics.vouchesFor(proof)).isTrue(),
                () -> assertThat(diagnostics.snapshot()).hasSize(1));
    }
}

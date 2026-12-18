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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every abort shape, stackless behaviour, diagnostics and serialization fallbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluationAbortTest {

    @Test
    @DisplayName("every abort kind binds its literal diagnostic headline")
    void bindsMessagesAndKinds() {
        final GuestStackTrace empty = GuestStackTrace.empty();
        final StepLimitExceeded steps = new StepLimitExceeded(10L, false, empty);
        final CallDepthExceeded depth = new CallDepthExceeded(3, 3, false, empty);
        final CallDepthExceeded nativeStack = new CallDepthExceeded(10_000, 5_000, true, empty);
        final AllocationLimitExceeded units = new AllocationLimitExceeded(
                100L, 41L, AllocationUnit.UNITS, empty);
        final AllocationLimitExceeded heap = new AllocationLimitExceeded(
                1_048_576L, 1_048_577L, AllocationUnit.HEAP_BYTES, empty);
        final OutputLimitExceeded output = new OutputLimitExceeded(100L, 41L, empty);
        final DeadlineExceeded deadline = new DeadlineExceeded(Duration.ofMillis(50L), empty);
        final EvaluationCancelled cancelled = new EvaluationCancelled(false, true, empty);
        final ThunkCycleDetected cycle = new ThunkCycleDetected(
                List.of(new GuestFrame("a", null), new GuestFrame("a", null)), empty);

        assertAll(
                () -> assertThat(steps.kind()).isSameAs(AbortKind.STEPS),
                () -> assertThat(steps.getMessage()).isEqualTo("evaluation exceeded the step limit of 10"),
                () -> assertThat(depth.kind()).isSameAs(AbortKind.CALL_DEPTH),
                () -> assertThat(depth.getMessage()).isEqualTo(
                        "evaluation exceeded the call depth limit of 3"),
                () -> assertThat(nativeStack.getMessage()).isEqualTo(
                        "evaluation exhausted the native stack at call depth 5000"),
                () -> assertThat(units.kind()).isSameAs(AbortKind.ALLOCATION),
                () -> assertThat(units.getMessage()).isEqualTo(
                        "evaluation exceeded the allocation limit of 100 units (requested 41)"),
                () -> assertThat(heap.getMessage()).isEqualTo(
                        "evaluation exceeded the heap allocation guard of 1048576 bytes"),
                () -> assertThat(output.kind()).isSameAs(AbortKind.OUTPUT),
                () -> assertThat(output.getMessage()).isEqualTo(
                        "evaluation exceeded the output limit of 100 characters"),
                () -> assertThat(deadline.kind()).isSameAs(AbortKind.DEADLINE),
                () -> assertThat(deadline.getMessage()).isEqualTo(
                        "evaluation exceeded its deadline of 50 ms"),
                () -> assertThat(cancelled.kind()).isSameAs(AbortKind.CANCELLED),
                () -> assertThat(cancelled.getMessage()).isEqualTo("evaluation was cancelled"),
                () -> assertThat(cycle.kind()).isSameAs(AbortKind.CYCLE),
                () -> assertThat(cycle.getMessage()).isEqualTo("cyclic evaluation of a"));
    }

    @Test
    @DisplayName("aborts are stackless and suppression-free")
    void remainsStackless() {
        final StepLimitExceeded abort = new StepLimitExceeded(1L, false, GuestStackTrace.empty());
        abort.addSuppressed(new IllegalStateException("ignored"));
        assertAll(
                () -> assertThat(abort.getStackTrace()).isEmpty(),
                () -> assertThat(abort.getSuppressed()).isEmpty(),
                () -> assertThat(abort.toString()).endsWith(": evaluation exceeded the step limit of 1"));
    }

    @Test
    @DisplayName("diagnostics carry the innermost label, subtype details, trace and elision note")
    void convertsToDiagnostics() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "abc"));
        final Span span = unit.span(0, 1);
        final List<GuestFrame> retained = new ArrayList<>();
        for (int index = 0; index < GuestStackTrace.MAX_FRAMES; index++) {
            retained.add(new GuestFrame("f", index == 0 ? span : null));
        }
        final GuestStackTrace trace = GuestStackTrace.of(retained, 3_977);
        final StepLimitExceeded shared = new StepLimitExceeded(10L, true, trace);
        final Diagnostic diagnostic = shared.toDiagnostic();

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(RuntimeCodes.STEP_LIMIT_EXCEEDED),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(span),
                () -> assertThat(diagnostic.trace()).hasSize(1_024),
                () -> assertThat(diagnostic.notes()).hasSize(2),
                () -> assertThat(diagnostic.notes().get(0).message().toPlainString()).isEqualTo(
                        "the limit is shared with other phases"),
                () -> assertThat(diagnostic.notes().get(1).message().toPlainString()).isEqualTo(
                        "3977 guest frames between the innermost 512 and the outermost 512 are omitted"));
    }

    @Test
    @DisplayName("native stack diagnostics include actionable help")
    void addsNativeStackHelp() {
        final Diagnostic diagnostic = new CallDepthExceeded(
                10_000, 5_000, true, GuestStackTrace.empty()).toDiagnostic();
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(RuntimeCodes.NATIVE_STACK_EXHAUSTED),
                () -> assertThat(diagnostic.notes()).hasSize(1),
                () -> assertThat(diagnostic.notes().get(0).message().toPlainString()).isEqualTo(
                        "lower the call depth limit or raise the evaluation stack size"));
    }

    @Test
    @DisplayName("cycle diagnostics describe dependency transitions in order and validate non-empty chains")
    void describesCycle() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "abc"));
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final ThunkCycleDetected cycle = new ThunkCycleDetected(List.of(
                new GuestFrame("a", first),
                new GuestFrame("b", second),
                new GuestFrame("a", first)), GuestStackTrace.empty());
        final Diagnostic diagnostic = cycle.toDiagnostic();

        assertAll(
                () -> assertThat(cycle.chain()).hasSize(3),
                () -> assertThat(diagnostic.notes()).hasSize(2),
                () -> assertThat(diagnostic.notes().get(0).message().toPlainString()).isEqualTo("which requires b"),
                () -> assertThat(diagnostic.notes().get(0).labels().get(0).span()).isEqualTo(second),
                () -> assertThat(diagnostic.notes().get(1).message().toPlainString()).isEqualTo("which requires a"),
                () -> assertThat(diagnostic.notes().get(1).labels().get(0).span()).isEqualTo(first),
                () -> assertThat(new ThunkCycleDetected(List.of(
                        new GuestFrame("a", null), new GuestFrame("a", null)), GuestStackTrace.empty())
                        .toDiagnostic().notes()).singleElement().satisfies(note -> {
                            assertThat(note.message().toPlainString()).isEqualTo("which requires a");
                            assertThat(note.labels()).isEmpty();
                        }),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ThunkCycleDetected(List.of(), GuestStackTrace.empty()))
                        .withMessage("chain must not be empty"));
    }

    @Test
    @DisplayName("report emits a vouched error and rejects a finished collector")
    void reportsThroughCollector() {
        final StepLimitExceeded abort = new StepLimitExceeded(10L, false, GuestStackTrace.empty());
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = abort.report(diagnostics);
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(reported).hasSize(1),
                () -> assertThat(reported.get(0).code()).isSameAs(RuntimeCodes.STEP_LIMIT_EXCEEDED),
                () -> assertThatIllegalStateException().isThrownBy(() -> abort.report(diagnostics)));
    }

    @Test
    @DisplayName("serialization preserves scalars while transient traces and chains become empty")
    void serializesWithSafeTransientFallbacks() throws IOException, ClassNotFoundException {
        final StepLimitExceeded steps = roundTrip(
                new StepLimitExceeded(10L, true, GuestStackTrace.of(
                        List.of(new GuestFrame("f", null)), 0)));
        final ThunkCycleDetected cycle = roundTrip(new ThunkCycleDetected(
                List.of(new GuestFrame("a", null), new GuestFrame("a", null)),
                GuestStackTrace.of(List.of(new GuestFrame("f", null)), 0)));

        assertAll(
                () -> assertThat(steps.kind()).isSameAs(AbortKind.STEPS),
                () -> assertThat(steps.limit()).isEqualTo(10L),
                () -> assertThat(steps.sharedBudget()).isTrue(),
                () -> assertThat(steps.guestStackTrace()).isSameAs(GuestStackTrace.empty()),
                () -> assertThat(cycle.chain()).isEmpty(),
                () -> assertThat(cycle.guestStackTrace()).isSameAs(GuestStackTrace.empty()));
    }

    /**
     * Serializes and deserializes one abort subtype through standard Java object streams.
     *
     * @param value the serializable abort
     * @param <A> the concrete subtype
     * @return the deserialized subtype
     * @throws IOException if object-stream encoding or decoding fails
     * @throws ClassNotFoundException if the local subtype cannot be resolved while decoding
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <A extends EvaluationAbort> A roundTrip(@NotNull final A value)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(value);
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (A) input.readObject();
        }
    }
}

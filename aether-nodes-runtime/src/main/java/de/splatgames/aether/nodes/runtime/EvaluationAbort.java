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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Stops guest evaluation after a resource, cancellation or cycle condition and carries a guest stack trace.
 *
 * <p>Aborts are unchecked, stackless and suppression-free. The closed subtype set and {@link AbortKind} values are
 * frozen. A language-level catch construct must not intercept an abort: host code implementing such a construct
 * catches an abort only to rethrow the same instance. The {@link ExecutionContext} that creates an abort is permanently
 * poisoned and rethrows that instance from every later operation that could perform guest work.
 *
 * <h2>Diagnostics</h2>
 * {@link #toDiagnostic()} creates an error with the innermost known location as its primary label and all retained
 * guest frames in innermost-first order. {@link #report(Diagnostics)} emits it and returns the collector's proof.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=guestCalls :
 * final GuestCallSite call = new GuestCallSite("f", null);
 * final ExecutionContext context = ExecutionContext.builder()
 *         .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(3))
 *         .build();
 * final Diagnostics diagnostics = Diagnostics.create();
 * try {
 *     while (true) {
 *         context.enterCall(call);
 *         context.step();
 *     }
 * } catch (final EvaluationAbort abort) {
 *     abort.report(diagnostics);
 * }
 * final Diagnostic reported = diagnostics.finish().get(0);
 * return Objects.requireNonNull(reported.code()).id() + " with " + reported.trace().size() + " frames";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * An abort is immutable after construction and safe to share. Guest frames are omitted by Java serialization because
 * source-lineage values are not serializable; a deserialized abort therefore exposes an empty guest trace.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#abort()
 */
public abstract sealed class EvaluationAbort extends RuntimeException
        permits StepLimitExceeded, CallDepthExceeded, AllocationLimitExceeded, OutputLimitExceeded,
                DeadlineExceeded, EvaluationCancelled, ThunkCycleDetected {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Captured guest frames; Java deserialization leaves the transient field {@code null}.
     */
    @Nullable
    private final transient GuestStackTrace trace;

    /**
     * Creates a stackless abort with a captured guest trace.
     *
     * @param trace the immutable guest trace
     * @throws NullPointerException if {@code trace} is {@code null}
     */
    EvaluationAbort(@NotNull final GuestStackTrace trace) {
        super(null, null, false, false);
        this.trace = Objects.requireNonNull(trace, "trace");
    }

    /**
     * Returns the stable abort classification.
     *
     * @return the subtype's frozen kind
     */
    @NotNull
    public abstract AbortKind kind();

    /**
     * Returns the captured guest stack trace.
     *
     * @return the original trace, or the shared empty trace after Java deserialization
     */
    @NotNull
    public final GuestStackTrace guestStackTrace() {
        return this.trace == null ? GuestStackTrace.empty() : this.trace;
    }

    /**
     * Computes the diagnostic headline from the subtype's code and current scalar fields.
     *
     * @return the plain bound diagnostic message
     */
    @NotNull
    @Override
    public final String getMessage() {
        return this.code().template().bind(this.arguments()).toPlainString();
    }

    /**
     * Creates an error diagnostic carrying subtype details and retained guest frames.
     *
     * <p>When the trace omitted middle frames, the diagnostic adds a note with the exact omitted count after all
     * subtype-specific notes.
     *
     * @return a new immutable error diagnostic
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    @SuppressWarnings("CheckReturnValue")
    public final Diagnostic toDiagnostic() {
        final GuestStackTrace guestTrace = this.guestStackTrace();
        final Diagnostic.Builder builder = Diagnostic.builder(
                this.code(), this.code().template().bind(this.arguments()));
        if (!guestTrace.frames().isEmpty() && guestTrace.frames().get(0).location() != null) {
            builder.label(Label.primary(guestTrace.frames().get(0).location()));
        }
        this.addDetails(builder);
        final java.util.List<TraceFrame> traceFrames = guestTrace.toTraceFrames();
        for (int index = 0; index < traceFrames.size(); index++) {
            builder.trace(traceFrames.get(index));
        }
        if (guestTrace.elidedFrames() > 0) {
            builder.note(guestTrace.elidedFrames()
                    + " guest frames between the innermost 512 and the outermost 512 are omitted");
        }
        return builder.build();
    }

    /**
     * Emits the abort diagnostic into an open collector.
     *
     * @param diagnostics the target collector
     * @return the non-null proof accepted by the collector
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalStateException if the collector is finished or unexpectedly accepts no error proof
     */
    @NotNull
    public final ErrorReported report(@NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final ErrorReported proof = diagnostics.emit(this.toDiagnostic());
        if (proof == null) {
            throw new IllegalStateException("the collector accepted no proof for an evaluation abort");
        }
        return proof;
    }

    /**
     * Returns the diagnostic declaration associated with the concrete abort shape.
     *
     * @return the error code used for the current field values
     */
    @NotNull
    abstract RuntimeCodes code();

    /**
     * Creates the complete message-template arguments for the concrete abort.
     *
     * @return a fresh array containing exactly the code template's arguments
     */
    @NotNull
    abstract Arg[] arguments();

    /**
     * Adds subtype-specific notes or help after the primary label and before trace frames.
     *
     * @param builder the diagnostic builder owned by {@link #toDiagnostic()}
     * @throws NullPointerException if {@code builder} is {@code null}
     */
    void addDetails(@NotNull final Diagnostic.Builder builder) {
        Objects.requireNonNull(builder, "builder");
    }
}

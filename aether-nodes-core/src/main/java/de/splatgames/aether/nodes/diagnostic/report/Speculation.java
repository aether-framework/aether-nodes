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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Buffers non-bug diagnostics until a tentative operation commits or is abandoned.
 *
 * <p>Only the innermost open speculation may commit or close. Committing a nested frame appends its diagnostics to the
 * enclosing frame in emission order; committing the outermost frame submits them to the collector pipeline after
 * policy mapping. If a sink throws during that replay, another {@link #commit()} resumes with the next buffered
 * diagnostic without repeating the processed prefix. If neither operation completes the detached frame,
 * {@link Diagnostics#finish()} reports it as unclosed. Closing an uncommitted frame discards its buffer and
 * invalidates proofs returned from its errors. Bugs, delayed bugs, stash operations and internal-error conversion are
 * non-deferrable.
 *
 * <h2>Tentative parsing</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=speculativeParse :
 * final ErrorReported proof;
 * try (Speculation speculation = diagnostics.speculate()) {
 *     proof = diagnostics.error(span, "expected a type argument");
 *     if (keepAlternative) {
 *         speculation.commit();
 *     }
 * }
 * return diagnostics.vouchesFor(proof);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle and thread safety</h2>
 * {@link #close()} is idempotent after it closes or discards a frame. Closing a committed frame changes only its local
 * state; its committed diagnostics remain accepted. Commit and close of an active frame reject use after the owning
 * collector finishes. Instances are mutable and confined to the owning collector's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#speculate()
 */
public final class Speculation implements AutoCloseable {

    /**
     * Collector whose stack owns this frame.
     */
    @NotNull
    private final Diagnostics collector;

    /**
     * Buffered diagnostics in effective-severity emission order.
     */
    @NotNull
    private final ArrayList<Diagnostic> buffer = new ArrayList<>();

    /**
     * Lazily created pending scope for buffered errors.
     */
    @Nullable
    private ProofScope scope;

    /**
     * Number of buffered error and bug severities.
     */
    private int errorCount;

    /**
     * Number of outermost replay entries processed before a sink failure or successful commit.
     */
    private int replayedDiagnostics;

    /**
     * Number of replayed outermost errors whose proofs may survive an interrupted commit close.
     */
    private int replayedErrors;

    /**
     * Current frame lifecycle.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Creates a frame already pushed by its owning collector.
     *
     * @param collector the owning collector
     * @throws NullPointerException if {@code collector} is {@code null}
     */
    Speculation(@NotNull final Diagnostics collector) {
        this.collector = Objects.requireNonNull(collector, "collector");
    }

    /**
     * Reports whether the current buffer contains an effective error.
     *
     * @return {@code true} when at least one buffered diagnostic is an error or bug
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.errorCount != 0;
    }

    /**
     * Returns the current number of buffered diagnostics.
     *
     * @return the non-negative buffer size
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.buffer.size();
    }

    /**
     * Returns an unmodifiable snapshot in buffer order.
     *
     * <p>A discarded frame returns an empty list. A committed or closed frame retains its diagnostic snapshot for
     * inspection.
     *
     * @return an unmodifiable copy of the current buffer
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> buffered() {
        return List.copyOf(this.buffer);
    }

    /**
     * Commits the innermost open frame.
     *
     * <p>Diagnostics append to an enclosing frame or are accepted by the collector in original order. A proof from an
     * inner frame delegates to the enclosing frame until that frame commits or is discarded. When a root sink throws
     * during outermost replay, a later call resumes after the diagnostic already processed and counted before the
     * sink invocation.
     *
     * @throws IllegalStateException if the collector is not open, the frame has already committed, or the frame is not
     *                               the collector's innermost frame when starting a commit
     */
    public void commit() {
        if (this.state == State.OPEN || this.state == State.COMMITTING) {
            this.collector.requireOpen();
        }
        if (this.state == State.OPEN) {
            this.collector.requireInnermost(this);
            this.collector.popSpeculation(this);
            final Speculation outer = this.collector.currentSpeculation();
            if (outer != null) {
                outer.absorb(this.buffer);
                if (this.scope != null) {
                    this.scope.linkTo(outer.ensureScope());
                }
                this.state = State.COMMITTED;
                return;
            }
            this.state = State.COMMITTING;
            this.collector.registerCommittingSpeculation(this);
        } else if (this.state != State.COMMITTING) {
            throw new IllegalStateException("speculation is not open: " + this.state.name().toLowerCase(Locale.ROOT));
        }
        while (this.replayedDiagnostics < this.buffer.size()) {
            final Diagnostic diagnostic = this.buffer.get(this.replayedDiagnostics);
            this.replayedDiagnostics++;
            if (diagnostic.severity().isError()) {
                this.replayedErrors++;
            }
            this.collector.acceptDeferred(diagnostic);
        }
        if (this.scope != null) {
            this.scope.validate();
        }
        this.collector.unregisterCommittingSpeculation(this);
        this.state = State.COMMITTED;
    }

    /**
     * Reports whether the frame committed, including after it was subsequently closed.
     *
     * @return {@code true} in the committed or closed-after-commit state
     */
    @Contract(pure = true)
    public boolean isCommitted() {
        return this.state == State.COMMITTED || this.state == State.CLOSED;
    }

    /**
     * Closes the frame idempotently, discarding it when it was not committed.
     *
     * <p>Closing an outermost commit interrupted by a sink abandons its unreplayed suffix. Its proof remains valid
     * only when an error was already processed and counted before the interruption.
     *
     * @throws IllegalStateException if an active frame's collector is not open or an open frame is not innermost
     */
    @Override
    public void close() {
        if (this.state == State.CLOSED || this.state == State.DISCARDED) {
            return;
        }
        if (this.state == State.COMMITTED) {
            this.state = State.CLOSED;
            return;
        }
        this.collector.requireOpen();
        if (this.state == State.COMMITTING) {
            if (this.scope != null) {
                if (this.replayedErrors == 0) {
                    this.scope.discard();
                } else {
                    this.scope.validate();
                }
            }
            this.collector.unregisterCommittingSpeculation(this);
            this.state = State.CLOSED;
            return;
        }
        this.collector.requireInnermost(this);
        this.collector.popSpeculation(this);
        if (this.scope != null) {
            this.scope.discard();
        }
        this.buffer.clear();
        this.errorCount = 0;
        this.state = State.DISCARDED;
    }

    /**
     * Buffers one effective diagnostic and returns a lazily scoped proof for an error.
     *
     * @param diagnostic the policy-mapped non-bug diagnostic
     * @return a pending proof for an error, otherwise {@code null}
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalStateException if the frame is not open
     */
    @Nullable
    ErrorReported buffer(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.checkOpen();
        this.buffer.add(diagnostic);
        if (diagnostic.severity().isError()) {
            this.errorCount++;
            return this.ensureScope().proof();
        }
        return null;
    }

    /**
     * Appends a committed nested buffer without copying its diagnostic values.
     *
     * @param diagnostics the nested diagnostics in emission order
     */
    private void absorb(@NotNull final List<Diagnostic> diagnostics) {
        this.checkOpen();
        for (final Diagnostic diagnostic : diagnostics) {
            this.buffer.add(diagnostic);
            if (diagnostic.severity().isError()) {
                this.errorCount++;
            }
        }
    }

    /**
     * Returns the lazily created pending scope associated with this frame's root collector.
     *
     * @return the unique pending scope
     */
    @NotNull
    private ProofScope ensureScope() {
        if (this.scope == null) {
            this.scope = ProofScope.pending(this.collector.rootScope());
        }
        return this.scope;
    }

    /**
     * Rejects commit, buffering and internal absorption after the open state.
     *
     * @throws IllegalStateException if the frame is not open
     */
    private void checkOpen() {
        if (this.state != State.OPEN) {
            throw new IllegalStateException("speculation is not open: " + this.state.name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * Returns a bounded lifecycle and size summary.
     *
     * @return the state and current buffer size
     */
    @NotNull
    @Override
    public String toString() {
        return "Speculation[" + this.state.name().toLowerCase(Locale.ROOT) + ", size=" + this.buffer.size() + "]";
    }

    /**
     * Describes open, interrupted-commit, committed, closed-after-commit and discarded lifecycle states.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {

        /**
         * The frame is active on its collector's stack.
         */
        OPEN,

        /**
         * The outermost frame detached from the stack and awaits resumable replay completion or abandonment.
         */
        COMMITTING,

        /**
         * The frame's buffer was committed but the resource has not been closed.
         */
        COMMITTED,

        /**
         * A committed frame was subsequently closed.
         */
        CLOSED,

        /**
         * An uncommitted frame was closed and its buffer discarded.
         */
        DISCARDED
    }
}

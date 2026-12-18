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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Captures one bounded parser frame for speculative parsing and explicit rewind.
 *
 * <p>{@link Parser#rewind(Checkpoint)} truncates events, syntax errors and deferred diagnostic submissions and restores
 * cursor, recovery, nesting, cascade, expected-token and relex-diagnostic state. Each checkpoint may be rewound once.
 * Diagnostics recorded after a rewind remain deferred, and only closing the outermost checkpoint emits every pending
 * deferred diagnostic. Closing is idempotent, and live checkpoints close in last-in-first-out order.
 *
 * <p>Creating a checkpoint burns one fuel unit. Rewind never restores more fuel than the frame retained, so a loop that
 * repeatedly consumes and rewinds remains bounded.
 *
 * <h2>Usage</h2>
 * A rejected branch rewinds before try-with-resources closes its frame:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=speculativeBranch :
 * final ParseResult<Boolean> result = Parsing.parse(
 *         tokens, parser -> parser, parser -> {
 *             try (Checkpoint branch = parser.checkpoint()) {
 *                 if (parser.at(kind(RecoveryKind.NUMBER))) {
 *                     parser.bump();
 *                     return true;
 *                 }
 *                 parser.rewind(branch);
 *             }
 *             return parser.expect(kind(RecoveryKind.IDENT));
 *         });
 * return result.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are mutable, single-use handles confined to their owning parser's thread. Equality is identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser#checkpoint()
 * @see Parser#rewind(Checkpoint)
 */
public final class Checkpoint implements AutoCloseable {

    /**
     * Owning parser used for identity and lifecycle validation.
     */
    @NotNull
    final Parser parser;

    /**
     * Significant-token cursor position at capture.
     */
    final int position;

    /**
     * Compact-event count at capture.
     */
    final int eventCount;

    /**
     * Syntax-error table size at capture.
     */
    final int errorCount;

    /**
     * Deferred diagnostic count at capture.
     */
    final int pendingEmissionCount;

    /**
     * Event undo-log count at capture.
     */
    final int undoCount;

    /**
     * Bounded expected-token frame at capture.
     */
    @NotNull
    final ExpectedSet.Snapshot expected;

    /**
     * Cascade-active flag at capture.
     */
    final boolean errorActive;

    /**
     * Last committed parser-error position at capture.
     */
    final int lastReportedPosition;

    /**
     * Position whose repeated-error run was active at capture.
     */
    final int repeatPosition;

    /**
     * Lowest grammar-nesting depth reached by the repeated-error run at capture.
     */
    final int repeatNestingDepth;

    /**
     * Recorded-error count since the repeated-error run reached its captured lowest depth.
     */
    final int repeatCount;

    /**
     * Live grammar-nesting depth at capture.
     */
    final int nestingDepth;

    /**
     * Whether one visible nesting-overflow diagnostic had been recorded at capture.
     */
    final boolean nestingOverflowReported;

    /**
     * Cumulative recovery-stack depth at capture.
     */
    final int recoveryDepth;

    /**
     * Live expectation-scope depth at capture.
     */
    final int expectationDepth;

    /**
     * Last consumed raw token index at capture.
     */
    final int lastConsumedRaw;

    /**
     * Next pending lexer-diagnostic slot at capture.
     */
    final int lexDiagnosticCursor;

    /**
     * Remaining fuel after checkpoint creation charged its lookup.
     */
    final int fuel;

    /**
     * One-based checkpoint-stack depth established by this frame.
     */
    final int depth;

    /**
     * Whether the frame has already restored parser state.
     */
    private boolean rewound;

    /**
     * Whether the frame has been removed from the parser stack.
     */
    private boolean closed;

    /**
     * Captures all parser state that speculative work may change and must restore.
     *
     * @param parser the owning parser
     * @param position the significant-token position
     * @param eventCount the event count
     * @param errorCount the syntax-error count
     * @param pendingEmissionCount the deferred diagnostic count
     * @param undoCount the event undo count
     * @param expected the bounded expectation frame
     * @param errorActive whether parser cascade suppression is active
     * @param lastReportedPosition the last committed parser-error position
     * @param repeatPosition the repeated-error position
     * @param repeatNestingDepth the repeated-error run's lowest grammar-nesting depth
     * @param repeatCount the repeated-error count since that lowest depth
     * @param nestingDepth the live nesting depth
     * @param nestingOverflowReported whether one visible nesting-overflow diagnostic had been recorded
     * @param recoveryDepth the cumulative recovery-stack depth
     * @param expectationDepth the live expectation-scope depth
     * @param lastConsumedRaw the last consumed raw token index
     * @param lexDiagnosticCursor the next pending lexer-diagnostic slot
     * @param fuel the remaining fuel
     * @param depth the checkpoint-stack depth after the push
     */
    Checkpoint(@NotNull final Parser parser, final int position, final int eventCount, final int errorCount,
               final int pendingEmissionCount, final int undoCount, @NotNull final ExpectedSet.Snapshot expected,
               final boolean errorActive, final int lastReportedPosition, final int repeatPosition,
               final int repeatNestingDepth, final int repeatCount, final int nestingDepth,
               final boolean nestingOverflowReported, final int recoveryDepth, final int expectationDepth,
               final int lastConsumedRaw, final int lexDiagnosticCursor, final int fuel, final int depth) {
        this.parser = parser;
        this.position = position;
        this.eventCount = eventCount;
        this.errorCount = errorCount;
        this.pendingEmissionCount = pendingEmissionCount;
        this.undoCount = undoCount;
        this.expected = expected;
        this.errorActive = errorActive;
        this.lastReportedPosition = lastReportedPosition;
        this.repeatPosition = repeatPosition;
        this.repeatNestingDepth = repeatNestingDepth;
        this.repeatCount = repeatCount;
        this.nestingDepth = nestingDepth;
        this.nestingOverflowReported = nestingOverflowReported;
        this.recoveryDepth = recoveryDepth;
        this.expectationDepth = expectationDepth;
        this.lastConsumedRaw = lastConsumedRaw;
        this.lexDiagnosticCursor = lexDiagnosticCursor;
        this.fuel = fuel;
        this.depth = depth;
    }

    /**
     * Reports whether parser state has been restored from this frame.
     *
     * @return {@code true} after one successful {@link Parser#rewind(Checkpoint)}
     */
    @Contract(pure = true)
    public boolean isRewound() {
        return this.rewound;
    }

    /**
     * Reports whether the frame has been removed from the parser stack.
     *
     * @return {@code true} after the first successful close
     */
    @Contract(pure = true)
    public boolean isClosed() {
        return this.closed;
    }

    /**
     * Commits a live speculative branch or closes an already rewound frame.
     *
     * <p>Only an outermost close emits the currently pending deferred diagnostics. A second close does nothing.
     *
     * @throws IllegalStateException if another live checkpoint is nested inside this one
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.parser.closeCheckpoint(this);
        this.closed = true;
    }

    /**
     * Returns a bounded cursor-position and lifecycle summary.
     *
     * @return a position and {@code open}, {@code rewound} or {@code closed}
     */
    @NotNull
    @Override
    public String toString() {
        final String state;
        if (this.closed) {
            state = "closed";
        } else if (this.rewound) {
            state = "rewound";
        } else {
            state = "open";
        }
        return "Checkpoint[position=" + this.position + ", " + state + "]";
    }

    /**
     * Records one successful rewind after the parser has restored every field.
     */
    void markRewound() {
        this.rewound = true;
    }
}

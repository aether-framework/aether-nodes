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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Drives one validated lexer range in discrete steps shared by eager and pull consumers.
 *
 * <p>Each successful scan snapshots virtual tokens, a real token and diagnostics before the context is reused. Contract
 * checks happen before any failed scan becomes visible. Token-limit and reported-contract aborts retain one fallback
 * diagnostic and a source offset from which the consumer closes lossless coverage.
 *
 * <p>The helper is package-private because it exposes mutable driver progress and the package-private token-builder
 * seam. Instances are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LexRun {

    /**
     * Source unit whose text is scanned.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Vocabulary governing every produced kind.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Stateless user callback.
     */
    @NotNull
    private final Lexer lexer;

    /**
     * Immutable run settings.
     */
    @NotNull
    private final LexOptions options;

    /**
     * Inclusive validated scan start.
     */
    private final int rangeStart;

    /**
     * Exclusive validated scan end.
     */
    private final int rangeEnd;

    /**
     * Reused callback context.
     */
    @NotNull
    private final LexContext context;

    /**
     * Absolute number of copied and newly emitted budgeted tokens.
     */
    private int emitted;

    /**
     * Number of newly emitted tokens used for cancellation intervals.
     */
    private int newlyEmitted;

    /**
     * Whether the finish callback has been attempted.
     */
    private boolean finished;

    /**
     * Whether a limit or reported contract failure stopped the run.
     */
    private boolean aborted;

    /**
     * Real kind from the most recent scan, or {@code null} for finish and virtual-only steps.
     */
    @Nullable
    private SyntaxKind kind;

    /**
     * Start of the most recent step.
     */
    private int tokenStart;

    /**
     * End of the most recent real token.
     */
    private int tokenEnd;

    /**
     * Lexer-settable flags of the most recent real token.
     */
    private int flags;

    /**
     * Interned modes at the most recent token start.
     */
    private int state = ModeTable.UNINTERNED;

    /**
     * Exclusive inspected end of the most recent real token.
     */
    private int lookaheadEnd;

    /**
     * Mode stack at the most recent token start.
     */
    @NotNull
    private ModeStack tokenModes;

    /**
     * Virtual kinds from the most recent scan or finish callback.
     */
    @NotNull
    private List<SyntaxKind> virtuals = List.of();

    /**
     * Diagnostics from the most recent scan, including a virtual-only limit step, or finish callback.
     */
    @NotNull
    private List<Diagnostic> diagnostics = List.of();

    /**
     * Diagnostic explaining the active abort, or {@code null} before an abort.
     */
    @Nullable
    private Diagnostic abortDiagnostic;

    /**
     * Offset from which a fallback error token restores lossless coverage.
     */
    private int abortStart;

    /**
     * Modes at {@link #abortStart}.
     */
    @NotNull
    private ModeStack abortModes;

    /**
     * Interned state at {@link #abortStart}.
     */
    private int abortState = ModeTable.UNINTERNED;

    /**
     * Creates a step engine over one already validated range.
     *
     * @param unit the source unit
     * @param vocabulary the governing vocabulary
     * @param lexer the stateless lexer callback
     * @param options the immutable settings
     * @param rangeStart the inclusive range start
     * @param rangeEnd the exclusive range end
     * @param initialModes the modes at {@code rangeStart}
     * @param alreadyEmitted copied prefix tokens counted against the budget
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code alreadyEmitted} is negative
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is already requested
     */
    LexRun(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary, @NotNull final Lexer lexer,
           @NotNull final LexOptions options, final int rangeStart, final int rangeEnd,
           @NotNull final ModeStack initialModes, final int alreadyEmitted) {
        this(unit, vocabulary, lexer, options, rangeStart, rangeEnd, initialModes, alreadyEmitted, false);
    }

    /**
     * Creates a step engine after a caller may already have performed the mandatory initial cancellation poll.
     *
     * <p>This overload lets prefix-preserving relexing poll before its proportional copy without polling the same
     * cancellation source a second time immediately before its suffix. That distinction matters because a cancellation
     * implementation is permitted to be non-sticky.
     *
     * @param unit the source unit
     * @param vocabulary the governing vocabulary
     * @param lexer the stateless lexer callback
     * @param options the immutable settings
     * @param rangeStart the inclusive range start
     * @param rangeEnd the exclusive range end
     * @param initialModes the modes at {@code rangeStart}
     * @param alreadyEmitted copied prefix tokens counted against the budget
     * @param cancellationAlreadyChecked whether the caller completed the initial cancellation poll
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code alreadyEmitted} is negative
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is already requested and has not
     *         already been checked
     */
    LexRun(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary, @NotNull final Lexer lexer,
           @NotNull final LexOptions options, final int rangeStart, final int rangeEnd,
           @NotNull final ModeStack initialModes, final int alreadyEmitted, final boolean cancellationAlreadyChecked) {
        this.unit = Objects.requireNonNull(unit, "unit");
        this.vocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
        this.lexer = Objects.requireNonNull(lexer, "lexer");
        this.options = Objects.requireNonNull(options, "options");
        this.rangeStart = rangeStart;
        this.rangeEnd = rangeEnd;
        this.tokenModes = Objects.requireNonNull(initialModes, "initialModes");
        this.abortModes = initialModes;
        if (alreadyEmitted < 0) {
            throw new IllegalArgumentException("alreadyEmitted must be non-negative: " + alreadyEmitted);
        }
        this.emitted = alreadyEmitted;
        this.context = new LexContext(unit, vocabulary, rangeStart, rangeEnd, initialModes,
                options.maxModeDepth(), options.cancellation());
        if (!cancellationAlreadyChecked) {
            options.cancellation().checkCancelled();
        }
    }

    /**
     * Scans and snapshots one real token plus any virtual tokens queued before it.
     *
     * @return {@code true} when the step contains at least one token, or {@code false} at end or after an abort
     * @throws LexerContractException when the active policy is {@link GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean scan() {
        this.clearStep();
        if (this.finished || this.aborted) {
            return false;
        }
        if (this.context.offset() >= this.rangeEnd) {
            return false;
        }
        if (this.emitted >= this.options.maxTokens()) {
            final ModeStack modes = this.context.modes();
            this.abortForLimit(this.context.offset(), modes, this.stateFor(modes));
            return false;
        }

        final int start = this.context.offset();
        final ModeStack modesBefore = this.context.modes();
        final int stateBefore = this.stateFor(modesBefore);
        final int available = this.options.maxTokens() - this.emitted;
        this.context.begin(start, available);

        final SyntaxKind returned;
        try {
            returned = this.lexer.next(this.context);
            this.validate(returned, start);
        } catch (final LexerContractException exception) {
            this.abortForContract(exception, start, modesBefore, stateBefore);
            return false;
        }

        final List<SyntaxKind> stepVirtuals = this.context.pendingVirtuals();
        this.tokenStart = start;
        this.tokenEnd = this.context.offset();
        this.state = stateBefore;
        this.tokenModes = modesBefore;
        this.lookaheadEnd = this.context.lookaheadEnd();
        this.virtuals = stepVirtuals;
        this.diagnostics = this.context.completedDiagnostics();

        if (this.context.virtualOverflow() || stepVirtuals.size() >= available) {
            this.incrementEmitted(stepVirtuals.size());
            this.abortForLimit(start, modesBefore, stateBefore);
            return !stepVirtuals.isEmpty();
        }

        this.kind = returned;
        this.flags = this.context.pendingFlags();
        this.incrementEmitted(stepVirtuals.size() + 1);
        if (this.emitted >= this.options.maxTokens() && this.context.offset() < this.rangeEnd) {
            final ModeStack modesAfter = this.context.modes();
            this.abortForLimit(this.context.offset(), modesAfter, this.stateFor(modesAfter));
        }
        return true;
    }

    /**
     * Runs the successful-range completion callback at most once.
     *
     * @return {@code true} when completion ran without aborting, or {@code false} after an abort
     * @throws LexerContractException when the active policy is {@link GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean finish() {
        this.clearStep();
        if (this.finished || this.aborted) {
            return false;
        }
        this.finished = true;
        final ModeStack modesBefore = this.context.modes();
        final int stateBefore = this.stateFor(modesBefore);
        final int available = this.options.maxTokens() - this.emitted;
        this.context.begin(this.rangeEnd, available);
        try {
            this.lexer.finish(this.context);
        } catch (final LexerContractException exception) {
            this.abortForContract(exception, this.rangeEnd, modesBefore, stateBefore);
            return false;
        }

        this.tokenStart = this.rangeEnd;
        this.tokenEnd = this.rangeEnd;
        this.state = stateBefore;
        this.tokenModes = modesBefore;
        this.lookaheadEnd = this.rangeEnd;
        this.virtuals = this.context.pendingVirtuals();
        this.diagnostics = this.context.completedDiagnostics();
        this.incrementEmitted(this.virtuals.size());
        if (this.context.virtualOverflow()) {
            final ModeStack modesAfter = this.context.modes();
            this.abortForLimit(this.rangeEnd, modesAfter, this.stateFor(modesAfter));
        }
        return !this.aborted;
    }

    /**
     * Returns the mutable callback context owned by the engine.
     *
     * @return the reusable context
     */
    @NotNull
    @Contract(pure = true)
    LexContext context() {
        return this.context;
    }

    /**
     * Returns the real kind from the most recent scan.
     *
     * @return the scanned non-virtual kind
     * @throws IllegalStateException if the latest step has no real token
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind kind() {
        if (this.kind == null) {
            throw new IllegalStateException("the current lexer step has no real token");
        }
        return this.kind;
    }

    /**
     * Reports whether the most recent step contains a real token.
     *
     * @return {@code true} exactly when {@link #kind()} is available
     */
    @Contract(pure = true)
    boolean hasToken() {
        return this.kind != null;
    }

    /**
     * Returns the start of the most recent scan or finish step.
     *
     * @return a source-unit offset
     */
    @Contract(pure = true)
    int tokenStart() {
        return this.tokenStart;
    }

    /**
     * Returns the end of the most recent real token.
     *
     * @return a source-unit offset
     */
    @Contract(pure = true)
    int tokenEnd() {
        return this.tokenEnd;
    }

    /**
     * Returns lexer-settable flags of the most recent real token.
     *
     * @return a subset of {@link TokenFlags#LEXER_SETTABLE}
     */
    @Contract(pure = true)
    int flags() {
        return this.flags;
    }

    /**
     * Returns the interned state at the most recent token start.
     *
     * @return a table state or {@link ModeTable#UNINTERNED}
     */
    @Contract(pure = true)
    int state() {
        return this.state;
    }

    /**
     * Returns the exclusive inspected extent of the most recent real token.
     *
     * @return a source-unit offset no smaller than {@link #tokenEnd()}
     */
    @Contract(pure = true)
    int lookaheadEnd() {
        return this.lookaheadEnd;
    }

    /**
     * Returns modes present at the most recent token start.
     *
     * @return the immutable starting stack
     */
    @NotNull
    @Contract(pure = true)
    ModeStack tokenModes() {
        return this.tokenModes;
    }

    /**
     * Returns virtual kinds queued by the most recent callback.
     *
     * @return an unmodifiable list in emission order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<SyntaxKind> virtuals() {
        return this.virtuals;
    }

    /**
     * Returns diagnostics produced by the most recent callback.
     *
     * @return an unmodifiable list in call order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the diagnostic explaining the active abort.
     *
     * @return the limit or contract diagnostic, or {@code null} before an abort
     */
    @Nullable
    @Contract(pure = true)
    Diagnostic abortDiagnostic() {
        return this.abortDiagnostic;
    }

    /**
     * Reports whether scanning stopped because of a limit or reported contract failure.
     *
     * @return the abort state
     */
    @Contract(pure = true)
    boolean aborted() {
        return this.aborted;
    }

    /**
     * Reports whether the finish callback has been attempted.
     *
     * @return {@code true} after successful-range completion began
     */
    @Contract(pure = true)
    boolean finished() {
        return this.finished;
    }

    /**
     * Returns the current source cursor.
     *
     * @return a source-unit offset inside the run range
     */
    @Contract(pure = true)
    int offset() {
        return this.context.offset();
    }

    /**
     * Returns the current mode stack after the latest callback.
     *
     * @return the immutable active stack
     */
    @NotNull
    @Contract(pure = true)
    ModeStack modes() {
        return this.context.modes();
    }

    /**
     * Returns the start from which an abort fallback covers the remaining range.
     *
     * @return a source-unit offset
     */
    @Contract(pure = true)
    int abortStart() {
        return this.abortStart;
    }

    /**
     * Returns the modes associated with the abort fallback start.
     *
     * @return the immutable starting stack
     */
    @NotNull
    @Contract(pure = true)
    ModeStack abortModes() {
        return this.abortModes;
    }

    /**
     * Returns the state associated with the abort fallback start.
     *
     * @return a table state or {@link ModeTable#UNINTERNED}
     */
    @Contract(pure = true)
    int abortState() {
        return this.abortState;
    }

    /**
     * Returns the governing vocabulary to pull consumers.
     *
     * @return the exact run vocabulary
     */
    @NotNull
    @Contract(pure = true)
    Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the lexer callback to pull consumers for restart checks.
     *
     * @return the exact stateless lexer
     */
    @NotNull
    @Contract(pure = true)
    Lexer lexer() {
        return this.lexer;
    }

    /**
     * Returns the immutable run settings.
     *
     * @return the exact options instance
     */
    @NotNull
    @Contract(pure = true)
    LexOptions options() {
        return this.options;
    }

    /**
     * Returns the inclusive run start.
     *
     * @return a source-unit offset
     */
    @Contract(pure = true)
    int rangeStart() {
        return this.rangeStart;
    }

    /**
     * Returns the exclusive run end.
     *
     * @return a source-unit offset
     */
    @Contract(pure = true)
    int rangeEnd() {
        return this.rangeEnd;
    }

    /**
     * Validates one returned kind and mandatory cursor progress in the specified order.
     *
     * @param returned the possibly null callback result
     * @param start the token start before the callback
     * @throws LexerContractException on the first violated rule
     */
    private void validate(@Nullable final SyntaxKind returned, final int start) {
        if (returned == null) {
            throw this.context.contractViolation(
                    "lexer returned null; return a registered non-virtual token kind");
        }
        if (!returned.isToken()) {
            throw this.context.contractViolation(
                    "lexer returned non-token kind " + returned + "; return a token kind");
        }
        if (returned.registry() != this.vocabulary.registry()) {
            throw this.context.contractViolation(
                    "lexer returned foreign-registry kind " + returned + "; return a kind from the run vocabulary");
        }
        if (returned.isEof()) {
            throw this.context.contractViolation(
                    "lexer returned EOF; consume a real token and let the driver append EOF");
        }
        if (returned.isVirtual()) {
            throw this.context.contractViolation(
                    "lexer returned virtual kind " + returned + "; emit it with LexContext.emitVirtual");
        }
        if (this.context.offset() <= start) {
            throw this.context.contractViolation(
                    "lexer made no progress; consume at least one UTF-16 unit before returning");
        }
    }

    /**
     * Converts a contract failure according to the configured production or testing policy.
     *
     * @param exception the unchanged contract failure
     * @param fallbackStart the start of the failed scan
     * @param fallbackModes the modes at the failed scan start
     * @param fallbackState the interned state at the failed scan start
     * @throws LexerContractException when the active policy is {@link GrammarBugPolicy#THROW}
     */
    private void abortForContract(@NotNull final LexerContractException exception, final int fallbackStart,
                                  @NotNull final ModeStack fallbackModes, final int fallbackState) {
        if (this.options.contractPolicy() == GrammarBugPolicy.THROW) {
            throw exception;
        }
        this.aborted = true;
        this.abortStart = fallbackStart;
        this.abortModes = fallbackModes;
        this.abortState = fallbackState;
        final int anchor = Math.max(0, Math.min(exception.offset(), this.unit.length()));
        this.abortDiagnostic = Diagnostic.builder(LexCodes.LEXER_CONTRACT_VIOLATED,
                        LexCodes.LEXER_CONTRACT_VIOLATED.template().bind(
                                Arg.text("detail", exception.getMessage())))
                .primary(this.unit.span(anchor, anchor), null)
                .build();
    }

    /**
     * Records the absolute token-limit abort and its lossless fallback start.
     *
     * @param fallbackStart the offset from which input remains uncovered
     * @param fallbackModes the modes at that offset
     * @param fallbackState the interned state at that offset
     */
    private void abortForLimit(final int fallbackStart, @NotNull final ModeStack fallbackModes,
                               final int fallbackState) {
        this.aborted = true;
        this.abortStart = fallbackStart;
        this.abortModes = fallbackModes;
        this.abortState = fallbackState;
        this.abortDiagnostic = Diagnostic.builder(LexCodes.TOO_MANY_TOKENS,
                        LexCodes.TOO_MANY_TOKENS.template().bind(
                                Arg.number("limit", this.options.maxTokens())))
                .primary(this.unit.span(fallbackStart, this.rangeEnd), null)
                .build();
    }

    /**
     * Interns a stack only when state recording is enabled.
     *
     * @param modes the immutable stack to intern
     * @return a stable table id or {@link ModeTable#UNINTERNED}
     */
    private int stateFor(@NotNull final ModeStack modes) {
        final ModeTable table = this.options.states();
        return table == null ? ModeTable.UNINTERNED : table.intern(modes);
    }

    /**
     * Adds newly visible budgeted tokens and polls every configured interval.
     *
     * @param amount the non-negative number of newly visible tokens
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private void incrementEmitted(final int amount) {
        final int oldNew = this.newlyEmitted;
        this.emitted += amount;
        this.newlyEmitted += amount;
        final int oldIntervals = oldNew / LexOptions.CANCELLATION_INTERVAL;
        final int newIntervals = this.newlyEmitted / LexOptions.CANCELLATION_INTERVAL;
        for (int interval = oldIntervals; interval < newIntervals; interval++) {
            this.options.cancellation().checkCancelled();
        }
    }

    /**
     * Clears the immutable snapshot fields before another callback is entered.
     */
    private void clearStep() {
        this.kind = null;
        this.flags = 0;
        this.virtuals = List.of();
        this.diagnostics = List.of();
    }
}

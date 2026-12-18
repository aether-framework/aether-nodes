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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures one eager or pull-based lexer run through immutable copy operations.
 *
 * <p>Offsets are UTF-16 indices into the complete source unit. {@link #TO_END} selects the unit's end; an explicit
 * range is validated against a unit by {@link Tokenizer}. State and lookahead recording are opt-in because each adds a
 * per-token integer column. Token and mode limits are finite and absolute. The token limit aborts a run and reports
 * {@code AN0106} only when it prevents source or final virtual tokens from being accepted; an exactly filled successful
 * run still invokes the lexer finish callback.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lexOptionsRange :
 * final LexOptions options = LexOptions.defaults()
 *         .withRange(2, 7)
 *         .withMaxTokens(32);
 * final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
 * return List.of(tokens.startOffset(), tokens.endOffset(), options.maxTokens());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity</h2>
 * Instances intentionally use object identity rather than structural equality. A cancellation token and mode table
 * are session identities, so comparing their settings structurally would be misleading. Every {@code with} method
 * returns a new instance, including when the supplied value equals the current setting.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and safe to share. A referenced {@link ModeTable} is thread-safe; a referenced
 * {@link Cancellation} must satisfy its own thread-safety contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tokenizer
 * @see TokenStream
 */
public final class LexOptions {

    /**
     * Selects the source unit's length as the exclusive range end.
     */
    public static final int TO_END = -1;

    /**
     * Default absolute number of real and virtual tokens accepted in one run.
     */
    public static final int DEFAULT_MAX_TOKENS = 67_108_864;

    /**
     * Largest token limit that leaves room for EOF and fallback storage in signed array indices.
     */
    public static final int MAX_TOKENS_LIMIT = 2_147_483_000;

    /**
     * Default maximum number of mode frames, including the base frame.
     */
    public static final int DEFAULT_MAX_MODE_DEPTH = 256;

    /**
     * Largest configurable mode depth retained by the lexer context.
     */
    public static final int MAX_MODE_DEPTH_LIMIT = 65_536;

    /**
     * Number of appended tokens between cancellation checks in a driver run.
     */
    public static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Shared base stack for lexers that do not configure language-specific modes.
     */
    @NotNull
    private static final ModeStack DEFAULT_MODES = ModeStack.of(new DefaultMode());

    /**
     * Shared immutable defaults instance.
     */
    @NotNull
    private static final LexOptions DEFAULTS = new LexOptions(
            0, TO_END, DEFAULT_MODES, null, false, DEFAULT_MAX_TOKENS, DEFAULT_MAX_MODE_DEPTH,
            Cancellation.NONE, GrammarBugPolicy.REPORT);

    /**
     * Inclusive source-unit range start.
     */
    private final int rangeStart;

    /**
     * Exclusive source-unit range end or {@link #TO_END}.
     */
    private final int rangeEnd;

    /**
     * Mode stack present before the first scanned token.
     */
    @NotNull
    private final ModeStack initialModes;

    /**
     * Optional table enabling per-token state recording.
     */
    @Nullable
    private final ModeTable states;

    /**
     * Whether exclusive lookahead extents are recorded.
     */
    private final boolean recordLookahead;

    /**
     * Absolute real-and-virtual token budget.
     */
    private final int maxTokens;

    /**
     * Maximum mode-stack depth including the base.
     */
    private final int maxModeDepth;

    /**
     * Cooperative cancellation source polled by the run.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Handling policy for lexer implementation contract failures.
     */
    @NotNull
    private final GrammarBugPolicy contractPolicy;

    /**
     * Captures one completely validated immutable setting set.
     *
     * @param rangeStart the inclusive range start
     * @param rangeEnd the exclusive range end or {@link #TO_END}
     * @param initialModes the modes before the first token
     * @param states the optional state table
     * @param recordLookahead whether lookahead extents are recorded
     * @param maxTokens the absolute token budget
     * @param maxModeDepth the maximum mode depth
     * @param cancellation the cancellation source
     * @param contractPolicy the grammar-bug policy
     */
    private LexOptions(final int rangeStart, final int rangeEnd, @NotNull final ModeStack initialModes,
                       @Nullable final ModeTable states, final boolean recordLookahead, final int maxTokens,
                       final int maxModeDepth, @NotNull final Cancellation cancellation,
                       @NotNull final GrammarBugPolicy contractPolicy) {
        this.rangeStart = rangeStart;
        this.rangeEnd = rangeEnd;
        this.initialModes = initialModes;
        this.states = states;
        this.recordLookahead = recordLookahead;
        this.maxTokens = maxTokens;
        this.maxModeDepth = maxModeDepth;
        this.cancellation = cancellation;
        this.contractPolicy = contractPolicy;
    }

    /**
     * Returns the shared default configuration.
     *
     * @return the same immutable defaults instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static LexOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy that scans an explicit source-unit range.
     *
     * <p>{@link #TO_END} is accepted as {@code end}. Bounds against a particular source unit are checked when the
     * run is created.
     *
     * @param start the inclusive non-negative source-unit offset
     * @param end the exclusive source-unit offset or {@link #TO_END}
     * @return a new options instance with the selected range
     * @throws IllegalArgumentException if {@code start} is negative, {@code end} is below {@link #TO_END}, or an
     *         explicit {@code end} is before {@code start}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public LexOptions withRange(@Range(from = 0, to = Integer.MAX_VALUE) final int start, final int end) {
        if (start < 0 || end < TO_END || (end != TO_END && end < start)) {
            throw new IllegalArgumentException("invalid lexer range [" + start + ", " + end + ")");
        }
        return this.copy(start, end, this.initialModes, this.states, this.recordLookahead,
                this.maxTokens, this.maxModeDepth, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy with the mode stack present at the range start.
     *
     * @param modes the non-empty immutable initial stack
     * @return a new options instance with the supplied stack
     * @throws NullPointerException if {@code modes} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withInitialModes(@NotNull final ModeStack modes) {
        Objects.requireNonNull(modes, "modes");
        return this.copy(this.rangeStart, this.rangeEnd, modes, this.states, this.recordLookahead,
                this.maxTokens, this.maxModeDepth, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy that records each token's starting modes through a specific interning table.
     *
     * @param table the table assigning state ids
     * @return a new options instance with state recording enabled
     * @throws NullPointerException if {@code table} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withStates(@NotNull final ModeTable table) {
        Objects.requireNonNull(table, "table");
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, table, this.recordLookahead,
                this.maxTokens, this.maxModeDepth, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy without per-token mode-state recording.
     *
     * @return a new options instance with no state table
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public LexOptions withoutStates() {
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, null, this.recordLookahead,
                this.maxTokens, this.maxModeDepth, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy that enables or disables per-token lookahead extents.
     *
     * @param record whether inspected extents are recorded
     * @return a new options instance with the selected setting
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withLookahead(final boolean record) {
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, this.states, record,
                this.maxTokens, this.maxModeDepth, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy with an absolute real-and-virtual token budget.
     *
     * <p>Reaching the limit reports {@code AN0106}, stops the run and skips {@link Lexer#finish(LexContext)} only when
     * source or final virtual tokens remain. EOF and a lossless fallback error token do not count against the budget;
     * an exactly filled successful run completes normally.
     *
     * @param max the limit from one through {@value #MAX_TOKENS_LIMIT}
     * @return a new options instance with the supplied limit
     * @throws IllegalArgumentException if {@code max} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withMaxTokens(@Range(from = 1, to = MAX_TOKENS_LIMIT) final int max) {
        if (max < 1 || max > MAX_TOKENS_LIMIT) {
            throw new IllegalArgumentException("maxTokens must be in [1, " + MAX_TOKENS_LIMIT + "]: " + max);
        }
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, this.states, this.recordLookahead,
                max, this.maxModeDepth, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy with a maximum mode-stack depth including the base frame.
     *
     * @param max the depth from one through {@value #MAX_MODE_DEPTH_LIMIT}
     * @return a new options instance with the supplied depth limit
     * @throws IllegalArgumentException if {@code max} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withMaxModeDepth(@Range(from = 1, to = MAX_MODE_DEPTH_LIMIT) final int max) {
        if (max < 1 || max > MAX_MODE_DEPTH_LIMIT) {
            throw new IllegalArgumentException(
                    "maxModeDepth must be in [1, " + MAX_MODE_DEPTH_LIMIT + "]: " + max);
        }
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, this.states, this.recordLookahead,
                this.maxTokens, max, this.cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy using a cooperative cancellation source.
     *
     * @param cancellation the thread-safe source polled by scans
     * @return a new options instance with the supplied cancellation source
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withCancellation(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, this.states, this.recordLookahead,
                this.maxTokens, this.maxModeDepth, cancellation, this.contractPolicy);
    }

    /**
     * Returns a copy with the handling policy for lexer implementation bugs.
     *
     * @param policy the production or testing policy
     * @return a new options instance with the supplied policy
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public LexOptions withContractPolicy(@NotNull final GrammarBugPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return this.copy(this.rangeStart, this.rangeEnd, this.initialModes, this.states, this.recordLookahead,
                this.maxTokens, this.maxModeDepth, this.cancellation, policy);
    }

    /**
     * Returns the inclusive source-unit range start.
     *
     * @return zero by default or the explicit configured start
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int rangeStart() {
        return this.rangeStart;
    }

    /**
     * Returns the exclusive range end or the whole-unit sentinel.
     *
     * @return {@link #TO_END} by default or a non-negative explicit end
     */
    @Contract(pure = true)
    public int rangeEnd() {
        return this.rangeEnd;
    }

    /**
     * Reports whether a non-default range boundary was selected.
     *
     * @return {@code true} when the start is nonzero or the end is not {@link #TO_END}
     */
    @Contract(pure = true)
    public boolean hasRange() {
        return this.rangeStart != 0 || this.rangeEnd != TO_END;
    }

    /**
     * Returns the modes present before the first scanned token.
     *
     * @return the immutable initial mode stack
     */
    @NotNull
    @Contract(pure = true)
    public ModeStack initialModes() {
        return this.initialModes;
    }

    /**
     * Returns the state table used for recording.
     *
     * @return the table identity, or {@code null} when states are not recorded
     */
    @Nullable
    @Contract(pure = true)
    public ModeTable states() {
        return this.states;
    }

    /**
     * Reports whether per-token starting mode states are recorded.
     *
     * @return {@code true} exactly when {@link #states()} is non-null
     */
    @Contract(pure = true)
    public boolean recordsStates() {
        return this.states != null;
    }

    /**
     * Reports whether per-token exclusive lookahead extents are recorded.
     *
     * @return the configured lookahead setting
     */
    @Contract(pure = true)
    public boolean recordsLookahead() {
        return this.recordLookahead;
    }

    /**
     * Returns the absolute real-and-virtual token budget.
     *
     * @return a value from one through {@value #MAX_TOKENS_LIMIT}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_TOKENS_LIMIT) int maxTokens() {
        return this.maxTokens;
    }

    /**
     * Returns the maximum mode-stack depth including its base frame.
     *
     * @return a value from one through {@value #MAX_MODE_DEPTH_LIMIT}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_MODE_DEPTH_LIMIT) int maxModeDepth() {
        return this.maxModeDepth;
    }

    /**
     * Returns the cooperative cancellation source.
     *
     * @return the exact configured source
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns the handling policy for lexer implementation bugs.
     *
     * @return the configured production or testing policy
     */
    @NotNull
    @Contract(pure = true)
    public GrammarBugPolicy contractPolicy() {
        return this.contractPolicy;
    }

    /**
     * Returns a bounded deterministic summary naming every run setting.
     *
     * <p>A custom cancellation source is rendered as {@code Cancellation.configured}, rather than by implementation
     * class, so lambda identity details cannot enter the summary.
     *
     * @return a deterministic summary capped at 1,024 UTF-16 units
     */
    @NotNull
    @Override
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        final String cancellationName = this.cancellation == Cancellation.NONE
                ? "Cancellation.NONE" : "Cancellation.configured";
        final String value = "LexOptions[range=" + this.rangeStart + ".."
                + (this.rangeEnd == TO_END ? "end" : this.rangeEnd)
                + ", modes=" + this.initialModes
                + ", states=" + (this.states == null ? "none" : this.states)
                + ", lookahead=" + this.recordLookahead
                + ", maxTokens=" + this.maxTokens
                + ", maxModeDepth=" + this.maxModeDepth
                + ", cancellation=" + cancellationName
                + ", contractPolicy=" + this.contractPolicy + "]";
        return cap(value);
    }

    /**
     * Creates a new instance after public mutators have validated changed arguments.
     *
     * @param rangeStart the inclusive range start
     * @param rangeEnd the exclusive range end or sentinel
     * @param initialModes the initial modes
     * @param states the optional state table
     * @param recordLookahead whether lookahead is recorded
     * @param maxTokens the token budget
     * @param maxModeDepth the mode-depth limit
     * @param cancellation the cancellation source
     * @param contractPolicy the contract policy
     * @return a distinct immutable instance
     */
    @NotNull
    private LexOptions copy(final int rangeStart, final int rangeEnd, @NotNull final ModeStack initialModes,
                            @Nullable final ModeTable states, final boolean recordLookahead, final int maxTokens,
                            final int maxModeDepth, @NotNull final Cancellation cancellation,
                            @NotNull final GrammarBugPolicy contractPolicy) {
        return new LexOptions(rangeStart, rangeEnd, initialModes, states, recordLookahead, maxTokens,
                maxModeDepth, cancellation, contractPolicy);
    }

    /**
     * Caps a display value without splitting a surrogate pair.
     *
     * @param value the complete summary
     * @return the original or a 1,024-unit prefix ending in three dots
     */
    @NotNull
    private static String cap(@NotNull final String value) {
        if (value.length() <= 1_024) {
            return value;
        }
        int end = 1_021;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}

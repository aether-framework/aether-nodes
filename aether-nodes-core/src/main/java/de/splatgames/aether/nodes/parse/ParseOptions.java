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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures one parser cursor through immutable copy operations.
 *
 * <p>The default configuration performs value-mode parsing, allows one million consecutive non-consuming lookups,
 * accepts at most 2,147,483,000 compact events, limits live grammar nesting to 512 levels and permits 50 errors at one
 * position. It reports grammar bugs at the parse boundary, emits lexer diagnostics, requires complete input
 * consumption, and disables parser-directed relexing and debug stack walking. {@link #tree()} changes only the tree
 * mode; {@link #forTests()} uses a smaller fuel budget, throws grammar bugs and records creation sites of open markers.
 *
 * <h2>Limits</h2>
 * Fuel is reset after every successful consume and prevents a grammar from probing forever without advancing.
 * {@code maxEvents} bounds marker, token, finish and error events, including events inserted by
 * {@link Parser#finish()}. Nesting and repeated-error limits turn input depth and non-consuming diagnostic loops into
 * bounded diagnostic results. Cancellation is polled at the documented parser intervals and propagates unchanged.
 *
 * <h2>Identity</h2>
 * Instances intentionally use object identity. Every {@code with} method returns a distinct instance, even when the
 * selected setting equals the current one.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and safe to share. Referenced cancellation and tracer implementations retain their own
 * thread-safety contracts; a tracer is used only by its parser's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser#create(de.splatgames.aether.nodes.lex.TokenInput, ParseOptions,
 *         de.splatgames.aether.nodes.diagnostic.report.Diagnostics)
 */
public final class ParseOptions {

    /**
     * Default number of consecutive fuel-burning lookups allowed without consumption.
     */
    public static final int DEFAULT_FUEL = 1_000_000;

    /**
     * Smaller deterministic fuel budget selected by {@link #forTests()}.
     */
    public static final int TEST_FUEL = 10_000;

    /**
     * Smallest supported non-consuming lookup budget.
     */
    public static final int MIN_FUEL = 16;

    /**
     * Largest supported compact-event count, leaving array implementation headroom.
     */
    public static final int DEFAULT_MAX_EVENTS = 2_147_483_000;

    /**
     * Smallest supported compact-event limit.
     */
    public static final int MIN_MAX_EVENTS = 1_024;

    /**
     * Default maximum live grammar-nesting depth.
     */
    public static final int DEFAULT_MAX_NESTING = 512;

    /**
     * Smallest supported grammar-nesting limit.
     */
    public static final int MIN_MAX_NESTING = 1;

    /**
     * Largest supported grammar-nesting limit.
     */
    public static final int MAX_MAX_NESTING = 1_000_000;

    /**
     * Default maximum errors recordable at one significant position before reaching a lower grammar-nesting depth.
     */
    public static final int DEFAULT_REPEATED_ERROR_THRESHOLD = 50;

    /**
     * Smallest supported repeated-error threshold.
     */
    public static final int MIN_REPEATED_ERROR_THRESHOLD = 2;

    /**
     * Largest supported repeated-error threshold.
     */
    public static final int MAX_REPEATED_ERROR_THRESHOLD = 10_000;

    /**
     * Maximum consumed-token interval between cooperative cancellation checks.
     */
    public static final int CONSUME_CANCELLATION_INTERVAL = 4_096;

    /**
     * Maximum fuel-burning lookup interval between cooperative cancellation checks.
     */
    public static final int LOOKUP_CANCELLATION_INTERVAL = 65_536;

    /**
     * Shared immutable defaults instance.
     */
    @NotNull
    private static final ParseOptions DEFAULTS = new ParseOptions(
            TreeMode.NONE, DEFAULT_FUEL, DEFAULT_MAX_EVENTS, DEFAULT_MAX_NESTING,
            DEFAULT_REPEATED_ERROR_THRESHOLD, false, GrammarBugPolicy.REPORT, null,
            Cancellation.NONE, true, false, false);

    /**
     * Whether replayable syntax events are recorded.
     */
    @NotNull
    private final TreeMode treeMode;

    /**
     * Remaining-lookup budget reset after each consume.
     */
    private final int fuel;

    /**
     * Absolute compact-event limit.
     */
    private final int maxEvents;

    /**
     * Maximum live grammar-nesting depth.
     */
    private final int maxNesting;

    /**
     * Maximum errors recordable at one significant position before reaching a lower grammar-nesting depth.
     */
    private final int repeatedErrorThreshold;

    /**
     * Whether parser-directed suffix relexing is enabled.
     */
    private final boolean relexing;

    /**
     * Policy applied by the parse boundary to grammar defects.
     */
    @NotNull
    private final GrammarBugPolicy grammarBugPolicy;

    /**
     * Optional synchronous observer.
     */
    @Nullable
    private final ParseTracer tracer;

    /**
     * Cooperative cancellation source.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Whether lexer diagnostics from the token input are emitted at construction.
     */
    private final boolean emitLexDiagnostics;

    /**
     * Whether unconsumed significant input is permitted.
     */
    private final boolean partialInput;

    /**
     * Whether creation sites of currently open markers are captured for failure messages.
     */
    private final boolean debug;

    /**
     * Captures one completely validated immutable setting set.
     *
     * @param treeMode whether events are recorded
     * @param fuel the non-consuming lookup budget
     * @param maxEvents the compact-event limit
     * @param maxNesting the maximum live grammar-nesting depth
     * @param repeatedErrorThreshold the maximum errors recorded at one position before reaching a lower
     *                               grammar-nesting depth
     * @param relexing whether parser-directed suffix relexing is enabled
     * @param grammarBugPolicy the parse-boundary grammar-bug policy
     * @param tracer the optional synchronous observer
     * @param cancellation the cooperative cancellation source
     * @param emitLexDiagnostics whether token-input diagnostics are emitted
     * @param partialInput whether trailing significant input is accepted
     * @param debug whether creation sites of currently open markers are captured
     */
    private ParseOptions(@NotNull final TreeMode treeMode, final int fuel, final int maxEvents,
                         final int maxNesting, final int repeatedErrorThreshold, final boolean relexing,
                         @NotNull final GrammarBugPolicy grammarBugPolicy, @Nullable final ParseTracer tracer,
                         @NotNull final Cancellation cancellation, final boolean emitLexDiagnostics,
                         final boolean partialInput, final boolean debug) {
        this.treeMode = treeMode;
        this.fuel = fuel;
        this.maxEvents = maxEvents;
        this.maxNesting = maxNesting;
        this.repeatedErrorThreshold = repeatedErrorThreshold;
        this.relexing = relexing;
        this.grammarBugPolicy = grammarBugPolicy;
        this.tracer = tracer;
        this.cancellation = cancellation;
        this.emitLexDiagnostics = emitLexDiagnostics;
        this.partialInput = partialInput;
        this.debug = debug;
    }

    /**
     * Returns the shared value-mode production configuration.
     *
     * @return the same immutable defaults instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static ParseOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns production defaults with replayable event recording enabled.
     *
     * @return a new event-mode configuration
     */
    @NotNull
    @Contract(pure = true)
    public static ParseOptions tree() {
        return DEFAULTS.withTreeMode(TreeMode.EVENTS);
    }

    /**
     * Returns deterministic grammar-test settings.
     *
     * <p>The returned settings use {@value #TEST_FUEL} fuel, propagate grammar contract exceptions and capture creation
     * sites of open markers. Tree mode remains {@link TreeMode#NONE} until selected explicitly.
     *
     * @return a new testing configuration
     */
    @NotNull
    @Contract(pure = true)
    public static ParseOptions forTests() {
        return new ParseOptions(TreeMode.NONE, TEST_FUEL, DEFAULT_MAX_EVENTS, DEFAULT_MAX_NESTING,
                DEFAULT_REPEATED_ERROR_THRESHOLD, false, GrammarBugPolicy.THROW, null,
                Cancellation.NONE, true, false, true);
    }

    /**
     * Returns a copy with the selected event-recording mode.
     *
     * @param mode the event or value mode
     * @return a distinct options instance
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withTreeMode(@NotNull final TreeMode mode) {
        Objects.requireNonNull(mode, "mode");
        return this.copy(mode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy with a consecutive non-consuming lookup budget.
     *
     * @param fuel the budget from {@value #MIN_FUEL} through {@link Integer#MAX_VALUE}
     * @return a distinct options instance
     * @throws IllegalArgumentException if {@code fuel} is below {@value #MIN_FUEL}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withFuel(@Range(from = MIN_FUEL, to = Integer.MAX_VALUE) final int fuel) {
        if (fuel < MIN_FUEL) {
            throw new IllegalArgumentException("fuel must be at least " + MIN_FUEL + ": " + fuel);
        }
        return this.copy(this.treeMode, fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy with an absolute compact-event limit.
     *
     * @param max the limit from {@value #MIN_MAX_EVENTS} through {@value #DEFAULT_MAX_EVENTS}
     * @return a distinct options instance
     * @throws IllegalArgumentException if {@code max} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withMaxEvents(@Range(from = MIN_MAX_EVENTS, to = DEFAULT_MAX_EVENTS) final int max) {
        if (max < MIN_MAX_EVENTS || max > DEFAULT_MAX_EVENTS) {
            throw new IllegalArgumentException("maxEvents must be in [" + MIN_MAX_EVENTS + ", "
                    + DEFAULT_MAX_EVENTS + "]: " + max);
        }
        return this.copy(this.treeMode, this.fuel, max, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy with the maximum live grammar-nesting depth.
     *
     * <p>Every successful {@link Parser#nest()} occupies one level. A request beyond the limit reports {@code AN0202}
     * and skips the offending group without increasing the live depth.
     *
     * @param max the limit from {@value #MIN_MAX_NESTING} through {@value #MAX_MAX_NESTING}
     * @return a distinct options instance
     * @throws IllegalArgumentException if {@code max} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withMaxNesting(
            @Range(from = MIN_MAX_NESTING, to = MAX_MAX_NESTING) final int max) {
        if (max < MIN_MAX_NESTING || max > MAX_MAX_NESTING) {
            throw new IllegalArgumentException("maxNesting must be in [" + MIN_MAX_NESTING + ", "
                    + MAX_MAX_NESTING + "]: " + max);
        }
        return this.copy(this.treeMode, this.fuel, this.maxEvents, max, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer, this.cancellation,
                this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy with the maximum parser errors recordable at one position before reaching a lower
     * grammar-nesting depth.
     *
     * <p>The bound counts emitted, cascade-suppressed and grammar-reported entries. An error at a lower
     * grammar-nesting depth starts a new run so recovery can report missing delimiters while unwinding; an error at
     * the same or a deeper depth continues the run. Recording one more than the limit without reaching a lower depth
     * raises {@link GrammarException} with {@code AN0293}, preventing a non-consuming error loop that enters and
     * leaves nesting scopes.
     *
     * @param threshold the limit from {@value #MIN_REPEATED_ERROR_THRESHOLD} through
     *                  {@value #MAX_REPEATED_ERROR_THRESHOLD}
     * @return a distinct options instance
     * @throws IllegalArgumentException if {@code threshold} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withRepeatedErrorThreshold(
            @Range(from = MIN_REPEATED_ERROR_THRESHOLD, to = MAX_REPEATED_ERROR_THRESHOLD) final int threshold) {
        if (threshold < MIN_REPEATED_ERROR_THRESHOLD || threshold > MAX_REPEATED_ERROR_THRESHOLD) {
            throw new IllegalArgumentException("repeatedErrorThreshold must be in ["
                    + MIN_REPEATED_ERROR_THRESHOLD + ", " + MAX_REPEATED_ERROR_THRESHOLD + "]: " + threshold);
        }
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, threshold,
                this.relexing, this.grammarBugPolicy, this.tracer, this.cancellation,
                this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy that enables or disables parser-directed suffix relexing.
     *
     * <p>When enabled for a {@link de.splatgames.aether.nodes.lex.TokenBuffer}, lexer diagnostics remain pending until
     * the parser consumes their token, finishes or is aborted. A later {@link Parser#relexFrom(
     * de.splatgames.aether.nodes.lex.ModeStack, de.splatgames.aether.nodes.lex.Lexer)} may then replace the unconsumed
     * suffix without emitting stale diagnostics. Other {@link de.splatgames.aether.nodes.lex.TokenInput}
     * implementations still submit their flat diagnostic list during parser construction.
     *
     * @param relexing whether parser-directed suffix relexing is enabled
     * @return a distinct options instance
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withRelexing(final boolean relexing) {
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting,
                this.repeatedErrorThreshold, relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy with the policy used by the later parse boundary for grammar defects.
     *
     * <p>{@link Parser} itself always throws {@link GrammarException}; the boundary may report bug diagnostics under
     * {@link GrammarBugPolicy#REPORT}. Input-limit code {@code AN0206} is reported regardless of this setting.
     *
     * @param policy the production or testing policy
     * @return a distinct options instance
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withGrammarBugPolicy(@NotNull final GrammarBugPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, policy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy with an optional synchronous parser observer.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=traceParse :
     * final StringBuilder trace = new StringBuilder();
     * final ParseTracer tracer = new TextTracer(trace);
     * final ParseOptions options = ParseOptions.tree().withTracer(tracer);
     * final Parser parser = Parser.create(tokens, options, Diagnostics.create());
     * final Marker root = parser.open();
     * parser.bump();
     * root.complete(kind(TinyKind.ROOT));
     * parser.finish();
     * return trace.toString();
     * }
     * <!-- @formatter:on -->
     *
     * @param tracer the observer, or {@code null} to disable tracing
     * @return a distinct options instance
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withTracer(@Nullable final ParseTracer tracer) {
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy using a cooperative cancellation source.
     *
     * @param cancellation the source polled by token scans, lookups, consumption and finalization
     * @return a distinct options instance
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withCancellation(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                cancellation, this.emitLexDiagnostics, this.partialInput, this.debug);
    }

    /**
     * Returns a copy that enables or suppresses emission of diagnostics already attached to the token input.
     *
     * @param emit whether construction emits token-input diagnostics in their existing order
     * @return a distinct options instance
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withLexDiagnostics(final boolean emit) {
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, emit, this.partialInput, this.debug);
    }

    /**
     * Returns a copy that permits or rejects unconsumed significant input at finish time.
     *
     * @param partial whether the grammar parses a fragment rather than a complete input
     * @return a distinct options instance
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withPartialInput(final boolean partial) {
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, partial, this.debug);
    }

    /**
     * Returns a copy that enables or disables marker creation-site capture.
     *
     * <p>Debug capture walks the stack at every event-mode {@link Parser#open()} call and is intended for grammar tests
     * and diagnosis rather than throughput-sensitive production parsing. Creation sites are retained only while their
     * markers remain open; completion and abandonment release them.
     *
     * @param debug whether creation sites of currently open markers are captured
     * @return a distinct options instance
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ParseOptions withDebug(final boolean debug) {
        return this.copy(this.treeMode, this.fuel, this.maxEvents, this.maxNesting, this.repeatedErrorThreshold,
                this.relexing, this.grammarBugPolicy, this.tracer,
                this.cancellation, this.emitLexDiagnostics, this.partialInput, debug);
    }

    /**
     * Returns the event-recording mode.
     *
     * @return {@link TreeMode#NONE} by default
     */
    @NotNull
    @Contract(pure = true)
    public TreeMode treeMode() {
        return this.treeMode;
    }

    /**
     * Returns the consecutive non-consuming lookup budget.
     *
     * @return a value from {@value #MIN_FUEL} through {@link Integer#MAX_VALUE}
     */
    @Contract(pure = true)
    public @Range(from = MIN_FUEL, to = Integer.MAX_VALUE) int fuel() {
        return this.fuel;
    }

    /**
     * Returns the absolute compact-event limit.
     *
     * @return a value from {@value #MIN_MAX_EVENTS} through {@value #DEFAULT_MAX_EVENTS}
     */
    @Contract(pure = true)
    public @Range(from = MIN_MAX_EVENTS, to = DEFAULT_MAX_EVENTS) int maxEvents() {
        return this.maxEvents;
    }

    /**
     * Returns the maximum live grammar-nesting depth.
     *
     * @return a value from {@value #MIN_MAX_NESTING} through {@value #MAX_MAX_NESTING}
     */
    @Contract(pure = true)
    public @Range(from = MIN_MAX_NESTING, to = MAX_MAX_NESTING) int maxNesting() {
        return this.maxNesting;
    }

    /**
     * Returns the maximum errors recordable at one position before reaching a lower grammar-nesting depth.
     *
     * @return a value from {@value #MIN_REPEATED_ERROR_THRESHOLD} through
     *         {@value #MAX_REPEATED_ERROR_THRESHOLD}
     */
    @Contract(pure = true)
    public @Range(from = MIN_REPEATED_ERROR_THRESHOLD, to = MAX_REPEATED_ERROR_THRESHOLD)
            int repeatedErrorThreshold() {
        return this.repeatedErrorThreshold;
    }

    /**
     * Reports whether parser-directed suffix relexing is enabled.
     *
     * @return {@code false} by default
     */
    @Contract(pure = true)
    public boolean relexing() {
        return this.relexing;
    }

    /**
     * Returns the policy used by the later parse boundary for grammar defects.
     *
     * @return {@link GrammarBugPolicy#REPORT} by default
     */
    @NotNull
    @Contract(pure = true)
    public GrammarBugPolicy grammarBugPolicy() {
        return this.grammarBugPolicy;
    }

    /**
     * Returns the synchronous parser observer.
     *
     * @return the configured tracer, or {@code null} when tracing is disabled
     */
    @Nullable
    @Contract(pure = true)
    public ParseTracer tracer() {
        return this.tracer;
    }

    /**
     * Returns the cooperative cancellation source.
     *
     * @return {@link Cancellation#NONE} by default or the exact configured source
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Reports whether token-input lexer diagnostics are emitted during parser construction.
     *
     * @return {@code true} by default
     */
    @Contract(pure = true)
    public boolean emitsLexDiagnostics() {
        return this.emitLexDiagnostics;
    }

    /**
     * Reports whether unconsumed significant input is accepted without {@code AN0203}.
     *
     * @return {@code false} by default
     */
    @Contract(pure = true)
    public boolean partialInput() {
        return this.partialInput;
    }

    /**
     * Reports whether event-mode markers capture creation sites while open.
     *
     * @return {@code false} by default
     */
    @Contract(pure = true)
    public boolean debug() {
        return this.debug;
    }

    /**
     * Returns a bounded deterministic summary containing the mode and non-default settings.
     *
     * @return a string such as {@code ParseOptions[mode=EVENTS, fuel=10000, policy=THROW, debug]}
     */
    @NotNull
    @Override
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        final StringBuilder result = new StringBuilder("ParseOptions[mode=").append(this.treeMode);
        if (this.fuel != DEFAULT_FUEL) {
            result.append(", fuel=").append(this.fuel);
        }
        if (this.maxEvents != DEFAULT_MAX_EVENTS) {
            result.append(", maxEvents=").append(this.maxEvents);
        }
        if (this.maxNesting != DEFAULT_MAX_NESTING) {
            result.append(", maxNesting=").append(this.maxNesting);
        }
        if (this.repeatedErrorThreshold != DEFAULT_REPEATED_ERROR_THRESHOLD) {
            result.append(", repeatedErrorThreshold=").append(this.repeatedErrorThreshold);
        }
        if (this.relexing) {
            result.append(", relexing");
        }
        if (this.grammarBugPolicy != GrammarBugPolicy.REPORT) {
            result.append(", policy=").append(this.grammarBugPolicy);
        }
        if (this.tracer != null) {
            result.append(", tracer");
        }
        if (this.cancellation != Cancellation.NONE) {
            result.append(", cancellation");
        }
        if (!this.emitLexDiagnostics) {
            result.append(", noLexDiagnostics");
        }
        if (this.partialInput) {
            result.append(", partialInput");
        }
        if (this.debug) {
            result.append(", debug");
        }
        return result.append(']').toString();
    }

    /**
     * Creates a distinct instance after the public copy method has validated its changed argument.
     *
     * @param treeMode whether events are recorded
     * @param fuel the non-consuming lookup budget
     * @param maxEvents the compact-event limit
     * @param maxNesting the maximum live grammar-nesting depth
     * @param repeatedErrorThreshold the maximum errors recorded at one position before reaching a lower
     *                               grammar-nesting depth
     * @param relexing whether parser-directed suffix relexing is enabled
     * @param grammarBugPolicy the parse-boundary grammar-bug policy
     * @param tracer the optional observer
     * @param cancellation the cancellation source
     * @param emitLexDiagnostics whether input diagnostics are emitted
     * @param partialInput whether trailing significant input is accepted
     * @param debug whether marker sites are captured
     * @return a distinct immutable instance
     */
    @NotNull
    private ParseOptions copy(@NotNull final TreeMode treeMode, final int fuel, final int maxEvents,
                              final int maxNesting, final int repeatedErrorThreshold, final boolean relexing,
                              @NotNull final GrammarBugPolicy grammarBugPolicy, @Nullable final ParseTracer tracer,
                              @NotNull final Cancellation cancellation, final boolean emitLexDiagnostics,
                              final boolean partialInput, final boolean debug) {
        return new ParseOptions(treeMode, fuel, maxEvents, maxNesting, repeatedErrorThreshold, relexing,
                grammarBugPolicy, tracer, cancellation, emitLexDiagnostics, partialInput, debug);
    }
}

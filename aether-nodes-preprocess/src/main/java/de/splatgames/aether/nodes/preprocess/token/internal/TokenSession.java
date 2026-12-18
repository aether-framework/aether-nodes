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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.DirectiveOccurrence;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalState;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalDirective;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalHost;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalStack;
import de.splatgames.aether.nodes.preprocess.directive.internal.DirectiveReporting;
import de.splatgames.aether.nodes.preprocess.include.IncludeFailure;
import de.splatgames.aether.nodes.preprocess.include.IncludeMode;
import de.splatgames.aether.nodes.preprocess.include.TextualCyclePolicy;
import de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting;
import de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting.IncludeLink;
import de.splatgames.aether.nodes.preprocess.internal.RunSupport;
import de.splatgames.aether.nodes.preprocess.text.internal.GuardTracker;
import de.splatgames.aether.nodes.preprocess.text.internal.RunSignal;
import de.splatgames.aether.nodes.preprocess.token.ArgumentDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.ScratchBuffer;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Executes one iterative Prosser token-expansion run.
 *
 * <p>Input frames and scan/invocation tasks are explicit stacks. Argument pre-expansion receives a frame base, so it
 * cannot consume rows following the argument. All proportional loops advance the session's threshold-based cancellation
 * and budget poll counter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TokenSession {

    /**
     * Retained row flags before final adjacency is derived.
     */
    private static final int RETAINED_FLAGS = TokenFlags.LEXER_SETTABLE
        | TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START;

    /**
     * Newline and logical-line-start flags inherited by an expansion's first token.
     */
    private static final int PREFIX_FLAGS = TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START;

    /**
     * Number of row operations between cancellation and budget polls.
     */
    private static final long POLL_INTERVAL = 1_024L;

    /**
     * Immutable engine configuration.
     */
    @NotNull
    private final TokenEngineConfig config;
    /**
     * Root source unit.
     */
    @NotNull
    private final SourceUnit root;
    /**
     * Active source-map lineage.
     */
    @NotNull
    private final SourceMap sources;
    /**
     * Caller diagnostic collector.
     */
    @NotNull
    private final Diagnostics diagnostics;
    /**
     * Optional external budget.
     */
    @Nullable
    private final Budget budget;
    /**
     * Effective cancellation including budget cancellation.
     */
    @NotNull
    private final Cancellation cancellation;
    /**
     * Root tokenization.
     */
    @NotNull
    private final TokenBuffer rootTokens;
    /**
     * Session macro environment and compiler cache.
     */
    @NotNull
    private final SessionScope scope;
    /**
     * Resolver snapshot, include suppression, guards, and structural cache for this run.
     */
    @NotNull
    private final TokenIncludes includes;
    /**
     * Canonical Prosser hide sets.
     */
    @NotNull
    private final HideSets hideSets = new HideSets();
    /**
     * Final output recorder.
     */
    @NotNull
    private final OutputRecorder output;
    /**
     * Macro names whose reduced-detail hygiene warning has been reported.
     */
    @NotNull
    private final Set<String> ignoredHygiene = new HashSet<>();
    /**
     * Input frames, bottom first.
     */
    @NotNull
    private final ArrayList<InputFrame> frames = new ArrayList<>();
    /**
     * Driver tasks, bottom first.
     */
    @NotNull
    private final ArrayList<Task> tasks = new ArrayList<>();
    /**
     * Root lexer diagnostics waiting for a final output owner.
     */
    @NotNull
    private final ArrayList<Diagnostic> pendingDiagnostics = new ArrayList<>();
    /**
     * Sticky session stop signal.
     */
    @NotNull
    private final RunSignal stopSignal = new RunSignal("token-stop");
    /**
     * Recoverable invocation-overflow signal.
     */
    @NotNull
    private final RunSignal overflowSignal = new RunSignal("token-overflow");
    /**
     * Error count observed before the run.
     */
    private final int errorsBefore;
    /**
     * Root and included input-unit indices used for provenance classification.
     */
    @NotNull
    private final Set<Integer> inputUnits = new HashSet<>();
    /**
     * Mutable report metadata accumulated in processing order.
     */
    @NotNull
    private final PreprocessReport.Builder report = PreprocessReport.builder();
    /**
     * Conditional state machine, or {@code null} when conditionals are disabled.
     */
    @Nullable
    private final ConditionalStack conditionals;
    /**
     * Token-specific host for conditional callbacks.
     */
    @NotNull
    private final ConditionalHost conditionalHost = new TokenConditionalHost();
    /**
     * Next deterministic source sequence identifier.
     */
    private int nextSequence;
    /**
     * Charged macro-invocation steps.
     */
    private long steps;
    /**
     * Counted row operations.
     */
    private long rowOperations;
    /**
     * Next row-operation polling threshold.
     */
    private long nextPoll = POLL_INTERVAL;
    /**
     * Approximate live rows retained outside final output.
     */
    private long liveRows;
    /**
     * Effective expansion depth, reduced after recoverable overflow.
     */
    private int effectiveDepth;
    /**
     * Number of active isolated argument and callback re-entry scans.
     */
    private int activePreexpansions;
    /**
     * Additional depth charge for active callback re-entry levels.
     */
    private int reentryLevel;
    /**
     * First preprocessing error proof.
     */
    @Nullable
    private ErrorReported errorProof;
    /**
     * Recoverable overflow owner selected before throwing {@link #overflowSignal}.
     */
    @Nullable
    private InvocationTaskBase overflowOwner;
    /**
     * Invocation currently running synchronous substitution.
     */
    @Nullable
    private InvocationTask producingInvocation;
    /**
     * Lazily allocated scratch spelling buffer.
     */
    @Nullable
    private ScratchBuffer scratch;
    /**
     * Foreign definition inputs materialized once in this source-map lineage.
     */
    @NotNull
    private final IdentityHashMap<TokenInput, MacroCompiler.MaterializedTokens> materializedDefinitions =
            new IdentityHashMap<>();
    /**
     * Whether a finite work or output budget stopped the run.
     */
    private boolean budgetExhausted;
    /**
     * Sticky stop state checked by callback-facing helpers.
     */
    private boolean stopped;
    /**
     * Input frame whose conditional callback is active.
     */
    @Nullable
    private UnitFrame conditionalUnit;
    /**
     * Recognized directive whose conditional callback is active.
     */
    @Nullable
    private DirectiveLines.Recognized conditionalDirective;
    /**
     * Scan that owns an active conditional callback.
     */
    @Nullable
    private ScanTask conditionalScan;
    /**
     * Include capabilities and pending cached rows of the active directive handler.
     */
    @Nullable private DirectiveCall directiveCall;

    /**
     * Creates and validates one session, then tokenizes its root once.
     *
     * @param config immutable engine configuration
     * @param request caller run request
     * @param predefined immutable predefined macro table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the request root is not its map's live unit
     * @throws IllegalStateException if the diagnostic collector is finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is already requested
     */
    public TokenSession(@NotNull final TokenEngineConfig config,
            @NotNull final PreprocessRequest request,
            @NotNull final MacroTable predefined) {
        this.config = Objects.requireNonNull(config, "config");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(predefined, "predefined");
        this.root = request.root();
        this.sources = this.root.map();
        if (this.sources.findUnit(this.root.id()) != this.root) {
            throw new IllegalArgumentException("request root is not the live source unit " + this.root.id());
        }
        this.diagnostics = request.diagnostics();
        if (this.diagnostics.isFinished()) {
            throw new IllegalStateException("diagnostics collector is already finished");
        }
        this.budget = request.budget();
        this.cancellation = RunSupport.cancellationFor(request.cancellation(), this.budget);
        this.cancellation.checkCancelled();
        this.errorsBefore = this.diagnostics.errorCount();
        this.effectiveDepth = config.limits().maxExpansionDepth();
        this.rootTokens = Tokenizer.tokenize(
                this.root, config.vocabulary(), config.lexer(),
                config.lexOptions().withCancellation(this.cancellation));
        this.inputUnits.add(this.root.id().index());
        this.output = new OutputRecorder(
                config.detail(), this.sources, this.root, this.cancellation, this::freshSequence,
                this.inputUnits::contains);
        this.scope = new SessionScope(
                config, this.sources, this.diagnostics, predefined,
                this::freshSequence, this.cancellation);
        this.includes = new TokenIncludes(request, config.includeOptions());
        this.conditionals = config.conditionalKeywords() == null ? null : new ConditionalStack(
                config.conditionalKeywords(), config.limits(), this.diagnostics);
    }

    /**
     * Executes expansion and returns trimmed immutable output data.
     *
     * @return immutable internal output
     * @throws IllegalStateException if the completed run violates an internal accounting invariant
     */
    @NotNull
    public TokenOutput run() {
        try {
            if (this.conditionals != null) {
                this.conditionals.enterUnit(this.root);
            }
            if (this.includes.options().onceByDefault()) {
                this.includes.markOnce(this.root.resource());
            }
            this.frames.add(new UnitFrame(
                    this.root, this.rootTokens, null, false, null, 0, false));
            this.tasks.add(new ScanTask(null, 0, null, false, false));
            this.drive();
        } catch (final RunSignal signal) {
            if (signal != this.stopSignal) {
                throw signal;
            }
        } finally {
            this.queueOpenUnitDiagnostics();
            this.sealScratch();
        }
        this.closeOutputGroup(true);
        if (!this.pendingDiagnostics.isEmpty()) {
            if (this.output.size() == 0) {
                final ErrorReported proof = this.diagnostics.emitAll(this.pendingDiagnostics);
                this.recordProof(proof);
            } else {
                this.output.attach(this.output.size() - 1, this.pendingDiagnostics);
            }
            this.pendingDiagnostics.clear();
        }
        this.recordProof(this.scope.errorProof());
        ErrorReported proof = this.errorProof;
        if (proof == null && this.diagnostics.errorCount() > this.errorsBefore) {
            proof = this.diagnostics.findErrorProof();
        }
        if (this.budgetExhausted && proof == null) {
            throw new IllegalStateException("budget exhaustion did not report an error");
        }
        if (this.conditionals != null) {
            for (final Span range : this.conditionals.inactiveRanges()) {
                this.report.addInactiveRange(range);
            }
        }
        final PreprocessReport completedReport = this.report
                .budgetExhausted(this.budgetExhausted)
                .errorProof(proof)
                .steps(this.steps)
                .outputSize(this.output.size())
                .build();
        return this.output.finish(
                this.config, this.root, this.rootTokens, completedReport, this.scope.snapshot(), this.cancellation);
    }

    /**
     * Returns the immutable engine configuration to session helpers.
     *
     * @return immutable configuration
     */
    @NotNull
    TokenEngineConfig config() {
        return this.config;
    }

    /**
     * Returns the active source-map lineage to session helpers.
     *
     * @return source map
     */
    @NotNull
    SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the run diagnostics to an active callback context.
     *
     * @return open run collector
     */
    @NotNull
    Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns effective run cancellation to an active callback context.
     *
     * @return combined cancellation signal
     */
    @NotNull
    Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Verifies a callback's sticky run and invocation state.
     *
     * @param state active callback state
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @SuppressWarnings("ReferenceEquality")
    void requireCallback(@NotNull final CallbackState state) {
        Objects.requireNonNull(state, "state");
        this.ensureRunning();
        if (this.overflowOwner == state.owner) {
            throw this.overflowSignal;
        }
    }

    /**
     * Reports whether a callback is a registered directive handler.
     *
     * @param state active callback state
     * @return whether include and remap mutation are permitted
     */
    boolean callbackIsDirectiveHandler(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return state.kind == CallbackKind.DIRECTIVE;
    }

    /**
     * Creates one independently scoped macro-environment view.
     *
     * @param state active callback state
     * @return active scope view
     */
    @NotNull
    SessionScope.CallbackView openCallbackScope(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return this.scope.openView(
                state.owner.data.callSite, () -> this.requireCallback(state), this::stopForSourceLimit);
    }

    /**
     * Records a source-map limit from a callback-scoped macro operation and stops the run.
     *
     * @param failure reported source-map limit
     */
    private void stopForSourceLimit(@NotNull final SourceLimitException failure) {
        this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
        this.stop(false);
        throw this.stopSignal;
    }

    /**
     * Returns the stable invoked name.
     *
     * @param state active callback state
     * @return invoked name
     */
    @NotNull
    String callbackName(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return state.owner.name;
    }

    /**
     * Returns the macro-name input location.
     *
     * <p>Callback source-position queries describe the input token that invoked the macro rather than the output
     * provenance group currently collecting that token. This keeps position-dependent macros independent of the
     * requested output provenance detail.
     *
     * @param state active callback state
     * @return name span
     */
    @NotNull
    Span callbackNameSpan(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return state.owner.data.callbackNameSpan;
    }

    /**
     * Returns the complete invocation call site.
     *
     * @param state active callback state
     * @return call-site span
     */
    @NotNull
    Span callbackCallSite(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return state.owner.data.callSite;
    }

    /**
     * Returns the number of collected procedural arguments.
     *
     * @param state active callback state
     * @return argument count
     */
    int callbackArgumentCount(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return state.owner.data.raw.length;
    }

    /**
     * Snapshots one raw callback argument into an immutable row input.
     *
     * @param state active callback state
     * @param index argument index
     * @return stable row input
     */
    @NotNull
    RowInput callbackArgument(@NotNull final CallbackState state, final int index) {
        this.requireCallback(state);
        Objects.checkIndex(index, state.owner.data.raw.length);
        return new RowInput(this, state.owner.data.raw[index], state.owner.data.callSite);
    }

    /**
     * Returns the source unit containing the callback's public name location.
     *
     * @param state active callback state
     * @return live current unit
     */
    @NotNull
    SourceUnit callbackCurrentUnit(@NotNull final CallbackState state) {
        this.requireCallback(state);
        if (state.unit != null) {
            return state.unit.unit;
        }
        final Span nameSpan = this.callbackNameSpan(state);
        return Objects.requireNonNull(this.sources.findUnit(nameSpan.unit()), "callback current unit");
    }

    /**
     * Returns one directive callback's raw argument slice.
     *
     * @param state active callback state
     * @param line exact currently handled directive
     * @return slice including trivia between significant argument tokens
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if no directive or another line is being handled
     */
    @NotNull
    TokenSlice callbackArgumentTokens(@NotNull final CallbackState state,
            @NotNull final DirectiveLine line) {
        this.requireCallback(state);
        Objects.requireNonNull(line, "line");
        final UnitFrame unit = state.unit;
        final DirectiveLines.Recognized recognized = state.directive;
        if (unit == null || recognized == null || recognized.line() != line) {
            if (recognized == null) {
                throw new IllegalArgumentException("no directive is being handled");
            }
            throw new IllegalArgumentException("line is not the directive currently handled");
        }
        if (recognized.firstArgumentOrdinal() > recognized.lastOrdinal()) {
            final int nameRaw = unit.significant[recognized.nameOrdinal()];
            return TokenSlice.of(unit.tokens, nameRaw + 1, nameRaw + 1);
        }
        final int from = unit.significant[recognized.firstArgumentOrdinal()];
        final int to = unit.significant[recognized.lastOrdinal()] + 1;
        return TokenSlice.of(unit.tokens, from, to);
    }

    /**
     * Returns live conditional state to callback contexts.
     *
     * @param state active callback state
     * @return configured stack, or {@code null} when conditionals are disabled
     */
    @Nullable
    ConditionalState callbackConditionals(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return this.conditionals;
    }

    /**
     * Resolves one include requested by the active directive handler.
     *
     * <p>Kept in step with {@code TextSession.include} and {@code TextSession.loadInclude}: resolution, once, and
     * guard suppression, active stack cycles, structural caching, depth, loading, and source registration occur in that
     * order.
     *
     * @param state active handler callback
     * @param line exact handled directive line
     * @param requestText exact resolver request
     * @param searchBase explicit base, or {@code null}
     * @param relative whether a missing explicit base uses the current resource
     * @return entry, policy suppression, cached splice, or reported failure
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code line} is not the handled directive
     * @throws IllegalStateException if the callback is not a directive handler
     */
    @NotNull
    TextualInclude callbackInclude(@NotNull final CallbackState state,
            @NotNull final DirectiveLine line,
            @NotNull final String requestText,
            @Nullable final ResourceId searchBase,
            final boolean relative) {
        final DirectiveCall call = this.requireDirectiveCall(state, line);
        Objects.requireNonNull(requestText, "request");
        this.chargeDirectiveStep(line);
        this.cancellation.checkCancelled();
        final UnitFrame current = Objects.requireNonNull(state.unit, "directive unit");
        final ResourceId base = relative && searchBase == null ? current.unit.resource() : searchBase;
        final ResourceLookup lookup = this.includes.resolve(requestText, base);
        if (!(lookup instanceof ResourceLookup.Found found)) {
            final ErrorReported proof = PreprocessReporting.lookupFailed(
                    this.diagnostics, lookup, requestText, line.argument());
            this.recordProof(proof);
            final IncludeFailure failure = switch (lookup) {
                case ResourceLookup.NotFound ignored -> IncludeFailure.NOT_FOUND;
                case ResourceLookup.Denied ignored -> IncludeFailure.DENIED;
                case ResourceLookup.Invalid ignored -> IncludeFailure.INVALID_REQUEST;
                case ResourceLookup.Found ignored -> throw new AssertionError("handled found lookup");
            };
            this.addInclude(line, requestText, null, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(failure, proof);
        }

        final ResourceId id = found.resource();
        if (this.includes.options().mode() == IncludeMode.TEXTUAL) {
            if (this.includes.isOnce(id)) {
                this.addInclude(line, requestText, id, null, IncludeEdgeKind.SKIPPED_ONCE);
                return new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_ONCE);
            }
            final String guard = this.includes.guard(id);
            if (guard != null && this.scope.lookup(guard) != null) {
                this.addInclude(line, requestText, id, null, IncludeEdgeKind.SKIPPED_GUARDED);
                return new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_GUARDED);
            }
        }

        final int active = this.activeResourceIndex(id);
        if (active >= 0) {
            if (this.includes.options().mode() == IncludeMode.TEXTUAL) {
                final UnitFrame activeFrame = (UnitFrame) this.frames.get(active);
                final String candidate = activeFrame.guard.guardCandidate();
                if (candidate != null && this.scope.lookup(candidate) != null) {
                    this.addInclude(line, requestText, id, null, IncludeEdgeKind.SKIPPED_GUARDED);
                    return new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_GUARDED);
                }
                if (this.includes.options().cyclePolicy() == TextualCyclePolicy.DEPTH_LIMITED) {
                    return this.loadInclude(call, line, requestText, id, false);
                }
            }
            final ErrorReported proof = PreprocessReporting.cycle(
                    this.diagnostics, line.line(), id, this.includeChain(active));
            this.recordProof(proof);
            this.addInclude(line, requestText, id, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(IncludeFailure.CYCLE, proof);
        }

        if (this.includes.options().mode() == IncludeMode.STRUCTURAL) {
            final TokenIncludes.Cached cached = this.includes.cached(id);
            if (cached != null) {
                this.appendCached(call, cached.rows(), line);
                this.addInclude(line, requestText, id, cached.unit().id(), IncludeEdgeKind.CACHED);
                return new TextualInclude.Skipped(IncludeEdgeKind.CACHED);
            }
        }
        return this.loadInclude(
                call, line, requestText, id,
                this.includes.options().mode() == IncludeMode.STRUCTURAL);
    }

    /**
     * Marks the active directive unit for one-time textual inclusion.
     *
     * @param state active handler callback
     * @throws IllegalStateException if the callback is not a directive handler
     */
    void callbackMarkOnce(@NotNull final CallbackState state) {
        this.requireCallback(state);
        if (state.kind != CallbackKind.DIRECTIVE || state.unit == null) {
            throw new IllegalStateException("include services are available only from directive handlers");
        }
        this.includes.markOnce(state.unit.unit.resource());
    }

    /**
     * Records or replaces one pending handler line remap.
     *
     * @param state active callback state
     * @param line exact handled directive
     * @param nextLine positive presented line of the following physical line
     * @param presentedName optional presented source name
     * @throws NullPointerException if {@code state} or {@code line} is {@code null}
     * @throws IllegalArgumentException if the line identity or line number is invalid
     * @throws IllegalStateException if the callback is not a directive handler
     */
    void callbackRemap(@NotNull final CallbackState state,
            @NotNull final DirectiveLine line,
            final int nextLine,
            @Nullable final String presentedName) {
        this.requireCallback(state);
        Objects.requireNonNull(line, "line");
        if (state.kind != CallbackKind.DIRECTIVE || state.directive == null) {
            throw new IllegalStateException("line remapping is available only from directive handlers");
        }
        if (state.directive.line() != line) {
            throw new IllegalArgumentException("line remapping requires the currently handled directive");
        }
        this.requireDirectiveCall(state, line);
        if (nextLine < 1) {
            throw new IllegalArgumentException("nextLine must be positive: " + nextLine);
        }
        final UnitFrame unit = Objects.requireNonNull(state.unit, "directive unit");
        final LineRemap remap = new LineRemap(line.line().end(), nextLine, presentedName);
        if (!unit.remaps.isEmpty() && unit.remaps.getLast().offset() == remap.offset()) {
            unit.remaps.set(unit.remaps.size() - 1, remap);
        } else {
            unit.remaps.add(remap);
        }
    }

    /**
     * Computes a presumed position including pending remaps of an open input unit.
     *
     * <p>The calculation mirrors {@link SourceMap#presumedPosition(SourceId, int, ColumnUnit)} but avoids copying the
     * pending remap table after every directive. It finds the last applicable pending remap with binary search.
     *
     * @param unit source unit id
     * @param offset UTF-16 source offset
     * @param columns requested column unit
     * @return physical or remapped position
     * @throws NullPointerException if {@code unit} or {@code columns} is {@code null}
     */
    @NotNull
    PresumedPosition presumedPosition(@NotNull final SourceId unit,
            final int offset,
            @NotNull final ColumnUnit columns) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(columns, "columns");
        UnitFrame open = null;
        for (final InputFrame frame : this.frames) {
            if (frame instanceof final UnitFrame candidate && candidate.unit.id().equals(unit)) {
                open = candidate;
            }
        }
        if (open == null || open.remaps.isEmpty()) {
            return this.sources.presumedPosition(unit, offset, columns);
        }
        int firstAfter = open.remaps.size();
        int first = 0;
        while (first < firstAfter) {
            final int middle = (first + firstAfter) >>> 1;
            if (open.remaps.get(middle).offset() <= offset) {
                first = middle + 1;
            } else {
                firstAfter = middle;
            }
        }
        if (first == 0) {
            return this.sources.presumedPosition(unit, offset, columns);
        }
        final LineRemap selected = open.remaps.get(first - 1);
        final SourceUnit source = open.unit;
        final LineMap lines = source.text().lines();
        final int physical = lines.lineOf(offset);
        final int remapLine = lines.lineOf(selected.offset());
        final long delta = (long) physical - remapLine - 1L;
        final int line = (int) Math.max(1L,
                Math.min((long) selected.presentedLine() + delta, Integer.MAX_VALUE));
        final PresumedPosition physicalPosition = this.sources.presumedPosition(unit, offset, columns);
        final String name = selected.presentedName() == null
                ? physicalPosition.name() : selected.presentedName();
        return new PresumedPosition(name, line, physicalPosition.column());
    }

    /**
     * Expands one compatible slice through a bounded re-entrant scan.
     *
     * @param state active callback state
     * @param tokens input slice
     * @param protectDefined whether to preserve a configured defined expression
     * @return stable result slice, or the input at the re-entry limit under continuation policy
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    TokenSlice expandCallback(@NotNull final CallbackState state,
            @NotNull final TokenSlice tokens,
            final boolean protectDefined) {
        this.requireCallback(state);
        Objects.requireNonNull(tokens, "tokens");
        this.requireCompatible(tokens);
        if (this.reentryLevel >= 64) {
            final Span anchor = state.owner.data.callSite;
            this.recordProof(this.diagnostics.error(
                    PreprocessCodes.EXPANSION_DEPTH_EXCEEDED, anchor,
                    Arg.number("limit", 64), Arg.code("name", state.owner.name)));
            if (this.config.overflow() == OverflowAction.CONTINUE) {
                return tokens;
            }
            this.appendTerminalError(state.owner.data, state.owner.name);
            this.stop(true);
            throw this.stopSignal;
        }

        final Rows imported = this.importSlice(tokens, state.owner.name, state.owner.data.callSite);
        final Rows sink = new Rows();
        final int frameCount = this.frames.size();
        final int taskCount = this.tasks.size();
        final int base = this.frames.size();
        this.frames.add(new RowsFrame(imported, true));
        final boolean nestedMacro = state.kind == CallbackKind.MACRO;
        if (nestedMacro) {
            this.reentryLevel++;
            this.activePreexpansions++;
        }
        try {
            this.tasks.add(new ScanTask(sink, base, state.owner, true, protectDefined));
            this.driveUntil(taskCount);
            final RowInput result = new RowInput(this, sink, tokens.span());
            return TokenSlice.of(result, 0, result.size() - 1);
        } finally {
            this.truncateFrames(frameCount);
            this.truncateTasks(taskCount);
            if (nestedMacro) {
                this.activePreexpansions--;
                this.reentryLevel--;
            }
            this.releaseLiveRows(sink.size());
        }
    }

    /**
     * Copies compatible tokens into one procedural output.
     *
     * @param state active callback state
     * @param tokens input slice
     * @param role copied provenance role
     * @param resolvedAt optional full-provenance resolution override
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the role or resolution span is invalid
     */
    void emitterCopy(@NotNull final CallbackState state,
            @NotNull final TokenSlice tokens,
            @NotNull final SegmentRole role,
            @Nullable final Span resolvedAt) {
        this.requireCallback(state);
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(role, "role");
        if (role == SegmentRole.SYNTHESIZED) {
            throw new IllegalArgumentException("copied tokens cannot have SYNTHESIZED role");
        }
        if (resolvedAt != null && this.usableSpan(resolvedAt) == null) {
            throw new IllegalArgumentException("resolvedAt is not a live source span: " + resolvedAt);
        }
        final Rows imported = this.importSlice(tokens, state.owner.name, state.owner.data.callSite);
        this.emitterCopyRows(state, imported, role, resolvedAt);
    }

    /**
     * Copies stored definition tokens, materializing a foreign input once in the active source-map lineage.
     *
     * @param state active callback state
     * @param tokens definition-token slice
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IllegalArgumentException if the definition input uses another kind registry
     */
    void emitterCopyDefinition(@NotNull final CallbackState state,
            @NotNull final TokenSlice tokens) {
        this.requireCallback(state);
        Objects.requireNonNull(tokens, "tokens");
        if (this.isCompatible(tokens)) {
            this.emitterCopy(state, tokens, SegmentRole.DEFINITION, null);
            return;
        }
        final TokenInput input = tokens.tokens();
        if (input.vocabulary().registry() != this.config.vocabulary().registry()) {
            throw new IllegalArgumentException("definition tokens use another kind registry");
        }
        MacroCompiler.MaterializedTokens materialized = this.materializedDefinitions.get(input);
        if (materialized == null) {
            final long[] scanOperations = {0L};
            try {
                materialized = MacroCompiler.materializeTokens(
                        state.owner.name,
                        input,
                        0,
                        input.size() - 1,
                        this.sources,
                        () -> {
                            scanOperations[0]++;
                            if (scanOperations[0] % POLL_INTERVAL == 0L) {
                                this.poll(state.owner.data.callSite);
                            }
                        },
                        () -> this.rowOperation(state.owner.data.callSite));
            } catch (final SourceLimitException failure) {
                this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
                this.stop(false);
                throw this.stopSignal;
            }
            this.materializedDefinitions.put(input, materialized);
        }
        final Rows imported = this.importMaterializedDefinition(
                state, tokens, materialized);
        this.emitterCopyRows(state, imported, SegmentRole.DEFINITION, null);
    }

    /**
     * Imports one selected range from a whole foreign definition materialization.
     *
     * @param state active callback state
     * @param tokens selected definition slice
     * @param materialized whole-input materialization
     * @return accounted rows with synthetic spelling and location
     * @throws IllegalStateException if materialization omits a selected significant token
     */
    @NotNull
    private Rows importMaterializedDefinition(@NotNull final CallbackState state,
            @NotNull final TokenSlice tokens,
            @NotNull final MacroCompiler.MaterializedTokens materialized) {
        final Rows result = new Rows();
        final int sequence = this.freshSequence();
        int previous = -1;
        int ordinal = 0;
        boolean completed = false;
        try {
            for (int raw = tokens.from(); raw < tokens.to(); raw++) {
                this.rowOperation(state.owner.data.callSite);
                if (tokens.tokens().kind(raw).isTrivia()) {
                    continue;
                }
                final int source = materialized.find(raw);
                if (source < 0) {
                    throw new IllegalStateException("materialized definition omits significant token " + raw);
                }
                final CompiledMacro.BodyToken token = materialized.bodyToken(source);
                final boolean separated = previous >= 0
                        && (raw > previous + 1
                        || (tokens.tokens().flags(previous) & TokenFlags.JOINT_WITH_NEXT) == 0);
                final Span spelling = token.spellingSpan();
                result.append(
                        token.kind().id(), token.flags(), separated ? Rows.SPACE_BEFORE : 0, 0, 0,
                        spelling.unit().index(), spelling.start(), spelling.end(),
                        spelling.unit().index(), spelling.start(), spelling.end(),
                        sequence, ordinal++);
                this.addLiveRows(1, state.owner.name, state.owner.data.callSite);
                previous = raw;
            }
            completed = true;
            return result;
        } finally {
            if (!completed) {
                this.releaseLiveRows(result.size());
            }
        }
    }

    /**
     * Transfers imported rows into callback output and assigns requested provenance.
     *
     * @param state active callback state
     * @param imported accounted rows to consume
     * @param role copied provenance role
     * @param resolvedAt optional resolution override
     */
    private void emitterCopyRows(@NotNull final CallbackState state,
            @NotNull final Rows imported,
            @NotNull final SegmentRole role,
            @Nullable final Span resolvedAt) {
        int sequence = -1;
        int ordinal = 0;
        int transferred = 0;
        try {
            for (int index = 0; index < imported.size(); index++) {
                this.rowOperation(publicLocation(imported, index));
                if (index == 0 || !sourceContiguous(imported, index - 1, index)) {
                    sequence = this.freshSequence();
                    ordinal = 0;
                } else {
                    ordinal++;
                }
                final int target = state.owner.outputRows.appendFrom(imported, index);
                final boolean spelled = (state.owner.outputRows.auxiliary(target) & Rows.ROLE_SPELLED) != 0;
                int auxiliary = state.owner.outputRows.auxiliary(target)
                        & (Rows.SPACE_BEFORE | Rows.ALL_ARGUMENT | Rows.ROLE_SPELLED);
                if (role == SegmentRole.DEFINITION) {
                    auxiliary = (auxiliary & ~Rows.ALL_ARGUMENT) | Rows.ROLE_DEFINITION;
                }
                state.owner.outputRows.auxiliary(target, auxiliary);
                state.owner.outputRows.source(target, sequence, ordinal);
                state.owner.origins.add(new EmittedOrigin(role, spelled, resolvedAt));
                transferred++;
                this.countInvocationRow(state.owner, state.owner.name, state.owner.data.callSite);
            }
        } finally {
            if (transferred < imported.size()) {
                this.releaseLiveRows(imported.size() - transferred);
            }
            imported.clear();
        }
    }

    /**
     * Reports whether consecutive copied rows retain one physical source sequence.
     *
     * @param rows copied source rows
     * @param left previous row index
     * @param right current row index
     * @return whether the rows were adjacent before procedural copying
     */
    private static boolean sourceContiguous(@NotNull final Rows rows, final int left, final int right) {
        return rows.sourceSequence(left) >= 0
                && rows.sourceSequence(left) == rows.sourceSequence(right)
                && rows.sourceIndex(right) == rows.sourceIndex(left) + 1;
    }

    /**
     * Appends one validated synthesized token to procedural output.
     *
     * @param state active callback state
     * @param kind expected token kind
     * @param spelling exact token spelling
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the spelling does not produce the requested kind
     */
    void emitterSynthesized(@NotNull final CallbackState state,
            @NotNull final SyntaxKind kind,
            @NotNull final String spelling) {
        this.requireCallback(state);
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(spelling, "spelling");
        if (kind.registry() != this.config.vocabulary().registry()
                || !kind.isToken() || kind.isTrivia() || kind.isEof()
                || this.singleTokenKind(spelling) != kind) {
            throw new IllegalArgumentException("spelling does not produce the requested significant token kind");
        }
        final Span stored = this.appendScratch(spelling, state.owner.data.callSite);
        state.owner.outputRows.append(
                kind.id(), 0, Rows.ROLE_SPELLED, 0, 0,
                state.owner.data.callSite.unit().index(), state.owner.data.callSite.start(),
                state.owner.data.callSite.end(), stored.unit().index(), stored.start(), stored.end(), -1, -1);
        this.addLiveRows(1, state.owner.name, state.owner.data.callSite);
        state.owner.origins.add(new EmittedOrigin(SegmentRole.SYNTHESIZED, true, null));
        this.countInvocationRow(state.owner, state.owner.name, state.owner.data.callSite);
    }

    /**
     * Polls cancellation and budget state for a procedural emitter.
     *
     * @param state active callback state
     */
    void callbackCheckpoint(@NotNull final CallbackState state) {
        this.requireCallback(state);
        this.poll(state.owner.data.callSite);
    }

    /**
     * Returns the procedural output size so far.
     *
     * @param state active callback state
     * @return emitted token count
     */
    int callbackEmitted(@NotNull final CallbackState state) {
        this.requireCallback(state);
        return state.owner.outputRows.size();
    }

    /**
     * Recognizes one exact synthesized spelling with effective run cancellation.
     *
     * @param text candidate complete token spelling
     * @return recognized kind, or {@code null}
     */
    @Nullable
    SyntaxKind singleTokenKind(@NotNull final String text) {
        return SingleTokenLexer.kindOf(
                this.config.lexer(), this.config.vocabulary(),
                this.config.lexOptions().withCancellation(this.cancellation), text);
    }

    /**
     * Rejects a token slice not owned by this session or a live compatible token buffer.
     *
     * @param tokens slice to validate
     * @throws IllegalArgumentException if the slice is not compatible with this session
     */
    private void requireCompatible(@NotNull final TokenSlice tokens) {
        if (!this.isCompatible(tokens)) {
            throw new IllegalArgumentException("token slice does not belong to this preprocessing run");
        }
    }

    /**
     * Reports whether a slice belongs to this session or a live compatible token buffer.
     *
     * @param tokens slice to inspect
     * @return {@code true} when ordinary callback copying may import the slice
     */
    private boolean isCompatible(@NotNull final TokenSlice tokens) {
        if (tokens.tokens() instanceof final RowInput input && input.owner() == this) {
            return true;
        }
        return tokens.tokens() instanceof final TokenBuffer buffer
                && buffer.vocabulary().registry() == this.config.vocabulary().registry()
                && this.sources.findUnit(buffer.unit().id()) == buffer.unit();
    }

    /**
     * Imports significant slice tokens into accounted session rows.
     *
     * @param tokens compatible input slice
     * @param name invocation name used for live-row diagnostics
     * @param anchor invocation call site
     * @return accounted imported rows
     */
    @NotNull
    private Rows importSlice(@NotNull final TokenSlice tokens,
            @NotNull final String name,
            @NotNull final Span anchor) {
        this.requireCompatible(tokens);
        final Rows result = new Rows();
        boolean completed = false;
        try {
            if (tokens.tokens() instanceof final RowInput input) {
                for (int index = tokens.from(); index < tokens.to(); index++) {
                    this.rowOperation(Span.of(
                            input.unitId(index), input.start(index), input.end(index)));
                    final int target = input.appendRow(result, index);
                    if (target == 0) {
                        result.auxiliary(target, result.auxiliary(target) & ~Rows.SPACE_BEFORE);
                    }
                    this.addLiveRows(1, name, anchor);
                }
            } else {
                final TokenBuffer buffer = (TokenBuffer) tokens.tokens();
                final int sequence = this.freshSequence();
                int previous = -1;
                int ordinal = 0;
                for (int index = tokens.from(); index < tokens.to(); index++) {
                    final Span location = buffer.unit().span(buffer.start(index), buffer.end(index));
                    this.rowOperation(location);
                    if (buffer.kind(index).isTrivia()) {
                        continue;
                    }
                    final boolean separated = previous >= 0
                            && (index > previous + 1
                            || (buffer.flags(previous) & TokenFlags.JOINT_WITH_NEXT) == 0);
                    final int auxiliary = (separated ? Rows.SPACE_BEFORE : 0)
                            | (this.inputUnits.contains(buffer.unit().id().index()) ? Rows.ALL_ARGUMENT : 0);
                    result.append(
                            buffer.kindId(index), buffer.flags(index) & RETAINED_FLAGS,
                            auxiliary, 0, 0,
                            buffer.unit().id().index(), buffer.start(index), buffer.end(index),
                            buffer.unit().id().index(), buffer.start(index), buffer.end(index),
                            sequence, ordinal++);
                    this.addLiveRows(1, name, anchor);
                    previous = index;
                }
            }
            completed = true;
            return result;
        } finally {
            if (!completed) {
                this.releaseLiveRows(result.size());
            }
        }
    }

    /**
     * Intersects two canonical hide sets.
     *
     * @param left first hide-set id
     * @param right second hide-set id
     * @return canonical intersection id
     */
    int intersectHideSets(final int left, final int right) {
        return this.hideSets.intersect(left, right);
    }

    /**
     * Counts one proportional row operation and polls every crossed threshold.
     *
     * @param anchor current public operation anchor
     * @throws NullPointerException if {@code anchor} is {@code null}
     */
    public void rowOperation(@NotNull final Span anchor) {
        Objects.requireNonNull(anchor, "anchor");
        if (this.rowOperations < Long.MAX_VALUE) {
            this.rowOperations++;
        }
        while (this.rowOperations >= this.nextPoll) {
            this.poll(anchor);
            if (this.nextPoll > Long.MAX_VALUE - POLL_INTERVAL) {
                this.nextPoll = Long.MAX_VALUE;
                return;
            }
            this.nextPoll += POLL_INTERVAL;
        }
    }

    /**
     * Accounts for additional retained working rows and enforces the live-row bound.
     *
     * @param count added row count
     * @param name current macro name
     * @param anchor current invocation anchor
     */
    public void addLiveRows(final int count, @NotNull final String name, @NotNull final Span anchor) {
        if (count <= 0) {
            return;
        }
        this.liveRows = this.liveRows > Long.MAX_VALUE - count ? Long.MAX_VALUE : this.liveRows + count;
        if (this.liveRows > this.config.limits().maxOutputTokens()) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.OUTPUT_LIMIT_EXCEEDED, anchor,
                    Arg.number("limit", this.config.limits().maxOutputTokens()),
                    Arg.text("unit", "tokens"));
            this.recordProof(proof);
            this.appendTerminalError(null, -1, anchor, name);
            this.stop(true);
            throw this.stopSignal;
        }
    }

    /**
     * Releases rows no longer retained by frames or invocation state.
     *
     * @param count released row count
     * @throws IllegalStateException if releasing the rows would make live-row accounting negative
     */
    public void releaseLiveRows(final int count) {
        this.liveRows -= count;
        if (this.liveRows < 0) {
            throw new IllegalStateException("token live-row accounting became negative");
        }
    }

    /**
     * Checks a synchronous substitution's completed final-row count before committing it.
     *
     * <p>Replacement processing can temporarily create paste operands and placemarkers. The check therefore observes
     * the completed top-level rows after placemarkers have been removed, without charging temporary work toward the
     * invocation limit.
     *
     * @param name macro name
     * @param anchor invocation anchor
     * @param outputSize current completed substitution size
     * @throws IllegalStateException if no active invocation owns the substitution
     */
    public void checkInvocationOutput(@NotNull final String name,
            @NotNull final Span anchor,
            final int outputSize) {
        final InvocationTask owner = this.producingInvocation;
        if (owner == null) {
            throw new IllegalStateException("substitution output has no active invocation owner");
        }
        this.checkInvocationLimit(owner, name, anchor, outputSize);
    }

    /**
     * Commits a completed substitution's final rows to its invocation output count.
     *
     * @param name macro name
     * @param anchor invocation anchor
     * @param outputSize completed substitution size
     * @throws IllegalStateException if no active invocation owns the substitution
     */
    public void commitInvocationOutput(@NotNull final String name,
            @NotNull final Span anchor,
            final int outputSize) {
        final InvocationTask owner = this.producingInvocation;
        if (owner == null) {
            throw new IllegalStateException("substitution output has no active invocation owner");
        }
        owner.produced += outputSize;
        this.checkInvocationLimit(owner, name, anchor, owner.produced);
    }

    /**
     * Reports the first failed paste in the active invocation.
     *
     * @param macro compiled macro
     * @param paste paste item
     * @param callSite invocation call site
     * @param left left spelling
     * @param right right spelling
     * @throws IllegalStateException if no active invocation owns the paste operation
     */
    void reportInvalidPaste(@NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item paste,
            @NotNull final Span callSite,
            @NotNull final String left,
            @NotNull final String right) {
        final InvocationTask owner = this.producingInvocation;
        if (owner == null) {
            throw new IllegalStateException("paste diagnostic has no active invocation owner");
        }
        if (owner.pasteReported) {
            return;
        }
        owner.pasteReported = true;
        final Message message = PreprocessCodes.INVALID_PASTE.template().bind(
                Arg.code("left", left), Arg.code("right", right));
        final DiagnosticBuilder builder = this.diagnostics.build(
                PreprocessCodes.INVALID_PASTE, callSite, message);
        final Span operator = macro.body().get(paste.bodyIndex()).spellingSpan();
        this.recordProof(builder.note(operator,
                "in definition of macro " + macro.definition().name()).emit());
    }

    /**
     * Reports a stringize callback that did not produce exactly one token.
     *
     * @param macro compiled macro
     * @param item stringize item
     */
    void reportStringizeFailure(@NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item) {
        final int operatorIndex = item.kind() == CompiledMacro.ItemKind.STRINGIZE_GROUP
                ? item.bodyIndex() - 1 : item.bodyIndex();
        final Span operator = macro.body().get(operatorIndex).spellingSpan();
        this.recordProof(this.diagnostics.error(
                PreprocessCodes.STRINGIZE_FAILED, operator,
                Arg.code("name", macro.definition().name())));
    }

    /**
     * Drives tasks until completion and handles recoverable invocation overflows by identity.
     */
    private void drive() {
        this.driveUntil(0);
    }

    /**
     * Drives tasks added above one retained stack size.
     *
     * <p>An overflow belonging to a callback below {@code stopAt} propagates back into that callback. An overflow owned
     * by a nested invocation is recovered inside the re-entrant scan.
     *
     * @param stopAt retained task count
     */
    private void driveUntil(final int stopAt) {
        while (this.tasks.size() > stopAt) {
            try {
                this.tasks.getLast().step();
            } catch (final RunSignal signal) {
                if (signal != this.overflowSignal) {
                    throw signal;
                }
                final InvocationTaskBase owner = Objects.requireNonNull(this.overflowOwner, "overflowOwner");
                if (owner.taskIndex < stopAt) {
                    throw signal;
                }
                this.recoverOverflow(stopAt);
            }
        }
    }

    /**
     * Removes overflowing invocations and emits one error token to each parent scan that also overflows.
     *
     * <p>Recovery emission can itself cross the enclosing invocation's limit. The loop therefore repeats through every
     * newly selected owner instead of allowing the private overflow signal to escape the driver.
     *
     * @param stopAt retained task count of the active driver
     */
    private void recoverOverflow(final int stopAt) {
        while (true) {
            final InvocationTaskBase owner = Objects.requireNonNull(this.overflowOwner, "overflowOwner");
            if (owner.taskIndex < stopAt) {
                throw this.overflowSignal;
            }
            this.overflowOwner = null;
            final Rows error = this.errorRow(owner.data, owner.name);
            this.truncateFrames(owner.frameCount);
            this.truncateTasks(owner.taskIndex);
            this.effectiveDepth = Math.max(1, this.effectiveDepth / 2);
            try {
                this.emit(owner.parent, error, 0);
                return;
            } catch (final RunSignal signal) {
                if (signal != this.overflowSignal) {
                    throw signal;
                }
            }
        }
    }

    /**
     * Charges one invocation step or stops before a refused charge.
     *
     * @param anchor invocation call site
     * @param consumed invocation spelling rows
     * @param name macro name
     * @param preservedSpelling complete invocation spelling captured before row compaction, or {@code null}
     * @param preservedText complete mixed-source invocation spelling, or {@code null}
     */
    private void chargeStep(@NotNull final Span anchor,
            @NotNull final Rows consumed,
            @NotNull final String name,
            @Nullable final Span preservedSpelling,
            @Nullable final String preservedText) {
        this.ensureRunning();
        this.poll(anchor);
        if (this.steps >= this.config.limits().maxSteps()) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.STEP_LIMIT_EXCEEDED, anchor,
                    Arg.number("limit", this.config.limits().maxSteps()));
            this.recordProof(proof);
            this.appendTerminalInvocationError(consumed, anchor, name, preservedSpelling, preservedText);
            this.stop(true);
            throw this.stopSignal;
        }
        if (this.budget != null) {
            try {
                this.budget.step();
            } catch (final BudgetExceededException failure) {
                this.recordProof(PreprocessReporting.budgetExhausted(this.diagnostics, failure, anchor));
                this.appendTerminalInvocationError(consumed, anchor, name, preservedSpelling, preservedText);
                this.stop(true);
                throw this.stopSignal;
            }
        }
        this.steps++;
    }

    /**
     * Polls cancellation and external budget state without charging a step.
     *
     * @param anchor current public operation anchor
     */
    private void poll(@NotNull final Span anchor) {
        this.cancellation.checkCancelled();
        if (this.budget != null) {
            try {
                this.budget.check();
            } catch (final BudgetExceededException failure) {
                this.recordProof(PreprocessReporting.budgetExhausted(this.diagnostics, failure, anchor));
                this.appendTerminalError(null, -1, anchor, "budget");
                this.stop(true);
                throw this.stopSignal;
            }
        }
    }

    /**
     * Counts one row toward an invocation's cumulative work output.
     *
     * @param owner invocation owner
     * @param name macro name
     * @param anchor invocation call site
     */
    private void countInvocationRow(@NotNull final InvocationTaskBase owner,
            @NotNull final String name,
            @NotNull final Span anchor) {
        owner.produced++;
        this.checkInvocationLimit(owner, name, anchor, owner.produced);
    }

    /**
     * Counts one row in an isolated argument pre-expansion without adding it to final invocation output.
     *
     * @param scan receiving pre-expansion scan
     * @throws IllegalStateException if the supplied scan does not own a declarative pre-expansion sink
     */
    private void countPreExpansionRow(@NotNull final ScanTask scan) {
        if (!scan.preExpansionSink || scan.owner == null) {
            throw new IllegalStateException("scan does not own a declarative pre-expansion sink");
        }
        scan.sinkProduced++;
        this.checkInvocationLimit(scan.owner, scan.owner.name, scan.owner.data.callSite, scan.sinkProduced);
    }

    /**
     * Applies the common overflow policy to one independently bounded invocation output stream.
     *
     * @param owner invocation owner
     * @param name macro name
     * @param anchor invocation call site
     * @param produced rows emitted into this stream
     */
    private void checkInvocationLimit(@NotNull final InvocationTaskBase owner,
            @NotNull final String name,
            @NotNull final Span anchor,
            final long produced) {
        if (produced <= this.config.limits().maxOutputPerInvocation()) {
            return;
        }
        if (!owner.overflowReported) {
            owner.overflowReported = true;
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.INVOCATION_OUTPUT_LIMIT_EXCEEDED, anchor,
                    Arg.code("name", name),
                    Arg.number("limit", this.config.limits().maxOutputPerInvocation()),
                    Arg.text("unit", "tokens"));
            this.recordProof(proof);
        }
        if (this.config.overflow() == OverflowAction.CONTINUE) {
            this.overflowOwner = owner;
            throw this.overflowSignal;
        }
        this.appendTerminalError(owner.data, name);
        this.stop(true);
        throw this.stopSignal;
    }

    /**
     * Performs one scanner output append with final, invocation, and live-row limits.
     *
     * @param scan receiving scan task
     * @param source source rows
     * @param index source row index
     */
    private void emit(@NotNull final ScanTask scan, @NotNull final Rows source, final int index) {
        final Span anchor = publicLocation(source, index);
        this.rowOperation(anchor);
        if (scan.sink == null) {
            if ((long) this.output.size() >= this.config.limits().maxOutputTokens()) {
                final ErrorReported proof = this.diagnostics.error(
                        PreprocessCodes.OUTPUT_LIMIT_EXCEEDED, anchor,
                        Arg.number("limit", this.config.limits().maxOutputTokens()),
                        Arg.text("unit", "tokens"));
                this.recordProof(proof);
                this.appendTerminalError(source, index, anchor, "output");
                this.stop(true);
                throw this.stopSignal;
            }
            final int outputIndex = this.output.append(source, index);
            this.attachPending(outputIndex);
            return;
        }
        final int target = scan.sink.appendFrom(source, index);
        this.addLiveRows(1, scan.owner == null ? "expansion" : scan.owner.name, anchor);
        if (scan.preExpansionSink) {
            this.countPreExpansionRow(scan);
        } else if (scan.owner != null) {
            this.countInvocationRow(scan.owner, scan.owner.name, scan.owner.data.callSite);
        }
        if (scan.pendingAuxiliary != 0 || scan.pendingFlags != 0) {
            scan.sink.auxiliary(target, scan.sink.auxiliary(target) | scan.pendingAuxiliary);
            scan.sink.flags(target, scan.sink.flags(target) | scan.pendingFlags);
            scan.pendingAuxiliary = 0;
            scan.pendingFlags = 0;
        }
    }

    /**
     * Attaches queued root diagnostics to one final-output row.
     *
     * @param owner final-output row index
     */
    private void attachPending(final int owner) {
        if (!this.pendingDiagnostics.isEmpty()) {
            this.output.attach(owner, this.pendingDiagnostics);
            this.pendingDiagnostics.clear();
        }
    }

    /**
     * Appends one error token directly to final output, bypassing exhausted output limits.
     *
     * @param source source rows, or {@code null}
     * @param index source row index, or {@code -1}
     * @param callSite public error location
     * @param name stable fallback spelling label
     */
    private void appendTerminalError(@Nullable final Rows source,
            final int index,
            @NotNull final Span callSite,
            @NotNull final String name) {
        final Rows error = this.errorRow(source, index, callSite, name);
        final int outputIndex = this.output.append(error, 0);
        this.attachPending(outputIndex);
    }

    /**
     * Appends an invocation-wide terminal error without mistaking its first retained row for the rejected row.
     *
     * @param consumed compact invocation spelling rows
     * @param callSite public error location
     * @param name stable fallback spelling label
     * @param preservedSpelling complete invocation spelling captured before row compaction, or {@code null}
     * @param preservedText complete mixed-source invocation spelling, or {@code null}
     */
    private void appendTerminalInvocationError(@NotNull final Rows consumed,
            @NotNull final Span callSite,
            @NotNull final String name,
            @Nullable final Span preservedSpelling,
            @Nullable final String preservedText) {
        final Rows error = this.errorRow(consumed, 0, callSite, name, preservedSpelling, preservedText);
        final int outputIndex = this.output.append(error, 0);
        this.attachPending(outputIndex);
    }

    /**
     * Creates one error row from compact invocation state without losing its full consumed spelling.
     *
     * @param data collected invocation state
     * @param fallback stable fallback spelling label
     * @return one-row error-token store
     */
    @NotNull
    private Rows errorRow(@NotNull final InvocationData data, @NotNull final String fallback) {
        return this.errorRow(
                data.consumed, 0, data.callSite, fallback, data.errorSpelling, data.errorText);
    }

    /**
     * Appends one compact invocation error directly to final output.
     *
     * @param data collected invocation state
     * @param name stable fallback spelling label
     */
    private void appendTerminalError(@NotNull final InvocationData data, @NotNull final String name) {
        final Rows error = this.errorRow(data, name);
        final int outputIndex = this.output.append(error, 0);
        this.attachPending(outputIndex);
    }

    /**
     * Creates one uncompact invocation error row using its complete consumed spelling.
     *
     * @param consumed complete invocation rows
     * @param callSite public error location
     * @param fallback stable fallback spelling label
     * @return one-row error-token store
     */
    @NotNull
    private Rows errorRowInvocation(@NotNull final Rows consumed,
            @NotNull final Span callSite,
            @NotNull final String fallback) {
        final Span spelling = this.contiguousSpelling(consumed);
        final String text = spelling == null ? this.rowsText(consumed) : null;
        return this.errorRow(consumed, 0, callSite, fallback, spelling, text);
    }

    /**
     * Creates one invocation or overflow error row.
     *
     * @param source invocation rows or offending row store, or {@code null}
     * @param index first source row when non-negative
     * @param callSite public error location
     * @param fallback fallback spelling when no source rows are available
     * @return one-row error-token store
     */
    @NotNull
    private Rows errorRow(@Nullable final Rows source,
            final int index,
            @NotNull final Span callSite,
            @NotNull final String fallback) {
        return this.errorRow(source, index, callSite, fallback, null, null);
    }

    /**
     * Creates one error row with an optional spelling captured before invocation compaction.
     *
     * @param source invocation rows or offending row store, or {@code null}
     * @param index first source row when non-negative
     * @param callSite public error location
     * @param fallback fallback spelling when no source rows are available
     * @param preservedSpelling complete ordered invocation spelling, or {@code null}
     * @param preservedText complete mixed-source invocation spelling, or {@code null}
     * @return one-row error-token store
     */
    @NotNull
    private Rows errorRow(@Nullable final Rows source,
            final int index,
            @NotNull final Span callSite,
            @NotNull final String fallback,
            @Nullable final Span preservedSpelling,
            @Nullable final String preservedText) {
        final int tokenFlags = source != null && index >= 0 ? source.flags(index) : 0;
        final int sourceAuxiliary = source != null && index >= 0 ? source.auxiliary(index) : 0;
        int auxiliary = sourceAuxiliary & Rows.SPACE_BEFORE;
        final int spellingUnit;
        final int spellingStart;
        final int spellingEnd;
        if (preservedSpelling != null) {
            spellingUnit = preservedSpelling.unit().index();
            spellingStart = preservedSpelling.start();
            spellingEnd = preservedSpelling.end();
        } else if (preservedText != null) {
            final Span spelling = this.appendScratch(preservedText, callSite);
            spellingUnit = spelling.unit().index();
            spellingStart = spelling.start();
            spellingEnd = spelling.end();
        } else if (source != null && index >= 0) {
            spellingUnit = source.spellingUnit(index);
            spellingStart = source.spellingStart(index);
            spellingEnd = source.spellingEnd(index);
        } else if (this.inputUnits.contains(callSite.unit().index())
                && callSite.end() <= Objects.requireNonNull(
                        this.sources.findUnit(callSite.unit()), "input unit").length()) {
            spellingUnit = callSite.unit().index();
            spellingStart = callSite.start();
            spellingEnd = callSite.end();
        } else {
            final String text = source == null ? fallback : this.rowsText(source);
            final Span spelling = this.appendScratch(text, callSite);
            spellingUnit = spelling.unit().index();
            spellingStart = spelling.start();
            spellingEnd = spelling.end();
        }
        if (this.inputUnits.contains(spellingUnit)) {
            auxiliary |= Rows.ALL_ARGUMENT;
        }
        final Rows result = new Rows(1);
        result.append(
                this.config.vocabulary().errorToken().id(), tokenFlags, auxiliary, 0,
                source != null && index >= 0 ? source.depth(index) : 0,
                callSite.unit().index(), callSite.start(), callSite.end(),
                spellingUnit, spellingStart, spellingEnd, -1, -1);
        return result;
    }

    /**
     * Returns a source spelling span when every row is ordered in one source sequence.
     *
     * @param rows complete invocation rows
     * @return complete spelling span, or {@code null} for mixed, reordered, or independently sourced rows
     */
    @Nullable
    private Span contiguousSpelling(@NotNull final Rows rows) {
        if (rows.size() == 0 || rows.spellingUnit(0) < 0 || rows.sourceSequence(0) < 0
                || rows.locationUnit(0) != rows.spellingUnit(0)
                || rows.locationStart(0) != rows.spellingStart(0)
                || rows.locationEnd(0) != rows.spellingEnd(0)) {
            return null;
        }
        final int unit = rows.spellingUnit(0);
        final int sequence = rows.sourceSequence(0);
        int previousSourceIndex = rows.sourceIndex(0);
        final int start = rows.spellingStart(0);
        int end = rows.spellingEnd(0);
        for (int index = 1; index < rows.size(); index++) {
            if (rows.spellingUnit(index) != unit
                    || rows.locationUnit(index) != rows.spellingUnit(index)
                    || rows.locationStart(index) != rows.spellingStart(index)
                    || rows.locationEnd(index) != rows.spellingEnd(index)
                    || rows.sourceSequence(index) != sequence
                    || rows.sourceIndex(index) != previousSourceIndex + 1
                    || rows.spellingStart(index) < end) {
                return null;
            }
            previousSourceIndex = rows.sourceIndex(index);
            end = rows.spellingEnd(index);
        }
        return Span.of(unit, start, end);
    }

    /**
     * Materializes row spellings with their stored separation bits.
     *
     * @param rows row store
     * @return joined spelling
     */
    @NotNull
    private String rowsText(@NotNull final Rows rows) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < rows.size(); index++) {
            this.rowOperation(publicLocation(rows, index));
            if (index > 0 && (rows.auxiliary(index) & Rows.SPACE_BEFORE) != 0) {
                result.append(' ');
            }
            result.append(this.text(rows, index));
        }
        return result.toString();
    }

    /**
     * Reads one row's authoritative spelling before or after scratch sealing.
     *
     * @param rows row store
     * @param index row index
     * @return exact spelling text
     * @throws IllegalStateException if the spelling source unit is no longer live
     */
    @NotNull
    String text(@NotNull final Rows rows, final int index) {
        final int unitId = rows.spellingUnit(index);
        final Span span = Span.of(unitId, rows.spellingStart(index), rows.spellingEnd(index));
        if (this.scratch != null && this.scratch.unit().index() == unitId) {
            return this.scratch.text(span);
        }
        final SourceUnit unit = this.sources.findUnit(span.unit());
        if (unit == null) {
            throw new IllegalStateException("row spelling unit is not live: " + span.unit());
        }
        return unit.text().slice(span.start(), span.end());
    }

    /**
     * Appends text to the lazily created scratch unit and converts source limits to a stop.
     *
     * @param text spelling text
     * @param cause live public cause
     * @return pending scratch span
     */
    @NotNull
    Span appendScratch(@NotNull final String text, @NotNull final Span cause) {
        try {
            if (this.scratch == null) {
                this.scratch = this.sources.openScratch("<scratch of " + this.root.name() + '>', this.root.span());
                this.output.setScratchSpellingUnit(this.scratch.unit().index());
            }
            return this.scratch.append(text);
        } catch (final SourceLimitException failure) {
            this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
            this.stop(false);
            throw this.stopSignal;
        }
    }

    /**
     * Closes an open reduced-detail group and converts source-limit failure into a run diagnostic.
     *
     * @param terminal whether the task driver has already stopped
     */
    private void closeOutputGroup(final boolean terminal) {
        try {
            this.output.closeGroup();
        } catch (final SourceLimitException failure) {
            this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
            this.stop(false);
            if (!terminal) {
                throw this.stopSignal;
            }
        }
    }

    /**
     * Seals a created scratch buffer and records a source limit if sealing fails.
     */
    private void sealScratch() {
        if (this.scratch == null || this.scratch.isSealed()) {
            return;
        }
        try {
            this.scratch.seal();
        } catch (final SourceLimitException failure) {
            this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
            this.pendingDiagnostics.addAll(
                    this.output.discardFromFirstSpellingUnit(this.scratch.unit().index()));
            this.stopped = true;
        }
    }

    /**
     * Emits rows produced by one successful invocation into a full-detail expansion unit.
     *
     * @param task invocation task
     * @param rows substituted or emitted rows
     * @param emittedOrigins procedural emitter origins parallel to {@code rows}, or {@code null}
     * @throws IllegalStateException if procedural output metadata is inconsistent with the emitted rows
     */
    private void finishInvocation(@NotNull final InvocationTaskBase task,
            @NotNull final Rows rows,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        if (emittedOrigins != null && emittedOrigins.size() != rows.size()) {
            throw new IllegalStateException("procedural output metadata does not match emitted rows");
        }
        final int nameAuxiliary = task.data.consumed.auxiliary(0);
        final int nameFlags = task.data.consumed.flags(0);
        for (int index = 0; index < rows.size(); index++) {
            this.rowOperation(task.data.callSite);
            rows.hideSet(index, this.hideSets.union(rows.hideSet(index), task.invocationHideSet));
            rows.depth(index, task.unitDepth);
        }
        if (rows.size() == 0) {
            task.parent.pendingAuxiliary |= nameAuxiliary & Rows.SPACE_BEFORE;
            task.parent.pendingFlags |= nameFlags & PREFIX_FLAGS;
            return;
        }
        rows.auxiliary(0,
                (rows.auxiliary(0) & ~Rows.SPACE_BEFORE) | (nameAuxiliary & Rows.SPACE_BEFORE));
        rows.flags(0, (rows.flags(0) & ~PREFIX_FLAGS) | (nameFlags & PREFIX_FLAGS));
        if (this.config.detail() != ProvenanceDetail.FULL) {
            for (int index = 0; index < rows.size(); index++) {
                if ((rows.auxiliary(index) & Rows.ROLE_DEFINITION) != 0) {
                    rows.location(index, task.data.callbackNameSpan.unit().index(),
                            task.data.callbackNameSpan.start(), task.data.callbackNameSpan.end());
                }
            }
            return;
        }
        try {
            final MacroDefinition definition;
            final ExpansionKind kind;
            final Span definitionSpan;
            if (task instanceof final InvocationTask declarative) {
                definition = declarative.macro.definition();
                kind = declarative.macro.kind() == CompiledMacro.Kind.OBJECT_MACRO
                        ? ExpansionKind.OBJECT_MACRO : ExpansionKind.FUNCTION_MACRO;
                definitionSpan = declarative.macro.definitionSpan();
            } else {
                final ProceduralInvocationTask procedural = (ProceduralInvocationTask) task;
                definition = procedural.macro;
                kind = procedural.macro instanceof final EngineMacro engineMacro
                        ? engineMacro.expansionKind()
                        : ExpansionKind.PROCEDURAL_MACRO;
                definitionSpan = usableSpan(definition.definition());
            }
            final ExpansionBuilder builder = this.sources
                    .beginExpansion(task.data.callSite, task.name, kind)
                    .layout(ExpansionLayout.VIRTUAL)
                    .detail(ProvenanceDetail.FULL)
                    .hygiene(definition.hygiene());
            if (definitionSpan != null) {
                builder.definition(definitionSpan);
            }
            final int[] starts = new int[rows.size()];
            final int[] ends = new int[rows.size()];
            for (int index = 0; index < rows.size(); index++) {
                this.rowOperation(task.data.callSite);
                final boolean contiguous = index > 0
                        && contiguous(rows, index - 1, index, emittedOrigins);
                if (contiguous) {
                    final int gap = originStart(rows, index, emittedOrigins)
                            - originEnd(rows, index - 1, emittedOrigins);
                    starts[index] = builder.length() + gap;
                    appendContiguous(builder, rows, index - 1, index, emittedOrigins);
                    ends[index] = builder.length();
                } else {
                    if (index > 0) {
                        builder.appendSynthesized(" ");
                    }
                    starts[index] = builder.length();
                    appendOwn(builder, rows, index, emittedOrigins);
                    ends[index] = builder.length();
                }
            }
            final SourceUnit unit = builder.finish();
            final int sequence = this.freshSequence();
            for (int index = 0; index < rows.size(); index++) {
                rows.location(index, unit.id().index(), starts[index], ends[index]);
                rows.source(index, sequence, index);
                rows.auxiliary(index, rows.auxiliary(index)
                        & ~(Rows.ROLE_DEFINITION | Rows.ROLE_SPELLED | Rows.ANCHORED));
            }
        } catch (final SourceLimitException failure) {
            this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
            this.stop(false);
            throw this.stopSignal;
        }
    }

    /**
     * Reports whether adjacent rows can copy one origin range including their gap.
     *
     * @param rows containing rows
     * @param left left row index
     * @param right right row index
     * @param emittedOrigins procedural origins, or {@code null}
     * @return {@code true} when source identity, ordinal, role, and resolution are contiguous
     */
    private static boolean contiguous(@NotNull final Rows rows,
            final int left,
            final int right,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        final int roleMask = Rows.ROLE_DEFINITION | Rows.ROLE_SPELLED;
        return rows.sourceSequence(left) >= 0
                && rows.sourceSequence(left) == rows.sourceSequence(right)
                && rows.sourceIndex(right) == rows.sourceIndex(left) + 1
                && (rows.auxiliary(left) & roleMask) == (rows.auxiliary(right) & roleMask)
                && !isSpelled(rows, left, emittedOrigins)
                && role(rows, left, emittedOrigins) == role(rows, right, emittedOrigins)
                && Objects.equals(resolvedAt(left, emittedOrigins), resolvedAt(right, emittedOrigins))
                && originUnit(rows, left, emittedOrigins) == originUnit(rows, right, emittedOrigins)
                && originEnd(rows, left, emittedOrigins) <= originStart(rows, right, emittedOrigins);
    }

    /**
     * Appends a contiguous origin suffix that includes the gap before {@code right}.
     *
     * @param builder expansion builder
     * @param rows containing rows
     * @param left previous row index
     * @param right current row index
     * @param emittedOrigins procedural origins, or {@code null}
     */
    private static void appendContiguous(@NotNull final ExpansionBuilder builder,
            @NotNull final Rows rows,
            final int left,
            final int right,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        final Span span = Span.of(
                originUnit(rows, right, emittedOrigins),
                originEnd(rows, left, emittedOrigins),
                originEnd(rows, right, emittedOrigins));
        appendCopied(builder, span, role(rows, right, emittedOrigins), resolvedAt(right, emittedOrigins));
    }

    /**
     * Appends one row's complete own origin.
     *
     * @param builder expansion builder
     * @param rows containing rows
     * @param index row index
     * @param emittedOrigins procedural origins, or {@code null}
     */
    private static void appendOwn(@NotNull final ExpansionBuilder builder,
            @NotNull final Rows rows,
            final int index,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        final Span span = Span.of(
                originUnit(rows, index, emittedOrigins),
                originStart(rows, index, emittedOrigins),
                originEnd(rows, index, emittedOrigins));
        if (isSpelled(rows, index, emittedOrigins)) {
            builder.appendSpelled(span);
        } else {
            appendCopied(builder, span, role(rows, index, emittedOrigins), resolvedAt(index, emittedOrigins));
        }
    }

    /**
     * Appends a copy with an optional hygiene-resolution override.
     *
     * @param builder expansion builder
     * @param span copied origin
     * @param role copied role
     * @param resolvedAt optional resolution override
     */
    private static void appendCopied(@NotNull final ExpansionBuilder builder,
            @NotNull final Span span,
            @NotNull final SegmentRole role,
            @Nullable final Span resolvedAt) {
        if (resolvedAt == null) {
            builder.appendCopied(span, role);
        } else {
            builder.appendCopied(span, role, resolvedAt);
        }
    }

    /**
     * Returns one row's expansion-builder role.
     *
     * @param rows containing rows
     * @param index row index
     * @param emittedOrigins procedural origins, or {@code null}
     * @return definition or argument role
     */
    @NotNull
    private static SegmentRole role(@NotNull final Rows rows,
            final int index,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        if (emittedOrigins != null) {
            return emittedOrigins.get(index).role();
        }
        return (rows.auxiliary(index) & Rows.ROLE_DEFINITION) != 0
                ? SegmentRole.DEFINITION : SegmentRole.ARGUMENT;
    }

    /**
     * Reports whether one row is appended through its stored spelling.
     *
     * @param rows containing rows
     * @param index row index
     * @param emittedOrigins procedural origins, or {@code null}
     * @return whether the row is spelled
     */
    private static boolean isSpelled(@NotNull final Rows rows,
            final int index,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        return emittedOrigins == null
                ? (rows.auxiliary(index) & Rows.ROLE_SPELLED) != 0
                : emittedOrigins.get(index).spelled();
    }

    /**
     * Returns one optional procedural resolution override.
     *
     * @param index row index
     * @param emittedOrigins procedural origins, or {@code null}
     * @return override span, or {@code null}
     */
    @Nullable
    private static Span resolvedAt(final int index,
            @Nullable final List<EmittedOrigin> emittedOrigins) {
        return emittedOrigins == null ? null : emittedOrigins.get(index).resolvedAt();
    }

    /**
     * Returns the source unit containing one row's effective origin.
     *
     * @param rows containing rows
     * @param index row index
     * @param origins procedural origins, or {@code null}
     * @return effective origin unit id
     */
    private static int originUnit(@NotNull final Rows rows,
            final int index,
            @Nullable final List<EmittedOrigin> origins) {
        return (origins != null && !origins.get(index).spelled())
                || (origins == null
                && (rows.auxiliary(index) & (Rows.ROLE_DEFINITION | Rows.ROLE_SPELLED)) == 0)
                ? rows.locationUnit(index) : rows.spellingUnit(index);
    }

    /**
     * Returns the inclusive start of one row's effective origin.
     *
     * @param rows containing rows
     * @param index row index
     * @param origins procedural origins, or {@code null}
     * @return inclusive effective origin offset
     */
    private static int originStart(@NotNull final Rows rows,
            final int index,
            @Nullable final List<EmittedOrigin> origins) {
        return (origins != null && !origins.get(index).spelled())
                || (origins == null
                && (rows.auxiliary(index) & (Rows.ROLE_DEFINITION | Rows.ROLE_SPELLED)) == 0)
                ? rows.locationStart(index) : rows.spellingStart(index);
    }

    /**
     * Returns the exclusive end of one row's effective origin.
     *
     * @param rows containing rows
     * @param index row index
     * @param origins procedural origins, or {@code null}
     * @return exclusive effective origin offset
     */
    private static int originEnd(@NotNull final Rows rows,
            final int index,
            @Nullable final List<EmittedOrigin> origins) {
        return (origins != null && !origins.get(index).spelled())
                || (origins == null
                && (rows.auxiliary(index) & (Rows.ROLE_DEFINITION | Rows.ROLE_SPELLED)) == 0)
                ? rows.locationEnd(index) : rows.spellingEnd(index);
    }

    /**
     * Returns a callback definition span only when it is usable in this source map.
     *
     * @param span candidate definition span
     * @return usable span, or {@code null}
     */
    @Nullable
    private Span usableSpan(@Nullable final Span span) {
        if (span == null) {
            return null;
        }
        final SourceUnit unit = this.sources.findUnit(span.unit());
        return unit != null && span.end() <= unit.length() ? span : null;
    }

    /**
     * Verifies the active handler and exact directive-line identity.
     *
     * @param state callback state
     * @param line supplied directive line
     * @return active handler call
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not the handled line
     * @throws IllegalStateException if the callback is not a directive handler
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private DirectiveCall requireDirectiveCall(@NotNull final CallbackState state,
            @NotNull final DirectiveLine line) {
        this.requireCallback(state);
        Objects.requireNonNull(line, "line");
        if (state.kind != CallbackKind.DIRECTIVE || state.directive == null) {
            throw new IllegalStateException("include services are available only from directive handlers");
        }
        if (state.directive.line() != line) {
            throw new IllegalArgumentException("include line is not the directive currently handled");
        }
        final DirectiveCall call = this.directiveCall;
        if (call == null || call.owner != state.owner) {
            throw new IllegalStateException("directive handler call is not active");
        }
        return call;
    }

    /**
     * Loads and registers one resolved include after depth validation.
     *
     * @param call active handler call
     * @param line include directive
     * @param requestText exact request spelling
     * @param id canonical target
     * @param structural whether the child receives an isolated environment
     * @return an entry or reported failure
     */
    @NotNull
    private TextualInclude loadInclude(@NotNull final DirectiveCall call,
            @NotNull final DirectiveLine line,
            @NotNull final String requestText,
            @NotNull final ResourceId id,
            final boolean structural) {
        final int includeDepth = this.inputUnitCount() - 1;
        if (includeDepth + 1 > this.config.limits().maxIncludeDepth()) {
            final ErrorReported proof = PreprocessReporting.depthExceeded(
                    this.diagnostics, line.line(), this.config.limits().maxIncludeDepth(),
                    this.includeChain(0));
            this.recordProof(proof);
            this.addInclude(line, requestText, id, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(IncludeFailure.DEPTH_EXCEEDED, proof);
        }
        final LoadResult load = this.includes.snapshot().load(id, this.cancellation);
        if (load instanceof final LoadResult.Failed failed) {
            final ErrorReported proof = SourceReports.loadFailed(
                    this.diagnostics, failed.problem(), line.line());
            this.recordProof(proof);
            this.addInclude(line, requestText, id, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(IncludeFailure.LOAD_FAILED, proof);
        }
        final LoadResult.Loaded loaded = (LoadResult.Loaded) load;
        this.recordProof(SourceReports.loaded(this.diagnostics, loaded, line.line()));
        final SourceUnit unit;
        try {
            unit = this.sources.addIncluded(line.line(), loaded.text(), id);
        } catch (final SourceLimitException failure) {
            final ErrorReported proof = SourceReports.limitExceeded(this.diagnostics, failure);
            this.recordProof(proof);
            this.addInclude(line, requestText, id, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(IncludeFailure.SOURCE_LIMIT, proof);
        }
        this.addInclude(line, requestText, id, unit.id(), IncludeEdgeKind.ENTERED);
        call.enterables.add(new Enterable(unit, structural, new IncludeLink(line.line(), id)));
        return new TextualInclude.Enter(unit);
    }

    /**
     * Appends a painted copy of one structural cache entry to the handler's pending rows.
     *
     * @param call active handler call
     * @param cached cached final rows
     * @param line include directive used for limits
     */
    private void appendCached(@NotNull final DirectiveCall call,
            @NotNull final Rows cached,
            @NotNull final DirectiveLine line) {
        for (int index = 0; index < cached.size(); index++) {
            call.pending.appendFrom(cached, index);
            this.addLiveRows(1, line.name(), line.line());
        }
        this.paintDirectiveRows(call.pending);
    }

    /**
     * Enters one unit authorized by the active handler outcome.
     *
     * @param enterable authorized unit metadata
     * @param collecting whether entry occurred while collecting macro arguments
     */
    private void enterIncluded(@NotNull final Enterable enterable, final boolean collecting) {
        final TokenBuffer tokens = Tokenizer.tokenize(
                enterable.unit, this.config.vocabulary(), this.config.lexer(),
                this.config.lexOptions().withCancellation(this.cancellation));
        final SessionScope.EnvironmentState saved = enterable.structural
                ? this.scope.enterIsolated() : null;
        boolean conditionalEntered = false;
        try {
            if (this.conditionals != null) {
                this.conditionals.enterUnit(enterable.unit);
                conditionalEntered = true;
            }
            final UnitFrame frame = new UnitFrame(
                    enterable.unit, tokens, enterable.enteredBy, enterable.structural,
                    saved, this.output.size(), collecting);
            this.frames.add(frame);
        } catch (final RuntimeException failure) {
            if (conditionalEntered) {
                Objects.requireNonNull(this.conditionals, "conditionals").exitUnit();
            }
            if (saved != null) {
                this.scope.restoreIsolated(saved);
            }
            throw failure;
        }
        this.inputUnits.add(enterable.unit.id().index());
        if (!enterable.structural && this.includes.options().onceByDefault()) {
            this.includes.markOnce(enterable.unit.resource());
        }
    }

    /**
     * Returns a guard tracker enabled only for textual include units with configured conditionals.
     *
     * @param structural whether the frame uses structural semantics
     * @return a per-unit tracker
     */
    @NotNull
    private GuardTracker newGuardTracker(final boolean structural) {
        final boolean enabled = !structural
                && this.conditionals != null
                && this.includes.options().mode() == IncludeMode.TEXTUAL
                && this.includes.options().detectGuards();
        return new GuardTracker(enabled);
    }

    /**
     * Counts active input-unit frames.
     *
     * @return root plus entered units still on the frame stack
     */
    private int inputUnitCount() {
        int count = 0;
        for (final InputFrame frame : this.frames) {
            if (frame instanceof UnitFrame) {
                count++;
            }
        }
        return count;
    }

    /**
     * Finds a canonical resource on the active input stack.
     *
     * @param resource target identity
     * @return its outermost frame-list index, or {@code -1}
     */
    private int activeResourceIndex(@NotNull final ResourceId resource) {
        for (int index = 0; index < this.frames.size(); index++) {
            final InputFrame frame = this.frames.get(index);
            if (frame instanceof final UnitFrame unit && resource.equals(unit.unit.resource())) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Builds an include-link chain from one frame-list index through the current unit.
     *
     * @param first first frame-list index to inspect
     * @return links in outermost-to-innermost order
     */
    @NotNull
    private List<IncludeLink> includeChain(final int first) {
        final ArrayList<IncludeLink> chain = new ArrayList<>();
        for (int index = Math.max(0, first); index < this.frames.size(); index++) {
            final InputFrame frame = this.frames.get(index);
            if (frame instanceof final UnitFrame unit && unit.enteredBy != null) {
                chain.add(unit.enteredBy);
            }
        }
        return List.copyOf(chain);
    }

    /**
     * Records one include edge in processing order.
     *
     * @param line include directive
     * @param requestText exact request
     * @param target canonical target, or {@code null}
     * @param unit entered or cached unit, or {@code null}
     * @param kind observed edge kind
     */
    private void addInclude(@NotNull final DirectiveLine line,
            @NotNull final String requestText,
            @Nullable final ResourceId target,
            @Nullable final SourceId unit,
            @NotNull final IncludeEdgeKind kind) {
        this.report.addInclude(new IncludeEdge(line.line(), requestText, target, unit, kind));
    }

    /**
     * Returns one row's public live location.
     *
     * @param rows containing rows
     * @param index row index
     * @return live public span
     */
    @NotNull
    private Span publicLocation(@NotNull final Rows rows, final int index) {
        final Span groupAnchor = this.output.groupAnchor();
        return groupAnchor == null ? rowLocation(rows, index) : groupAnchor;
    }

    /**
     * Returns one row's stored location without output-provenance anchoring.
     *
     * @param rows containing rows
     * @param index row index
     * @return stored location span
     */
    @NotNull
    private static Span rowLocation(@NotNull final Rows rows, final int index) {
        return Span.of(rows.locationUnit(index), rows.locationStart(index), rows.locationEnd(index));
    }

    /**
     * Completes one normally exhausted input unit.
     *
     * @param unit exhausted input frame
     */
    private void finishUnit(@NotNull final UnitFrame unit) {
        unit.finish();
        unit.commitRemaps();
        if (this.conditionals != null) {
            this.conditionals.exitUnit();
        }
        final ResourceId resource = unit.unit.resource();
        if (resource != null && !unit.structural) {
            final String guard = unit.guard.finish();
            if (guard != null) {
                this.includes.guard(resource, guard);
            }
        }
        try {
            if (resource != null && unit.structural && !unit.enteredWhileCollecting) {
                this.includes.cache(resource, unit.unit, this.output.rows(), unit.outputStart);
            }
        } finally {
            unit.restoreEnvironment();
        }
    }

    /**
     * Processes one active directive line before ordinary token scanning resumes.
     *
     * @param unit current input unit
     * @param recognized recognized logical line
     * @param collector active invocation collector, or {@code null}
     * @param scan scan that encountered the line
     */
    private void processDirective(@NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized,
            @Nullable final Collector collector,
            @NotNull final ScanTask scan) {
        this.consumeDirectiveLine(unit, recognized, true);
        final DirectiveLine line = recognized.line();
        if (line == null) {
            return;
        }
        if (collector != null && this.config.argumentDirectivePolicy() == ArgumentDirectivePolicy.REJECT) {
            this.report.addDirective(new DirectiveOccurrence(
                    line.name(), line.line(), line.nameSpan(), false));
            if (!collector.rejected) {
                final Message message = PreprocessCodes.DIRECTIVE_IN_MACRO_ARGUMENTS.template().bind(
                        Arg.code("name", line.name()));
                final ErrorReported proof = this.diagnostics.build(
                                PreprocessCodes.DIRECTIVE_IN_MACRO_ARGUMENTS, line.nameSpan(), message)
                        .secondary(collector.nameSpan, "in the arguments of this invocation")
                        .emit();
                this.recordProof(proof);
                collector.rejected = true;
            }
            return;
        }

        final ConditionalDirective conditional = this.conditionals == null
                ? null : this.conditionals.classify(line.name());
        if (conditional != null) {
            this.chargeDirectiveStep(line);
            final boolean executed;
            final int depthBefore = this.conditionals.depth();
            this.conditionalUnit = unit;
            this.conditionalDirective = recognized;
            this.conditionalScan = scan;
            try {
                executed = this.conditionals.apply(
                        conditional, line, recognized.resume(), this.conditionalHost);
            } finally {
                this.conditionalUnit = null;
                this.conditionalDirective = null;
                this.conditionalScan = null;
            }
            unit.guard.conditional(
                    conditional, line, depthBefore, this.conditionals.depth(),
                    this.guardCandidate(unit, recognized, conditional));
            this.report.addDirective(new DirectiveOccurrence(
                    line.name(), line.line(), line.nameSpan(), executed));
            return;
        }

        final Directive<? super de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext> handler =
                this.config.directives().get(line.name());
        if (handler != null) {
            this.chargeDirectiveStep(line);
            unit.guard.significant();
            this.report.addDirective(new DirectiveOccurrence(
                    line.name(), line.line(), line.nameSpan(), true));
            final DirectiveInvocation invocation = this.invokeDirective(handler, unit, recognized, scan);
            this.applyDirectiveOutcome(unit, recognized, invocation, collector != null);
            return;
        }

        this.chargeDirectiveStep(line);
        unit.guard.significant();
        this.report.addDirective(new DirectiveOccurrence(
                line.name(), line.line(), line.nameSpan(), false));
        this.recordProof(DirectiveReporting.unknownDirective(
                this.diagnostics, this.config.unknownDirectivePolicy(), line));
        if (this.config.unknownDirectivePolicy() == UnknownDirectivePolicy.PASS_THROUGH) {
            final Rows rows = this.copyDirectiveSpan(unit, recognized, line.line());
            this.pushDirectiveRows(rows);
        }
    }

    /**
     * Consumes a recognized line and either emits or drops its lexer diagnostics.
     *
     * @param unit current unit frame
     * @param recognized recognized line
     * @param emitDiagnostics whether diagnostics belong to active input
     */
    private void consumeDirectiveLine(@NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized,
            final boolean emitDiagnostics) {
        final int introducerRaw = unit.significant[recognized.firstOrdinal()];
        if (emitDiagnostics) {
            unit.queueDiagnosticsThrough(introducerRaw - 1);
        } else {
            unit.dropDiagnosticsThrough(introducerRaw - 1);
        }
        int raw = introducerRaw;
        final int lineEnd = recognized.lineEnd();
        while (raw < unit.tokens.size() - 1 && unit.tokens.start(raw) < lineEnd) {
            if (emitDiagnostics) {
                this.recordProof(this.diagnostics.emitAll(unit.tokens.diagnostics(raw)));
            }
            raw++;
        }
        unit.nextDiagnosticToken = Math.max(unit.nextDiagnosticToken, raw);
        unit.cursor = recognized.lastOrdinal() + 1;
        this.output.extendGroup(unit.unit, lineEnd);
        this.rowOperation(unit.unit.span(lineEnd, lineEnd));
    }

    /**
     * Skips ordinary input and applies conditional structure while the current region is inactive.
     *
     * @param unit current input unit
     * @param scan scan that encountered the inactive region
     */
    private void skipInactive(@NotNull final UnitFrame unit,
            @NotNull final ScanTask scan) {
        final ConditionalStack stack = Objects.requireNonNull(this.conditionals, "conditionals");
        while (unit.remaining() > 0 && !stack.isActive()) {
            final DirectiveLines.Recognized recognized = unit.recognizeCurrent();
            if (recognized != null && recognized.line() != null) {
                final DirectiveLine line = recognized.line();
                final ConditionalDirective kind = stack.classify(line.name());
                if (kind != null) {
                    this.consumeDirectiveLine(unit, recognized, false);
                    final int depthBefore = stack.depth();
                    final boolean executed;
                    this.conditionalUnit = unit;
                    this.conditionalDirective = recognized;
                    this.conditionalScan = scan;
                    try {
                        executed = stack.apply(kind, line, recognized.resume(), this.conditionalHost);
                    } finally {
                        this.conditionalUnit = null;
                        this.conditionalDirective = null;
                        this.conditionalScan = null;
                    }
                    unit.guard.conditional(
                            kind, line, depthBefore, stack.depth(),
                            this.guardCandidate(unit, recognized, kind));
                    this.report.addDirective(new DirectiveOccurrence(
                            line.name(), line.line(), line.nameSpan(), executed));
                    continue;
                }
            }
            final int raw = unit.significant[unit.cursor];
            unit.cursor++;
            final int through = unit.cursor < unit.significant.length
                    ? unit.significant[unit.cursor] - 1 : unit.tokens.size() - 1;
            unit.dropDiagnosticsThrough(Math.max(raw, through));
            this.rowOperation(unit.unit.span(unit.tokens.start(raw), unit.tokens.end(raw)));
        }
    }

    /**
     * Classifies a raw token conditional as a conventional include-guard opener.
     *
     * @param unit input unit frame
     * @param recognized recognized directive line
     * @param kind conditional form
     * @return exact candidate macro name, or {@code null}
     */
    @Nullable
    private String guardCandidate(@NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized,
            @NotNull final ConditionalDirective kind) {
        final int first = recognized.firstArgumentOrdinal();
        final int count = recognized.lastOrdinal() - first + 1;
        if (kind == ConditionalDirective.IFNDEF && count == 1) {
            final int raw = unit.significant[first];
            return this.config.identifiers().contains(unit.tokens.kind(raw))
                    ? unit.tokens.text(raw) : null;
        }
        final String defined = this.config.definedName();
        if (kind != ConditionalDirective.IF || defined == null || (count != 3 && count != 5)) {
            return null;
        }
        final int bangRaw = unit.significant[first];
        final int definedRaw = unit.significant[first + 1];
        if (!"!".equals(unit.tokens.text(bangRaw))
                || !defined.equals(unit.tokens.text(definedRaw))) {
            return null;
        }
        final int nameOrdinal;
        if (count == 3) {
            nameOrdinal = first + 2;
        } else {
            if (unit.tokens.kind(unit.significant[first + 2]) != this.config.parentheses().open()
                    || unit.tokens.kind(unit.significant[first + 4]) != this.config.parentheses().close()) {
                return null;
            }
            nameOrdinal = first + 3;
        }
        final int nameRaw = unit.significant[nameOrdinal];
        return this.config.identifiers().contains(unit.tokens.kind(nameRaw))
                ? unit.tokens.text(nameRaw) : null;
    }

    /**
     * Invokes one registered handler with callback-scoped token services.
     *
     * @param handler registered handler
     * @param unit current input frame
     * @param recognized recognized directive
     * @param scan parent scan
     * @return non-null handler outcome, or a failed outcome after recoverable expansion overflow
     * @throws IllegalStateException if another directive handler call is active
     */
    @NotNull
    private DirectiveInvocation invokeDirective(
            @NotNull final Directive<? super de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext> handler,
            @NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized,
            @NotNull final ScanTask scan) {
        final DirectiveTask task = new DirectiveTask(scan, unit, recognized);
        final CallbackState state = new CallbackState(task, CallbackKind.DIRECTIVE, unit, recognized);
        final CallbackContext context = new CallbackContext(this, state);
        final DirectiveCall call = new DirectiveCall(task);
        if (this.directiveCall != null) {
            throw new IllegalStateException("a directive handler call is already active");
        }
        this.directiveCall = call;
        try {
            final DirectiveOutcome outcome = handler.handle(context,
                    Objects.requireNonNull(recognized.line(), "directive line"));
            this.ensureRunning();
            if (this.overflowOwner == task) {
                throw this.overflowSignal;
            }
            call.returned = true;
            return new DirectiveInvocation(Objects.requireNonNull(outcome, "outcome"), call);
        } catch (final RunSignal signal) {
            if (signal != this.overflowSignal || this.overflowOwner != task) {
                throw signal;
            }
            this.overflowOwner = null;
            final ErrorReported proof = Objects.requireNonNull(
                    this.diagnostics.findErrorProof(), "directive overflow proof");
            call.returned = true;
            return new DirectiveInvocation(new DirectiveOutcome.Failed(proof), call);
        } finally {
            this.directiveCall = null;
            context.invalidate();
            task.releaseRetained();
            if (!call.returned) {
                call.releasePending();
            }
        }
    }

    /**
     * Applies one validated handler outcome.
     *
     * @param unit current input frame
     * @param recognized handled directive
     * @param invocation handler outcome and call-owned include capabilities
     * @param collecting whether the directive ran while collecting macro arguments
     * @throws IllegalStateException if the outcome violates the directive-output contract
     */
    private void applyDirectiveOutcome(@NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized,
            @NotNull final DirectiveInvocation invocation,
            final boolean collecting) {
        final DirectiveLine line = Objects.requireNonNull(recognized.line(), "directive line");
        final DirectiveOutcome outcome = invocation.outcome();
        final DirectiveCall call = invocation.call();
        switch (outcome) {
            case DirectiveOutcome.Done ignored -> {
            }
            case DirectiveOutcome.Failed failed -> this.recordProof(failed.proof());
            case DirectiveOutcome.EmitCopy copy -> {
                final Rows rows = this.copyDirectiveSpan(unit, recognized, copy.span());
                this.pushDirectiveRows(rows);
            }
            case DirectiveOutcome.EmitText text -> {
                final Rows rows = this.lexDirectiveText(line.name(), text.text(), text.anchor());
                this.pushDirectiveRows(rows);
            }
            case DirectiveOutcome.Enter enter -> {
                final Enterable enterable = call.find(enter.unit());
                if (enterable == null) {
                    call.releasePending();
                    throw new IllegalStateException(
                            "directive " + line.name()
                                    + " entered a unit not returned by include during this handler: "
                                    + enter.unit().id());
                }
                this.enterIncluded(enterable, collecting);
            }
        }
        final Rows pending = call.transferPending();
        this.pushDirectiveRows(pending);
    }

    /**
     * Copies significant tokens wholly contained in one handled line span.
     *
     * @param unit current input frame
     * @param recognized handled directive
     * @param span requested copy span
     * @return painted, accounted output rows
     * @throws IllegalStateException if the span is outside the line or splits a token
     */
    @NotNull
    private Rows copyDirectiveSpan(@NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized,
            @NotNull final Span span) {
        final DirectiveLine line = Objects.requireNonNull(recognized.line(), "directive line");
        if (!line.line().contains(span)) {
            throw new IllegalStateException(
                    "directive " + line.name() + " emitted a copy outside its line: " + span);
        }
        final Rows rows = new Rows();
        for (int ordinal = recognized.firstOrdinal(); ordinal <= recognized.lastOrdinal(); ordinal++) {
            final int raw = unit.significant[ordinal];
            final Span token = unit.unit.span(unit.tokens.start(raw), unit.tokens.end(raw));
            final boolean overlaps = token.start() < span.end() && span.start() < token.end();
            if (overlaps && !span.contains(token)) {
                throw new IllegalStateException(
                        "directive " + line.name() + " emitted a copy that splits a token: " + span);
            }
            if (span.contains(token)) {
                unit.appendOrdinal(rows, ordinal);
                this.addLiveRows(1, line.name(), line.line());
            }
        }
        this.paintDirectiveRows(rows);
        return rows;
    }

    /**
     * Lexes clean synthesized directive text into anchored rows.
     *
     * @param name directive name
     * @param text synthesized text
     * @param anchor live output anchor
     * @return painted, accounted rows
     * @throws IllegalStateException if the anchor is invalid or text reports a lexer diagnostic
     */
    @NotNull
    private Rows lexDirectiveText(@NotNull final String name,
            @NotNull final String text,
            @NotNull final Span anchor) {
        if (this.usableSpan(anchor) == null) {
            throw new IllegalStateException("directive " + name + " emitted text at an invalid anchor: " + anchor);
        }
        final Rows rows = new Rows();
        if (text.isEmpty()) {
            return rows;
        }
        final SourceUnit synthesized = SourceUnit.standalone(SourceText.of("<directive text>", text));
        final TokenBuffer tokens = Tokenizer.tokenize(
                synthesized, this.config.vocabulary(), this.config.lexer(),
                this.config.lexOptions().withRange(0, text.length()).withCancellation(this.cancellation));
        for (int raw = 0; raw < tokens.size(); raw++) {
            if (!tokens.diagnostics(raw).isEmpty()) {
                throw new IllegalStateException(
                        "directive " + name + " emitted text that does not lex cleanly");
            }
        }
        int previous = -1;
        for (int raw = 0; raw < tokens.size() - 1; raw++) {
            if (tokens.kind(raw).isTrivia()) {
                continue;
            }
            final boolean separated = previous >= 0
                    && (raw > previous + 1 || (tokens.flags(previous) & TokenFlags.JOINT_WITH_NEXT) == 0);
            final Span spelling = this.appendScratch(tokens.text(raw), anchor);
            rows.append(
                    tokens.kindId(raw), tokens.flags(raw) & RETAINED_FLAGS,
                    Rows.ROLE_SPELLED | Rows.ANCHORED | (separated ? Rows.SPACE_BEFORE : 0),
                    0, 0,
                    anchor.unit().index(), anchor.start(), anchor.end(),
                    spelling.unit().index(), spelling.start(), spelling.end(), -1, -1);
            this.addLiveRows(1, name, anchor);
            previous = raw;
        }
        this.paintDirectiveRows(rows);
        return rows;
    }

    /**
     * Paints every identifier row with its own spelling so directive output is never macro-expanded.
     *
     * @param rows directive output rows
     */
    private void paintDirectiveRows(@NotNull final Rows rows) {
        for (int index = 0; index < rows.size(); index++) {
            if (this.config.identifiers().containsId(rows.kind(index))) {
                final String spelling = this.text(rows, index);
                rows.hideSet(index, this.hideSets.add(rows.hideSet(index), this.scope.nameId(spelling)));
            }
        }
    }

    /**
     * Pushes non-empty accounted directive output for in-place scanning.
     *
     * @param rows output rows
     */
    private void pushDirectiveRows(@NotNull final Rows rows) {
        if (rows.size() > 0) {
            this.frames.add(new RowsFrame(rows, true));
        }
    }

    /**
     * Charges one active directive execution.
     *
     * @param line active directive line
     */
    private void chargeDirectiveStep(@NotNull final DirectiveLine line) {
        this.ensureRunning();
        this.poll(line.line());
        if (this.steps >= this.config.limits().maxSteps()) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.STEP_LIMIT_EXCEEDED, line.line(),
                    Arg.number("limit", this.config.limits().maxSteps()));
            this.recordProof(proof);
            this.appendTerminalError(null, -1, line.line(), line.name());
            this.stop(true);
            throw this.stopSignal;
        }
        if (this.budget != null) {
            try {
                this.budget.step();
            } catch (final BudgetExceededException failure) {
                this.recordProof(PreprocessReporting.budgetExhausted(
                        this.diagnostics, failure, line.line()));
                this.appendTerminalError(null, -1, line.line(), line.name());
                this.stop(true);
                throw this.stopSignal;
            }
        }
        this.steps++;
    }

    /**
     * Removes exhausted frames above a scan base.
     *
     * <p>Row frames always disappear when exhausted. An input unit is popped only by the final-output scan; every
     * lookahead, argument collector, and isolated scan observes its end as a hard barrier.
     *
     * @param base lowest frame index visible to the scan
     * @param popUnits whether exhausted input units may be exited and removed
     */
    private void normalizeFrames(final int base, final boolean popUnits) {
        while (this.frames.size() > base) {
            final InputFrame frame = this.frames.getLast();
            if (frame.remaining() != 0) {
                return;
            }
            if (frame instanceof UnitFrame && !popUnits) {
                return;
            }
            this.frames.removeLast();
            if (frame instanceof final UnitFrame unit) {
                this.finishUnit(unit);
            } else {
                frame.finish();
            }
        }
    }

    /**
     * Consumes one row from the logical top-first frame stream.
     *
     * @param base lowest visible frame index
     * @param destination destination row store
     * @param collector active invocation collector, or {@code null}
     * @param scan scan requesting the row
     * @return {@code true} when one ordinary row was consumed
     */
    private boolean consume(final int base,
            @NotNull final Rows destination,
            @Nullable final Collector collector,
            @NotNull final ScanTask scan) {
        final boolean popUnits = scan.sink == null && base == 0 && collector == null;
        while (true) {
            this.normalizeFrames(base, popUnits);
            if (this.frames.size() == base) {
                return false;
            }
            final InputFrame frame = this.frames.getLast();
            if (frame instanceof final UnitFrame unit) {
                if (unit.remaining() == 0) {
                    return false;
                }
                if (this.conditionals != null && !this.conditionals.isActive()) {
                    this.skipInactive(unit, scan);
                    continue;
                }
                final DirectiveLines.Recognized directive = unit.recognizeCurrent();
                if (directive != null) {
                    this.processDirective(unit, directive, collector, scan);
                    continue;
                }
            }
            if (frame instanceof final UnitFrame unit) {
                unit.guard.significant();
            }
            frame.appendCurrent(destination);
            frame.advance();
            this.rowOperation(publicLocation(destination, destination.size() - 1));
            return true;
        }
    }

    /**
     * Peeks one kind id without consuming directives, inactive regions, exhausted units, or a frame base.
     *
     * @param base lowest visible frame index
     * @param offset zero-based logical lookahead
     * @return kind id, or {@code -1} at a unit barrier or stream end
     */
    private int peekKind(final int base, final int offset) {
        this.normalizeFrames(base, false);
        int remainingOffset = offset;
        for (int frameIndex = this.frames.size() - 1; frameIndex >= base; frameIndex--) {
            final InputFrame frame = this.frames.get(frameIndex);
            if (frame instanceof final UnitFrame unit) {
                if (this.conditionals != null && !this.conditionals.isActive()) {
                    return -1;
                }
                return unit.kindBeforeDirective(remainingOffset);
            }
            final int available = frame.remaining();
            if (remainingOffset < available) {
                return frame.kindAt(remainingOffset);
            }
            remainingOffset -= available;
        }
        return -1;
    }

    /**
     * Removes frames down to a retained count and runs their release hooks.
     *
     * @param size retained frame count
     */
    private void truncateFrames(final int size) {
        while (this.frames.size() > size) {
            this.frames.removeLast().finish();
        }
    }

    /**
     * Removes tasks down to a retained count and releases invocation-owned state.
     *
     * @param size retained task count
     */
    private void truncateTasks(final int size) {
        while (this.tasks.size() > size) {
            this.tasks.removeLast().discard();
        }
    }

    /**
     * Queues unread diagnostics, commits remaps, and restores structural environments after a stopped run.
     */
    private void queueOpenUnitDiagnostics() {
        for (int index = this.frames.size() - 1; index >= 0; index--) {
            if (this.frames.get(index) instanceof final UnitFrame unit) {
                unit.queueDiagnosticsThrough(unit.tokens.size() - 1);
                unit.commitRemaps();
                unit.restoreEnvironment();
            }
        }
    }

    /**
     * Allocates one deterministic session sequence id.
     *
     * @return fresh non-negative id
     * @throws IllegalStateException if all sequence identifiers have been allocated
     */
    private int freshSequence() {
        if (this.nextSequence == Integer.MAX_VALUE) {
            throw new IllegalStateException("token source sequence ids exhausted");
        }
        return this.nextSequence++;
    }

    /**
     * Records the first non-null error proof.
     *
     * @param proof optional emitted proof
     */
    void recordProof(@Nullable final ErrorReported proof) {
        if (this.errorProof == null && proof != null) {
            this.errorProof = proof;
        }
    }

    /**
     * Marks a sticky session stop.
     *
     * @param exhausted whether a finite work budget was exhausted
     */
    private void stop(final boolean exhausted) {
        this.stopped = true;
        this.budgetExhausted |= exhausted;
    }

    /**
     * Throws the private stop signal after a sticky stop.
     */
    private void ensureRunning() {
        if (this.stopped) {
            throw this.stopSignal;
        }
    }

    /**
     * Executes one resumable driver operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Task {
        /**
         * Executes one bounded driver transition.
         */
        void step();

        /**
         * Releases state when a re-entrant unwind removes this task.
         */
        default void discard() {
        }
    }

    /**
     * Reads one logical stream and emits ordinary or fully rescanned expansion rows.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class ScanTask implements Task {

        /**
         * Destination rows, or {@code null} for final output.
         */
        @Nullable
        private final Rows sink;
        /**
         * Lowest visible frame index.
         */
        private final int base;
        /**
         * Invocation whose isolated scan owns this sink, or {@code null}.
         */
        @Nullable
        private final InvocationTaskBase owner;
        /**
         * Whether this sink is one declarative parameter's pre-expansion result.
         */
        private final boolean preExpansionSink;
        /**
         * Whether a configured defined operator and its operand remain unexpanded.
         */
        private final boolean protectDefined;
        /**
         * Reusable one-row input.
         */
        @NotNull
        private final Rows current = new Rows(1);
        /**
         * Rows emitted into this isolated pre-expansion sink.
         */
        private long sinkProduced;
        /**
         * Prefix flags carried by empty expansion output.
         */
        private int pendingFlags;
        /**
         * Prefix auxiliary bits carried by empty expansion output.
         */
        private int pendingAuxiliary;

        /**
         * Creates one scan task.
         *
         * @param sink destination rows, or {@code null} for final output
         * @param base lowest visible frame index
         * @param owner invocation owning an isolated-expansion sink, or {@code null}
         * @param preExpansionSink whether this is a declarative argument pre-expansion
         * @param protectDefined whether to preserve a configured defined expression
         */
        private ScanTask(@Nullable final Rows sink,
                final int base,
                @Nullable final InvocationTaskBase owner,
                final boolean preExpansionSink,
                final boolean protectDefined) {
            this.sink = sink;
            this.base = base;
            this.owner = owner;
            this.preExpansionSink = preExpansionSink;
            this.protectDefined = protectDefined;
        }

        /**
         * Executes one scan transition.
         */
        @Override
        public void step() {
            TokenSession.this.ensureRunning();
            if (this.sink == null && TokenSession.this.output.hasOpenGroup()) {
                TokenSession.this.normalizeFrames(this.base, false);
                if (TokenSession.this.frames.size() == this.base
                        || TokenSession.this.frames.getLast() instanceof UnitFrame) {
                    TokenSession.this.closeOutputGroup(false);
                }
            }
            this.current.truncate(0);
            if (!TokenSession.this.consume(this.base, this.current, null, this)) {
                TokenSession.this.tasks.removeLast();
                return;
            }
            this.applyPendingPrefix();
            final int kindId = this.current.kind(0);
            if (!TokenSession.this.config.identifiers().containsId(kindId)) {
                TokenSession.this.emit(this, this.current, 0);
                return;
            }
            final String name = TokenSession.this.text(this.current, 0);
            if (this.protectDefined && name.equals(TokenSession.this.config.definedName())) {
                this.emitProtectedDefined();
                return;
            }
            final MacroDefinition definition = TokenSession.this.scope.lookup(name);
            if (definition == null) {
                TokenSession.this.emit(this, this.current, 0);
                return;
            }
            final int nameId = TokenSession.this.scope.nameId(name);
            if (TokenSession.this.hideSets.contains(this.current.hideSet(0), nameId)) {
                TokenSession.this.emit(this, this.current, 0);
                return;
            }
            final Span nameSpan = publicLocation(this.current, 0);
            final InvocationData data;
            final CompiledMacro declarative;
            final ProceduralMacro procedural;
            final boolean objectLike;
            if (definition instanceof final ProceduralMacro candidate) {
                procedural = candidate;
                declarative = null;
                final InvocationShape shape = Objects.requireNonNull(candidate.shape(), "shape");
                objectLike = shape == InvocationShape.OBJECT_LIKE;
                if (objectLike) {
                    data = new InvocationData(this.current);
                    TokenSession.this.addLiveRows(1, name, nameSpan);
                } else {
                    final SyntaxKind introducer = candidate.introducer();
                    final int prefix = introducer == null ? 0 : 1;
                    if (introducer != null
                            && (introducer.registry() != TokenSession.this.config.vocabulary().registry()
                            || TokenSession.this.peekKind(this.base, 0) != introducer.id())) {
                        TokenSession.this.emit(this, this.current, 0);
                        return;
                    }
                    final int open = TokenSession.this.peekKind(this.base, prefix);
                    final int close;
                    final boolean split;
                    if (shape == InvocationShape.PARENTHESIZED) {
                        if (open != TokenSession.this.config.parentheses().open().id()) {
                            TokenSession.this.emit(this, this.current, 0);
                            return;
                        }
                        close = TokenSession.this.config.parentheses().close().id();
                        split = true;
                    } else {
                        if (!TokenSession.this.config.vocabulary().isOpenBracket(open)) {
                            TokenSession.this.emit(this, this.current, 0);
                            return;
                        }
                        final SyntaxKind openKind = TokenSession.this.config.vocabulary().registry().kind(open);
                        close = Objects.requireNonNull(
                                TokenSession.this.config.vocabulary().closerOf(openKind), "closer").id();
                        split = false;
                    }
                    data = this.collectProcedural(name, prefix, open, close, split);
                    if (data == null) {
                        return;
                    }
                }
            } else {
                procedural = null;
                try {
                    declarative = TokenSession.this.scope.compiled(definition, nameSpan);
                } catch (final SourceLimitException failure) {
                    TokenSession.this.recordProof(SourceReports.limitExceeded(TokenSession.this.diagnostics, failure));
                    TokenSession.this.stop(false);
                    throw TokenSession.this.stopSignal;
                }
                if (declarative == null) {
                    TokenSession.this.emit(this, this.current, 0);
                    return;
                }
                objectLike = declarative.kind() == CompiledMacro.Kind.OBJECT_MACRO;
                if (!objectLike) {
                    if (TokenSession.this.peekKind(this.base, 0)
                            != TokenSession.this.config.parentheses().open().id()) {
                        TokenSession.this.emit(this, this.current, 0);
                        return;
                    }
                    data = this.collect(declarative);
                    if (data == null) {
                        return;
                    }
                } else {
                    data = new InvocationData(this.current);
                    TokenSession.this.addLiveRows(1, name, nameSpan);
                }
            }
            if (TokenSession.this.config.detail() != ProvenanceDetail.FULL) {
                final ExpansionKind invocationKind;
                final Span definitionSpan;
                if (procedural == null) {
                    final CompiledMacro compiled = Objects.requireNonNull(declarative, "declarative");
                    invocationKind = compiled.kind() == CompiledMacro.Kind.OBJECT_MACRO
                            ? ExpansionKind.OBJECT_MACRO : ExpansionKind.FUNCTION_MACRO;
                    definitionSpan = compiled.definitionSpan();
                } else {
                    invocationKind = procedural instanceof final EngineMacro engineMacro
                            ? engineMacro.expansionKind()
                            : ExpansionKind.PROCEDURAL_MACRO;
                    definitionSpan = TokenSession.this.usableSpan(procedural.definition());
                }
                if (this.sink == null && this.current.depth(0) == 0) {
                    TokenSession.this.output.openGroup(
                            data.callSite, name, invocationKind, definitionSpan, data.argumentEnd);
                }
                if (definition.hygiene() != HygieneMode.NONE
                        && TokenSession.this.ignoredHygiene.add(name)) {
                    TokenSession.this.recordProof(TokenSession.this.diagnostics.report(
                            PreprocessCodes.HYGIENE_IGNORED, nameSpan,
                            Arg.code("name", name),
                            Arg.code("detail", TokenSession.this.config.detail().name())));
                }
            }
            final int unitDepth = this.current.depth(0) + 1;
            final int checkDepth = unitDepth + TokenSession.this.activePreexpansions
                    + TokenSession.this.reentryLevel;
            final Span[] forwardingSites = procedural == null && !objectLike
                    ? this.forwardingOverflowSites(
                            Objects.requireNonNull(declarative, "declarative"), data, name, nameId, checkDepth)
                    : null;
            TokenSession.this.chargeStep(
                    data.callSite, data.consumed, name, data.errorSpelling, data.errorText);
            if (forwardingSites != null && TokenSession.this.config.overflow() == OverflowAction.CONTINUE) {
                final Span depthSite = forwardingSites[forwardingSites.length - 1];
                final Span errorCallSite = this.forwardedCallSite(data.raw[0], depthSite);
                final ErrorReported proof = TokenSession.this.diagnostics.error(
                        PreprocessCodes.EXPANSION_DEPTH_EXCEEDED, errorCallSite,
                        Arg.number("limit", TokenSession.this.effectiveDepth),
                        Arg.code("name", name));
                TokenSession.this.recordProof(proof);
                this.replaceForwardedInvocation(data, depthSite, errorCallSite, name);
            } else {
                if (forwardingSites != null) {
                    for (final Span site : forwardingSites) {
                        this.chargeForwardedStep(data.raw[0], site, name);
                    }
                }
                if (checkDepth > TokenSession.this.effectiveDepth || forwardingSites != null) {
                    final Span depthSite = forwardingSites == null
                            ? data.callSite : forwardingSites[forwardingSites.length - 1];
                    final Span errorCallSite = forwardingSites == null
                            ? data.callSite : this.forwardedCallSite(data.raw[0], depthSite);
                    final ErrorReported proof = TokenSession.this.diagnostics.error(
                            PreprocessCodes.EXPANSION_DEPTH_EXCEEDED, errorCallSite,
                            Arg.number("limit", TokenSession.this.effectiveDepth),
                            Arg.code("name", name));
                    TokenSession.this.recordProof(proof);
                    if (TokenSession.this.config.overflow() == OverflowAction.CONTINUE) {
                        TokenSession.this.effectiveDepth = Math.max(1, TokenSession.this.effectiveDepth / 2);
                        final Rows error = TokenSession.this.errorRow(data, name);
                        try {
                            TokenSession.this.emit(this, error, 0);
                        } finally {
                            data.release();
                        }
                        return;
                    }
                    if (forwardingSites == null) {
                        TokenSession.this.appendTerminalError(data, name);
                    } else {
                        TokenSession.this.appendTerminalError(null, -1, errorCallSite, name);
                    }
                    data.release();
                    TokenSession.this.stop(true);
                    throw TokenSession.this.stopSignal;
                }
            }
            final int inheritedHideSet = objectLike
                    ? this.current.hideSet(0)
                    : TokenSession.this.hideSets.intersect(
                            this.current.hideSet(0), data.consumed.hideSet(data.consumed.size() - 1));
            final boolean hideOwnName = !(procedural instanceof final EngineMacro engineMacro)
                    || engineMacro.hidesOwnName();
            final int invocationHideSet = hideOwnName
                    ? TokenSession.this.hideSets.add(inheritedHideSet, nameId)
                    : inheritedHideSet;
            final int frameCount = TokenSession.this.frames.size();
            final int taskIndex = TokenSession.this.tasks.size();
            if (procedural == null) {
                TokenSession.this.tasks.add(new InvocationTask(
                        this, data, Objects.requireNonNull(declarative, "declarative"),
                        invocationHideSet, unitDepth, frameCount, taskIndex));
            } else {
                TokenSession.this.tasks.add(new ProceduralInvocationTask(
                        this, data, procedural, name, invocationHideSet, unitDepth, frameCount, taskIndex));
            }
        }

        /**
         * Finds a guaranteed depth overflow in a first-argument pre-expansion chain.
         *
         * <p>Only self invocations reached without crossing another function-like invocation are projected. A preceding
         * non-self call can discard, stringize, or paste the candidate rather than pre-expanding it. This conservative
         * shortcut leaves such arguments to the ordinary iterative scanner.
         *
         * @param macro compiled function macro
         * @param data collected outer invocation
         * @param name invoked name
         * @param nameId session-local macro-name identifier
         * @param checkDepth depth of the outer invocation
         * @return nested invocation name sites through the first overflow, or {@code null}
         */
        private Span @Nullable [] forwardingOverflowSites(@NotNull final CompiledMacro macro,
                @NotNull final InvocationData data,
                @NotNull final String name,
                final int nameId,
                final int checkDepth) {
            final int[] expansionOrder = macro.expandOrder();
            if (checkDepth > TokenSession.this.effectiveDepth
                    || expansionOrder.length == 0
                    || expansionOrder[0] != 0) {
                return null;
            }
            final Rows argument = data.raw[0];
            final ArrayList<Span> projected = new ArrayList<>();
            int start = 0;
            int end = argument.size();
            while (true) {
                final int[] nested = this.firstForwardedInvocation(argument, start, end, macro, name, nameId);
                if (nested == null) {
                    return null;
                }
                final Span site = publicLocation(argument, nested[0]);
                projected.add(site);
                final int nestedCheck = argument.depth(nested[0]) + 1
                        + TokenSession.this.activePreexpansions + projected.size()
                        + TokenSession.this.reentryLevel;
                if (nestedCheck > TokenSession.this.effectiveDepth) {
                    return projected.toArray(new Span[0]);
                }
                start = nested[1];
                end = nested[2];
            }
        }

        /**
         * Finds the first self invocation that scanning can reach within one pre-expanded argument.
         *
         * <p>Projection stops at every visible non-self macro and validates the nested invocation's arity before
         * following its first pre-expanded argument. This keeps the shortcut from crossing discarded, stringized,
         * malformed, or unterminated input that the ordinary scanner never pre-expands.
         *
         * @param rows outer raw argument rows
         * @param start inclusive argument range start
         * @param end exclusive argument range end
         * @param macro self macro
         * @param name self macro name
         * @param nameId session-local self macro identifier
         * @return name, first-argument start/end, and closer indexes, or {@code null} when projection is unsafe
         */
        private int @Nullable [] firstForwardedInvocation(@NotNull final Rows rows,
                final int start,
                final int end,
                @NotNull final CompiledMacro macro,
                @NotNull final String name,
                final int nameId) {
            for (int index = start; index + 1 < end; index++) {
                TokenSession.this.rowOperation(publicLocation(rows, index));
                if (!TokenSession.this.config.identifiers().containsId(rows.kind(index))) {
                    continue;
                }
                final String candidate = TokenSession.this.text(rows, index);
                if (!candidate.equals(name)) {
                    if (TokenSession.this.scope.lookup(candidate) != null) {
                        return null;
                    }
                    continue;
                }
                if (rows.kind(index + 1) != TokenSession.this.config.parentheses().open().id()
                        || TokenSession.this.hideSets.contains(rows.hideSet(index), nameId)) {
                    return null;
                }
                return this.forwardedArguments(rows, index, end, macro);
            }
            return null;
        }

        /**
         * Parses one projected self invocation and returns its first raw argument bounds.
         *
         * @param rows source argument rows
         * @param nameIndex self invocation name index
         * @param end exclusive enclosing argument end
         * @param macro self macro
         * @return name, first-argument start/end, and closer indexes, or {@code null} when parsing is unsafe
         */
        private int @Nullable [] forwardedArguments(@NotNull final Rows rows,
                final int nameIndex,
                final int end,
                @NotNull final CompiledMacro macro) {
            final int open = TokenSession.this.config.parentheses().open().id();
            final int close = TokenSession.this.config.parentheses().close().id();
            final int comma = TokenSession.this.config.commaKind().id();
            int depth = 1;
            int separators = 0;
            int firstEnd = -1;
            boolean sawRow = false;
            for (int index = nameIndex + 2; index < end; index++) {
                TokenSession.this.rowOperation(publicLocation(rows, index));
                final int kind = rows.kind(index);
                if (kind == open) {
                    depth++;
                    sawRow = true;
                } else if (kind == close) {
                    depth--;
                    if (depth == 0) {
                        if (firstEnd < 0) {
                            firstEnd = index;
                        }
                        final int found = !sawRow && macro.namedParameters() == 0 ? 0 : separators + 1;
                        if (macro.variadic() ? found < macro.namedParameters() : found != macro.namedParameters()) {
                            return null;
                        }
                        return new int[] {nameIndex, nameIndex + 2, firstEnd, index};
                    }
                    sawRow = true;
                } else if (depth == 1 && kind == comma) {
                    if (firstEnd < 0) {
                        firstEnd = index;
                    }
                    separators++;
                    sawRow = true;
                } else {
                    sawRow = true;
                }
            }
            return null;
        }

        /**
         * Charges one projected nested invocation while retaining its exact error spelling on a refused charge.
         *
         * @param argument outer raw argument rows
         * @param nameSpan projected nested name location
         * @param name macro name
         */
        private void chargeForwardedStep(@NotNull final Rows argument,
                @NotNull final Span nameSpan,
                @NotNull final String name) {
            final Span callSite = this.forwardedCallSite(argument, nameSpan);
            TokenSession.this.ensureRunning();
            TokenSession.this.poll(callSite);
            if (TokenSession.this.steps >= TokenSession.this.config.limits().maxSteps()) {
                final ErrorReported proof = TokenSession.this.diagnostics.error(
                        PreprocessCodes.STEP_LIMIT_EXCEEDED, callSite,
                        Arg.number("limit", TokenSession.this.config.limits().maxSteps()));
                TokenSession.this.recordProof(proof);
                this.appendForwardedTerminalError(argument, nameSpan, callSite, name);
                TokenSession.this.stop(true);
                throw TokenSession.this.stopSignal;
            }
            if (TokenSession.this.budget != null) {
                try {
                    TokenSession.this.budget.step();
                } catch (final BudgetExceededException failure) {
                    TokenSession.this.recordProof(
                            PreprocessReporting.budgetExhausted(TokenSession.this.diagnostics, failure, callSite));
                    this.appendForwardedTerminalError(argument, nameSpan, callSite, name);
                    TokenSession.this.stop(true);
                    throw TokenSession.this.stopSignal;
                }
            }
            TokenSession.this.steps++;
        }

        /**
         * Appends one terminal error from the exact projected invocation rows.
         *
         * @param argument outer raw argument rows
         * @param nameSpan projected nested name location
         * @param callSite complete nested invocation span
         * @param name macro name
         */
        private void appendForwardedTerminalError(@NotNull final Rows argument,
                @NotNull final Span nameSpan,
                @NotNull final Span callSite,
                @NotNull final String name) {
            final Rows invocation = this.forwardedInvocationRows(argument, nameSpan);
            final Span spelling = TokenSession.this.contiguousSpelling(invocation);
            final String text = spelling == null ? TokenSession.this.rowsText(invocation) : null;
            TokenSession.this.appendTerminalInvocationError(invocation, callSite, name, spelling, text);
        }

        /**
         * Copies the complete projected invocation from its name through its matching closer.
         *
         * @param rows outer raw argument rows
         * @param nameSpan projected nested name location
         * @return independently retained complete invocation rows
         * @throws IllegalStateException if the projected invocation no longer has a matching closer
         */
        @NotNull
        private Rows forwardedInvocationRows(@NotNull final Rows rows, @NotNull final Span nameSpan) {
            for (int index = 0; index + 1 < rows.size(); index++) {
                if (!publicLocation(rows, index).equals(nameSpan)
                        || rows.kind(index + 1) != TokenSession.this.config.parentheses().open().id()) {
                    continue;
                }
                int depth = 0;
                for (int cursor = index + 1; cursor < rows.size(); cursor++) {
                    final int kind = rows.kind(cursor);
                    if (kind == TokenSession.this.config.parentheses().open().id()) {
                        depth++;
                    } else if (kind == TokenSession.this.config.parentheses().close().id() && --depth == 0) {
                        final Rows result = new Rows(cursor - index + 1);
                        for (int copied = index; copied <= cursor; copied++) {
                            result.appendFrom(rows, copied);
                        }
                        return result;
                    }
                }
                break;
            }
            throw new IllegalStateException("projected invocation disappeared before step charging");
        }

        /**
         * Replaces the projected overflowing invocation with an error row so enclosing substitutions still execute.
         *
         * @param data outer collected invocation state
         * @param nameSpan projected nested name location
         * @param callSite complete nested invocation span
         * @param name macro name
         * @throws IllegalStateException if the projected invocation no longer has a matching closer
         */
        private void replaceForwardedInvocation(@NotNull final InvocationData data,
                @NotNull final Span nameSpan,
                @NotNull final Span callSite,
                @NotNull final String name) {
            final Rows rows = data.raw[0];
            int nameIndex = -1;
            int closeIndex = -1;
            for (int index = 0; index + 1 < rows.size(); index++) {
                if (!publicLocation(rows, index).equals(nameSpan)
                        || rows.kind(index + 1) != TokenSession.this.config.parentheses().open().id()) {
                    continue;
                }
                nameIndex = index;
                int depth = 0;
                for (int cursor = index + 1; cursor < rows.size(); cursor++) {
                    final int kind = rows.kind(cursor);
                    if (kind == TokenSession.this.config.parentheses().open().id()) {
                        depth++;
                    } else if (kind == TokenSession.this.config.parentheses().close().id() && --depth == 0) {
                        closeIndex = cursor;
                        break;
                    }
                }
                break;
            }
            if (nameIndex < 0 || closeIndex < nameIndex) {
                throw new IllegalStateException("projected invocation disappeared before depth recovery");
            }
            final Rows replacement = new Rows(rows.size() - (closeIndex - nameIndex));
            for (int index = 0; index < nameIndex; index++) {
                replacement.appendFrom(rows, index);
            }
            replacement.appendFrom(TokenSession.this.errorRow(null, -1, callSite, name), 0);
            for (int index = closeIndex + 1; index < rows.size(); index++) {
                replacement.appendFrom(rows, index);
            }
            TokenSession.this.releaseLiveRows(rows.size() - replacement.size());
            data.raw[0] = replacement;
        }

        /**
         * Finds the complete source call site beginning at one projected nested name.
         *
         * @param argument outer raw argument rows
         * @param nameSpan projected nested name location
         * @return complete nested call site, or the name when rows cannot prove one source range
         */
        @NotNull
        private Span forwardedCallSite(@NotNull final Rows argument, @NotNull final Span nameSpan) {
            for (int index = 0; index + 1 < argument.size(); index++) {
                TokenSession.this.rowOperation(publicLocation(argument, index));
                if (!publicLocation(argument, index).equals(nameSpan)
                        || argument.kind(index + 1) != TokenSession.this.config.parentheses().open().id()) {
                    continue;
                }
                int depth = 0;
                for (int cursor = index + 1; cursor < argument.size(); cursor++) {
                    TokenSession.this.rowOperation(publicLocation(argument, cursor));
                    final int kind = argument.kind(cursor);
                    if (kind == TokenSession.this.config.parentheses().open().id()) {
                        depth++;
                    } else if (kind == TokenSession.this.config.parentheses().close().id() && --depth == 0) {
                        final Span closeSpan = publicLocation(argument, cursor);
                        if (nameSpan.unit().equals(closeSpan.unit()) && nameSpan.start() <= closeSpan.end()) {
                            return Span.of(nameSpan.unit(), nameSpan.start(), closeSpan.end());
                        }
                        return nameSpan;
                    }
                }
                return nameSpan;
            }
            return nameSpan;
        }

        /**
         * Applies prefix state carried through an empty expansion.
         */
        private void applyPendingPrefix() {
            if (this.pendingFlags != 0) {
                this.current.flags(0, this.current.flags(0) | this.pendingFlags);
                this.pendingFlags = 0;
            }
            if (this.pendingAuxiliary != 0) {
                this.current.auxiliary(0, this.current.auxiliary(0) | this.pendingAuxiliary);
                this.pendingAuxiliary = 0;
            }
        }

        /**
         * Emits a protected defined operator and one syntactically valid operand without expansion.
         */
        private void emitProtectedDefined() {
            this.paintProtectedIdentifier(this.current);
            TokenSession.this.emit(this, this.current, 0);
            final int next = TokenSession.this.peekKind(this.base, 0);
            if (TokenSession.this.config.identifiers().containsId(next)) {
                this.consumeAndEmit(1);
                return;
            }
            if (next == TokenSession.this.config.parentheses().open().id()
                    && TokenSession.this.config.identifiers().containsId(
                            TokenSession.this.peekKind(this.base, 1))
                    && TokenSession.this.peekKind(this.base, 2)
                    == TokenSession.this.config.parentheses().close().id()) {
                this.consumeAndEmit(3);
            }
        }

        /**
         * Consumes and directly emits a known number of protected rows.
         *
         * @param count row count
         * @throws IllegalStateException if a row observed by lookahead is no longer available
         */
        private void consumeAndEmit(final int count) {
            final Rows protectedRow = new Rows(1);
            for (int index = 0; index < count; index++) {
                protectedRow.truncate(0);
                if (!TokenSession.this.consume(this.base, protectedRow, null, this)) {
                    throw new IllegalStateException("peeked protected operand disappeared");
                }
                this.paintProtectedIdentifier(protectedRow);
                TokenSession.this.emit(this, protectedRow, 0);
            }
        }

        /**
         * Paints an identifier so a later rescan cannot expand a protected expression token.
         *
         * @param row one-row store
         */
        private void paintProtectedIdentifier(@NotNull final Rows row) {
            if (!TokenSession.this.config.identifiers().containsId(row.kind(0))) {
                return;
            }
            final String spelling = TokenSession.this.text(row, 0);
            row.hideSet(0, TokenSession.this.hideSets.add(
                    row.hideSet(0), TokenSession.this.scope.nameId(spelling)));
        }

        /**
         * Collects one parenthesized or delimited procedural invocation.
         *
         * @param name invoked macro name
         * @param prefix tokens before the opener, zero or one
         * @param open counting opener kind id
         * @param close counting closer kind id
         * @param split whether depth-one commas split arguments
         * @return invocation data, or {@code null} after unterminated recovery
         * @throws IllegalStateException if rows observed by lookahead are no longer available
         */
        @Nullable
        private InvocationData collectProcedural(@NotNull final String name,
                final int prefix,
                final int open,
                final int close,
                final boolean split) {
            final Span callbackNameSpan = rowLocation(this.current, 0);
            final Rows consumed = new Rows();
            consumed.appendFrom(this.current, 0);
            final Collector collector = new Collector(publicLocation(this.current, 0));
            final Rows token = new Rows(1);
            for (int index = 0; index <= prefix; index++) {
                token.truncate(0);
                if (!TokenSession.this.consume(this.base, token, collector, this)) {
                    throw new IllegalStateException("peeked procedural invocation prefix disappeared");
                }
                consumed.appendFrom(token, 0);
            }
            if (consumed.kind(consumed.size() - 1) != open) {
                throw new IllegalStateException("collected procedural opener does not match lookahead");
            }
            final ArrayList<Rows> arguments = new ArrayList<>();
            Rows currentArgument = new Rows();
            int depth = 1;
            boolean sawRow = false;
            while (depth > 0) {
                token.truncate(0);
                if (!TokenSession.this.consume(this.base, token, collector, this)) {
                    final Span nameSpan = publicLocation(this.current, 0);
                    TokenSession.this.recordProof(TokenSession.this.diagnostics.error(
                            PreprocessCodes.UNTERMINATED_INVOCATION, nameSpan,
                            Arg.code("name", name)));
                    consumed.hideSet(0, TokenSession.this.hideSets.add(
                            consumed.hideSet(0), TokenSession.this.scope.nameId(name)));
                    try {
                        this.emitRecovery(consumed);
                    } finally {
                        for (final Rows argument : arguments) {
                            TokenSession.this.releaseLiveRows(argument.size());
                        }
                        TokenSession.this.releaseLiveRows(currentArgument.size());
                    }
                    return null;
                }
                consumed.appendFrom(token, 0);
                final int kind = token.kind(0);
                if (kind == open) {
                    depth++;
                    currentArgument.appendFrom(token, 0);
                    TokenSession.this.addLiveRows(1, name, publicLocation(token, 0));
                    sawRow = true;
                } else if (kind == close) {
                    depth--;
                    if (depth != 0) {
                        currentArgument.appendFrom(token, 0);
                        TokenSession.this.addLiveRows(1, name, publicLocation(token, 0));
                        sawRow = true;
                    }
                } else if (split && depth == 1
                        && kind == TokenSession.this.config.commaKind().id()) {
                    arguments.add(currentArgument);
                    currentArgument = new Rows();
                    sawRow = true;
                } else {
                    currentArgument.appendFrom(token, 0);
                    TokenSession.this.addLiveRows(1, name, publicLocation(token, 0));
                    sawRow = true;
                }
            }
            if (collector.rejected) {
                this.emitRejectedInvocation(consumed, arguments, currentArgument, name);
                return null;
            }
            if (!split || sawRow) {
                arguments.add(currentArgument);
            }
            final Span callSite = TokenSession.this.invocationSpan(consumed);
            return this.invocationData(
                    consumed, arguments.toArray(new Rows[0]), name, callSite, callbackNameSpan);
        }

        /**
         * Collects a configured parenthesized invocation.
         *
         * @param macro compiled function macro
         * @return invocation data, or {@code null} after recovery or arity failure emission
         * @throws IllegalStateException if rows observed by lookahead are no longer available
         */
        @Nullable
        private InvocationData collect(@NotNull final CompiledMacro macro) {
            final String name = macro.definition().name();
            final Span callbackNameSpan = rowLocation(this.current, 0);
            final Rows consumed = new Rows();
            consumed.appendFrom(this.current, 0);
            final Collector collector = new Collector(publicLocation(this.current, 0));
            final Rows token = new Rows(1);
            if (!TokenSession.this.consume(this.base, token, collector, this)) {
                throw new IllegalStateException("peeked invocation opener disappeared");
            }
            consumed.appendFrom(token, 0);
            final ArrayList<Rows> arguments = new ArrayList<>();
            Rows currentArgument = new Rows();
            int depth = 1;
            int separators = 0;
            boolean sawRow = false;
            while (depth > 0) {
                token.truncate(0);
                if (!TokenSession.this.consume(this.base, token, collector, this)) {
                    final Span nameSpan = publicLocation(this.current, 0);
                    final ErrorReported proof = TokenSession.this.diagnostics.error(
                            PreprocessCodes.UNTERMINATED_INVOCATION, nameSpan,
                            Arg.code("name", name));
                    TokenSession.this.recordProof(proof);
                    consumed.hideSet(0, TokenSession.this.hideSets.add(
                            consumed.hideSet(0), TokenSession.this.scope.nameId(name)));
                    try {
                        this.emitRecovery(consumed);
                    } finally {
                        for (final Rows argument : arguments) {
                            TokenSession.this.releaseLiveRows(argument.size());
                        }
                        TokenSession.this.releaseLiveRows(currentArgument.size());
                    }
                    return null;
                }
                final int consumedIndex = consumed.appendFrom(token, 0);
                final int kind = token.kind(0);
                if (kind == TokenSession.this.config.parentheses().open().id()) {
                    depth++;
                    currentArgument.appendFrom(token, 0);
                    TokenSession.this.addLiveRows(1, name, publicLocation(token, 0));
                    sawRow = true;
                } else if (kind == TokenSession.this.config.parentheses().close().id()) {
                    depth--;
                    if (depth != 0) {
                        currentArgument.appendFrom(token, 0);
                        TokenSession.this.addLiveRows(1, name, publicLocation(token, 0));
                        sawRow = true;
                    }
                } else if (depth == 1 && kind == TokenSession.this.config.commaKind().id()
                        && shouldSplit(macro, arguments.size())) {
                    arguments.add(currentArgument);
                    currentArgument = new Rows();
                    separators++;
                    sawRow = true;
                } else {
                    currentArgument.appendFrom(token, 0);
                    TokenSession.this.addLiveRows(1, name, publicLocation(token, 0));
                    sawRow = true;
                }
                if (consumedIndex < 0) {
                    throw new AssertionError("row append returned a negative index");
                }
            }
            if (collector.rejected) {
                this.emitRejectedInvocation(consumed, arguments, currentArgument, name);
                return null;
            }
            final int found = !sawRow && macro.namedParameters() == 0 ? 0 : separators + 1;
            final boolean arityMismatch = macro.variadic()
                    ? found < macro.namedParameters()
                    : found != macro.namedParameters();
            if (arityMismatch) {
                final Arg expected = macro.variadic()
                        ? Arg.text("expected", "at least " + macro.namedParameters())
                        : Arg.number("expected", macro.namedParameters());
                final Span callSite = TokenSession.this.invocationSpan(consumed);
                final ErrorReported proof = TokenSession.this.diagnostics.error(
                        PreprocessCodes.MACRO_ARGUMENT_COUNT, callSite,
                        Arg.code("name", name), expected, Arg.number("found", found));
                TokenSession.this.recordProof(proof);
                final Rows error = TokenSession.this.errorRowInvocation(consumed, callSite, name);
                try {
                    TokenSession.this.emit(this, error, 0);
                } finally {
                    for (final Rows argument : arguments) {
                        TokenSession.this.releaseLiveRows(argument.size());
                    }
                    TokenSession.this.releaseLiveRows(currentArgument.size());
                }
                return null;
            }
            if (sawRow || macro.namedParameters() > 0 || macro.variadic()) {
                arguments.add(currentArgument);
            }
            final int parameterCount = macro.parameterCount();
            while (arguments.size() < parameterCount) {
                arguments.add(new Rows(0));
            }
            final Rows[] raw = arguments.toArray(new Rows[0]);
            final Span callSite = TokenSession.this.invocationSpan(consumed);
            return this.invocationData(consumed, raw, name, callSite, callbackNameSpan);
        }

        /**
         * Captures lossless error spelling before compacting an invocation's retained rows.
         *
         * <p>A contiguous source span avoids copying text for ordinary nested input. Mixed-source invocations retain a
         * compact immutable spelling so error recovery remains exact after the collector releases its middle rows.
         *
         * @param consumed complete invocation rows
         * @param raw collected raw arguments
         * @param name invoked macro name
         * @param callSite public invocation call site
         * @param callbackNameSpan input macro-name location for callback queries
         * @return invocation state with compact retained rows
         */
        @NotNull
        private InvocationData invocationData(@NotNull final Rows consumed,
                @NotNull final Rows[] raw,
                @NotNull final String name,
                @NotNull final Span callSite,
                @NotNull final Span callbackNameSpan) {
            final Span spelling = TokenSession.this.contiguousSpelling(consumed);
            final String text = spelling == null ? TokenSession.this.rowsText(consumed) : null;
            final int argumentEnd = this.argumentEnd(raw, callSite);
            return new InvocationData(
                    this.compactConsumed(consumed, name), raw, callSite, callbackNameSpan, spelling, text,
                    argumentEnd);
        }

        /**
         * Finds the furthest invocation-argument row in the call-site unit before row compaction.
         *
         * <p>Successful collection retains only endpoint rows. An included closer can therefore be the only retained
         * row after the macro name. Flattened provenance still needs the furthest argument row in the invoking unit to
         * classify copied arguments without altering the public invocation call site.
         *
         * @param raw collected argument rows by parameter
         * @param callSite public invocation call site
         * @return exclusive end of the furthest argument row in the call-site unit
         */
        private int argumentEnd(@NotNull final Rows[] raw, @NotNull final Span callSite) {
            int end = callSite.end();
            for (final Rows argument : raw) {
                for (int index = 0; index < argument.size(); index++) {
                    final Span location = TokenSession.this.publicLocation(argument, index);
                    if (callSite.unit().equals(location.unit())) {
                        end = Math.max(end, location.end());
                    }
                }
            }
            return end;
        }

        /**
         * Retains only the name and closing delimiter after successful collection.
         *
         * <p>The raw argument stores retain every replacement-relevant row. Keeping a second complete invocation copy
         * would otherwise make deeply nested argument collection consume quadratic live-row capacity. The two endpoint
         * rows preserve all later diagnostic, prefix, hide-set, and call-site needs.
         *
         * @param consumed complete invocation rows owned by the collector
         * @param name invoked macro name
         * @return compact endpoint rows carrying the collector's retained ownership
         */
        @NotNull
        private Rows compactConsumed(@NotNull final Rows consumed, @NotNull final String name) {
            final int retained = Math.min(2, consumed.size());
            final Rows endpoints;
            if (retained == consumed.size()) {
                endpoints = consumed;
            } else {
                endpoints = new Rows(2);
                endpoints.appendFrom(consumed, 0);
                endpoints.appendFrom(consumed, consumed.size() - 1);
            }
            TokenSession.this.addLiveRows(retained, name, publicLocation(endpoints, 0));
            return endpoints;
        }

        /**
         * Emits one rejected invocation error and releases collected argument rows.
         *
         * @param consumed complete invocation rows excluding rejected directive lines
         * @param arguments completed argument stores
         * @param currentArgument current argument store
         * @param name invoked macro name
         */
        private void emitRejectedInvocation(@NotNull final Rows consumed,
                @NotNull final List<Rows> arguments,
                @NotNull final Rows currentArgument,
                @NotNull final String name) {
            final Span callSite = TokenSession.this.invocationSpan(consumed);
            final Rows error = TokenSession.this.errorRowInvocation(consumed, callSite, name);
            try {
                TokenSession.this.emit(this, error, 0);
            } finally {
                for (final Rows argument : arguments) {
                    TokenSession.this.releaseLiveRows(argument.size());
                }
                TokenSession.this.releaseLiveRows(currentArgument.size());
            }
        }

        /**
         * Emits malformed-invocation recovery rows directly without rescanning.
         *
         * @param consumed name, opener, and all consumed rows
         */
        private void emitRecovery(@NotNull final Rows consumed) {
            for (int index = 0; index < consumed.size(); index++) {
                TokenSession.this.emit(this, consumed, index);
            }
        }

        /**
         * Reports whether a depth-one comma starts another argument slot.
         *
         * @param macro compiled function macro
         * @param completed completed argument count
         * @return whether to split
         */
        private boolean shouldSplit(@NotNull final CompiledMacro macro, final int completed) {
            return !macro.variadic() || completed < macro.namedParameters();
        }
    }

    /**
     * Creates the synthetic invocation data that owns one directive callback expansion.
     *
     * @param unit input frame containing the directive
     * @param recognized recognized directive metadata
     * @return accounted callback owner data
     */
    @NotNull
    private InvocationData directiveData(@NotNull final UnitFrame unit,
            @NotNull final DirectiveLines.Recognized recognized) {
        final DirectiveLine line = Objects.requireNonNull(recognized.line(), "directive line");
        final Rows consumed = new Rows(1);
        unit.appendOrdinal(consumed, recognized.nameOrdinal());
        this.addLiveRows(1, line.name(), line.line());
        return new InvocationData(
                consumed, new Rows[0], line.line(), line.nameSpan(), line.line(), null, line.line().end());
    }

    /**
     * Carries one authorized included unit until its handler returns an enter outcome.
     *
     * @param unit registered included unit
     * @param structural whether the unit receives an isolated macro environment
     * @param enteredBy include link used for cycle diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Enterable(@NotNull SourceUnit unit,
            boolean structural,
            @NotNull IncludeLink enteredBy) {

        /**
         * Rejects null entry metadata.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Enterable {
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(enteredBy, "enteredBy");
        }
    }

    /**
     * Owns include capabilities and cached rows produced during one handler call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class DirectiveCall {

        /**
         * Callback expansion owner used to reject retained service views.
         */
        @NotNull private final InvocationTaskBase owner;
        /**
         * Included units returned during this call.
         */
        @NotNull private final ArrayList<Enterable> enterables = new ArrayList<>();
        /**
         * Structural cached rows appended by include calls in call order.
         */
        @NotNull private final Rows pending = new Rows();
        /**
         * Whether the callback returned an outcome normally or through recoverable overflow.
         */
        private boolean returned;
        /**
         * Whether pending row ownership moved to a frame.
         */
        private boolean transferred;
        /**
         * Whether untransferred pending ownership was released.
         */
        private boolean released;

        /**
         * Creates one handler-call capability set.
         *
         * @param owner callback expansion owner
         * @throws NullPointerException if {@code owner} is {@code null}
         */
        private DirectiveCall(@NotNull final InvocationTaskBase owner) {
            this.owner = Objects.requireNonNull(owner, "owner");
        }

        /**
         * Finds an entry by source-unit identity.
         *
         * @param unit handler-returned unit
         * @return matching capability, or {@code null}
         * @throws NullPointerException if {@code unit} is {@code null}
         */
        @Nullable
        private Enterable find(@NotNull final SourceUnit unit) {
            Objects.requireNonNull(unit, "unit");
            for (final Enterable enterable : this.enterables) {
                if (enterable.unit() == unit) {
                    return enterable;
                }
            }
            return null;
        }

        /**
         * Transfers pending rows to normal frame ownership.
         *
         * @return pending row store, possibly empty
         * @throws IllegalStateException if ownership was already settled
         */
        @NotNull
        private Rows transferPending() {
            if (this.transferred || this.released) {
                throw new IllegalStateException("directive pending rows are already settled");
            }
            this.transferred = true;
            return this.pending;
        }

        /**
         * Releases pending row accounting when the handler cannot transfer it.
         */
        private void releasePending() {
            if (!this.transferred && !this.released) {
                this.released = true;
                TokenSession.this.releaseLiveRows(this.pending.size());
            }
        }
    }

    /**
     * Carries a handler outcome together with include capabilities created by that call.
     *
     * @param outcome non-null handler outcome
     * @param call completed handler call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DirectiveInvocation(@NotNull DirectiveOutcome outcome,
            @NotNull DirectiveCall call) {

        /**
         * Rejects null invocation components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private DirectiveInvocation {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(call, "call");
        }
    }

    /**
     * Tracks whether directives encountered while collecting one invocation rejected it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Collector {

        /**
         * Public macro-name span used as the rejection diagnostic's secondary label.
         */
        @NotNull private final Span nameSpan;
        /**
         * Whether one encountered directive has rejected the invocation.
         */
        private boolean rejected;

        /**
         * Creates collection state for one invocation.
         *
         * @param nameSpan public macro-name span
         * @throws NullPointerException if {@code nameSpan} is {@code null}
         */
        private Collector(@NotNull final Span nameSpan) {
            this.nameSpan = Objects.requireNonNull(nameSpan, "nameSpan");
        }
    }

    /**
     * Owns bounded expansion performed by one directive handler or condition evaluator.
     *
     * <p>The task is never placed on the session task stack. Its retained name row exists only to give the common
     * invocation-limit machinery a complete owner and is released when the callback ends.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class DirectiveTask extends InvocationTaskBase {

        /**
         * Creates one callback expansion owner.
         *
         * @param parent scan that encountered the directive
         * @param unit input frame containing the directive
         * @param recognized recognized directive metadata
         */
        private DirectiveTask(@NotNull final ScanTask parent,
                @NotNull final UnitFrame unit,
                @NotNull final DirectiveLines.Recognized recognized) {
            super(parent, TokenSession.this.directiveData(unit, recognized),
                    Objects.requireNonNull(recognized.line(), "directive line").name(),
                    0, 0, TokenSession.this.frames.size(), -1);
        }

        /**
         * Rejects task-stack execution because directive callbacks run synchronously.
         */
        @Override
        public void step() {
            throw new AssertionError("directive task must not be scheduled");
        }

        /**
         * Releases no state beyond the common synthetic name row.
         */
        @Override
        protected void releaseAdditional() {
        }
    }

    /**
     * Adapts token expression evaluation and defined-family checks to the conditional stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class TokenConditionalHost implements ConditionalHost {

        /**
         * Creates the stateless session-bound adapter.
         */
        private TokenConditionalHost() {
        }

        /**
         * Evaluates one active expression condition with callback-scoped token services.
         *
         * @param line active conditional line
         * @return the evaluator result, or an invalid result after recoverable overflow
         * @throws NullPointerException if {@code line} or the evaluator result is {@code null}
         * @throws IllegalArgumentException if {@code line} is not the active conditional
         */
        @NotNull
        @Override
        public Condition evaluate(@NotNull final DirectiveLine line) {
            Objects.requireNonNull(line, "line");
            final UnitFrame unit = Objects.requireNonNull(
                    TokenSession.this.conditionalUnit, "conditionalUnit");
            final DirectiveLines.Recognized recognized = Objects.requireNonNull(
                    TokenSession.this.conditionalDirective, "conditionalDirective");
            final ScanTask scan = Objects.requireNonNull(
                    TokenSession.this.conditionalScan, "conditionalScan");
            if (recognized.line() != line) {
                throw new IllegalArgumentException("line is not the conditional currently evaluated");
            }
            final DirectiveTask task = new DirectiveTask(scan, unit, recognized);
            final CallbackState state = new CallbackState(task, CallbackKind.CONDITION, unit, recognized);
            final CallbackContext context = new CallbackContext(TokenSession.this, state);
            try {
                final Condition condition = Objects.requireNonNull(
                        Objects.requireNonNull(TokenSession.this.config.conditionEvaluator(), "conditionEvaluator")
                                .evaluate(context, line),
                        "condition");
                TokenSession.this.ensureRunning();
                if (TokenSession.this.overflowOwner == task) {
                    throw TokenSession.this.overflowSignal;
                }
                if (condition instanceof final Condition.Invalid invalid) {
                    TokenSession.this.recordProof(invalid.proof());
                }
                return condition;
            } catch (final RunSignal signal) {
                if (signal != TokenSession.this.overflowSignal
                        || TokenSession.this.overflowOwner != task) {
                    throw signal;
                }
                TokenSession.this.overflowOwner = null;
                final ErrorReported proof = Objects.requireNonNull(
                        TokenSession.this.diagnostics.findErrorProof(), "condition overflow proof");
                return new Condition.Invalid(proof);
            } finally {
                context.invalidate();
                task.releaseRetained();
            }
        }

        /**
         * Parses one identifier token and tests the current macro environment.
         *
         * <p>Kept in step with {@code TextSession.Host.isDefined}; each host adapts the same conditional contract to
         * its engine's token or text representation.
         *
         * @param line active defined-family conditional line
         * @return true, false, or an invalid result after a reported malformed argument
         * @throws NullPointerException if {@code line} is {@code null}
         * @throws IllegalArgumentException if {@code line} is not the active conditional
         */
        @NotNull
        @Override
        public Condition isDefined(@NotNull final DirectiveLine line) {
            Objects.requireNonNull(line, "line");
            final UnitFrame unit = Objects.requireNonNull(
                    TokenSession.this.conditionalUnit, "conditionalUnit");
            final DirectiveLines.Recognized recognized = Objects.requireNonNull(
                    TokenSession.this.conditionalDirective, "conditionalDirective");
            if (recognized.line() != line) {
                throw new IllegalArgumentException("line is not the conditional currently evaluated");
            }
            if (recognized.firstArgumentOrdinal() > recognized.lastOrdinal()) {
                return this.invalidDefined(line, line.nameSpan());
            }
            final int firstRaw = unit.significant[recognized.firstArgumentOrdinal()];
            if (!TokenSession.this.config.identifiers().contains(unit.tokens.kind(firstRaw))) {
                return this.invalidDefined(line, unit.unit.span(
                        unit.tokens.start(firstRaw), unit.tokens.end(firstRaw)));
            }
            if (recognized.firstArgumentOrdinal() < recognized.lastOrdinal()) {
                final int extraRaw = unit.significant[recognized.firstArgumentOrdinal() + 1];
                final int lastRaw = unit.significant[recognized.lastOrdinal()];
                TokenSession.this.recordProof(TokenSession.this.diagnostics.report(
                        PreprocessCodes.EXTRA_DIRECTIVE_TEXT,
                        unit.unit.span(unit.tokens.start(extraRaw), unit.tokens.end(lastRaw)),
                        Arg.keyword("directive", line.name())));
            }
            return Condition.of(TokenSession.this.scope.lookup(unit.tokens.text(firstRaw)) != null);
        }

        /**
         * Reports extra significant tokens after an active {@code else} or {@code endif}.
         *
         * @param line line carrying extra text
         */
        @Override
        public void extraArgument(@NotNull final DirectiveLine line) {
            TokenSession.this.recordProof(TokenSession.this.diagnostics.report(
                    PreprocessCodes.EXTRA_DIRECTIVE_TEXT, line.argument(),
                    Arg.keyword("directive", line.name())));
        }

        /**
         * Reports the common malformed defined-family argument.
         *
         * @param line conditional line
         * @param anchor malformed argument anchor
         * @return invalid condition carrying the emitted proof
         */
        @NotNull
        private Condition invalidDefined(@NotNull final DirectiveLine line,
                @NotNull final Span anchor) {
            final ErrorReported proof = TokenSession.this.diagnostics.error(
                    PreprocessCodes.DIRECTIVE_EXPECTS, anchor,
                    Arg.keyword("directive", line.name()),
                    Arg.text("expected", "a macro name"));
            TokenSession.this.recordProof(proof);
            return new Condition.Invalid(proof);
        }
    }

    /**
     * Stores state shared by declarative and procedural invocation tasks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private abstract static class InvocationTaskBase implements Task {

        /**
         * Parent scan receiving rescanned output.
         */
        @NotNull
        final ScanTask parent;
        /**
         * Collected invocation data.
         */
        @NotNull
        final InvocationData data;
        /**
         * Stable invoked name.
         */
        @NotNull
        final String name;
        /**
         * Prosser invocation hide set.
         */
        final int invocationHideSet;
        /**
         * Produced-row depth.
         */
        final int unitDepth;
        /**
         * Frame count before child work.
         */
        final int frameCount;
        /**
         * This task's stack index.
         */
        final int taskIndex;
        /**
         * Callback output rows, used by procedural macro callbacks.
         */
        @NotNull
        final Rows outputRows = new Rows();
        /**
         * Callback output provenance, used by procedural macro callbacks.
         */
        @NotNull
        final ArrayList<EmittedOrigin> origins = new ArrayList<>();
        /**
         * Cumulative rows produced for this invocation.
         */
        long produced;
        /**
         * Whether AN0482 has already been reported.
         */
        boolean overflowReported;
        /**
         * Whether retained state has been released.
         */
        private boolean released;

        /**
         * Creates common invocation state.
         *
         * @param parent parent scanner
         * @param data collected invocation
         * @param name invoked name
         * @param invocationHideSet invocation hide set
         * @param unitDepth output depth
         * @param frameCount retained frame count
         * @param taskIndex task stack index
         */
        private InvocationTaskBase(@NotNull final ScanTask parent,
                @NotNull final InvocationData data,
                @NotNull final String name,
                final int invocationHideSet,
                final int unitDepth,
                final int frameCount,
                final int taskIndex) {
            this.parent = parent;
            this.data = data;
            this.name = name;
            this.invocationHideSet = invocationHideSet;
            this.unitDepth = unitDepth;
            this.frameCount = frameCount;
            this.taskIndex = taskIndex;
        }

        /**
         * Releases collected rows and subclass-specific retained state exactly once.
         */
        final void releaseRetained() {
            if (this.released) {
                return;
            }
            this.released = true;
            this.data.release();
            this.releaseAdditional();
        }

        /**
         * Releases retained state owned only by the concrete invocation kind.
         */
        abstract void releaseAdditional();

        /**
         * Releases retained state during a forced task-stack unwind.
         */
        @Override
        public final void discard() {
            this.releaseRetained();
        }
    }

    /**
     * Pre-expands arguments, substitutes, records provenance, and schedules declarative rescanning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class InvocationTask extends InvocationTaskBase {

        /**
         * Compiled declarative macro.
         */
        @NotNull
        private final CompiledMacro macro;
        /**
         * Expanded argument rows by parameter.
         */
        @NotNull
        private final Rows[] expanded;
        /**
         * Next index in {@link CompiledMacro#expandOrder()}.
         */
        private int nextExpansion;
        /**
         * Whether a child pre-expansion scan is in progress.
         */
        private boolean waiting;
        /**
         * Whether expanded rows still contribute to the live-row count.
         */
        private boolean expandedAccounted = true;
        /**
         * Whether AN0443 has already been reported.
         */
        private boolean pasteReported;

        /**
         * Creates one declarative invocation task.
         *
         * @param parent parent scanner
         * @param data collected invocation
         * @param macro compiled macro
         * @param invocationHideSet invocation hide set
         * @param unitDepth output depth
         * @param frameCount retained frame count
         * @param taskIndex this task's stack index
         */
        private InvocationTask(@NotNull final ScanTask parent,
                @NotNull final InvocationData data,
                @NotNull final CompiledMacro macro,
                final int invocationHideSet,
                final int unitDepth,
                final int frameCount,
                final int taskIndex) {
            super(parent, data, macro.definition().name(), invocationHideSet, unitDepth, frameCount, taskIndex);
            this.macro = macro;
            this.expanded = new Rows[macro.parameterCount()];
        }

        /**
         * Executes one declarative invocation phase.
         */
        @Override
        public void step() {
            if (this.waiting) {
                this.waiting = false;
                TokenSession.this.activePreexpansions--;
                this.nextExpansion++;
            }
            final int[] order = this.macro.expandOrder();
            if (this.nextExpansion < order.length) {
                if (this.nextExpansion == 0) {
                    this.data.releaseRawRows();
                }
                final int parameter = order[this.nextExpansion];
                final Rows sink = new Rows();
                this.expanded[parameter] = sink;
                final int base = TokenSession.this.frames.size();
                TokenSession.this.frames.add(new RowsFrame(this.data.raw[parameter], false));
                TokenSession.this.activePreexpansions++;
                TokenSession.this.tasks.add(new ScanTask(sink, base, this, true, false));
                this.waiting = true;
                return;
            }
            this.releaseExpandedRows();
            final InvocationTask previous = TokenSession.this.producingInvocation;
            TokenSession.this.producingInvocation = this;
            final Rows substituted;
            try {
                substituted = Substitution.substitute(
                        TokenSession.this, this.macro, this.data.raw, this.expanded, this.data.callSite);
            } finally {
                TokenSession.this.producingInvocation = previous;
            }
            TokenSession.this.finishInvocation(this, substituted, null);
            TokenSession.this.tasks.removeLast();
            this.releaseRetained();
            if (substituted.size() > 0) {
                TokenSession.this.frames.add(new RowsFrame(substituted, true));
            }
        }

        /**
         * Releases expanded-row accounting before substitution takes ownership of its final rows.
         *
         * <p>Expanded arguments remain readable through substitution, but copying one into the result must not make a
         * valid single-use parameter appear as two independent retained outputs.
         */
        private void releaseExpandedRows() {
            if (!this.expandedAccounted) {
                return;
            }
            this.expandedAccounted = false;
            for (final Rows rows : this.expanded) {
                if (rows != null) {
                    TokenSession.this.releaseLiveRows(rows.size());
                }
            }
        }

        /**
         * Releases pre-expanded argument rows.
         */
        @Override
        protected void releaseAdditional() {
            if (this.waiting) {
                this.waiting = false;
                TokenSession.this.activePreexpansions--;
            }
            this.releaseExpandedRows();
        }
    }

    /**
     * Invokes one procedural callback and schedules its successful output for rescanning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class ProceduralInvocationTask extends InvocationTaskBase {

        /**
         * Procedural implementation.
         */
        @NotNull
        private final ProceduralMacro macro;
        /**
         * Whether callback output ownership moved to an expansion frame.
         */
        private boolean outputTransferred;

        /**
         * Creates one procedural invocation task.
         *
         * @param parent parent scanner
         * @param data collected invocation
         * @param macro callback implementation
         * @param name invoked name
         * @param invocationHideSet invocation hide set
         * @param unitDepth output depth
         * @param frameCount retained frame count
         * @param taskIndex this task's stack index
         */
        private ProceduralInvocationTask(@NotNull final ScanTask parent,
                @NotNull final InvocationData data,
                @NotNull final ProceduralMacro macro,
                @NotNull final String name,
                final int invocationHideSet,
                final int unitDepth,
                final int frameCount,
                final int taskIndex) {
            super(parent, data, name, invocationHideSet, unitDepth, frameCount, taskIndex);
            this.macro = macro;
        }

        /**
         * Executes the procedural callback exactly once.
         */
        @Override
        public void step() {
            final CallbackState state = new CallbackState(this, CallbackKind.MACRO, null, null);
            final CallbackContext context = new CallbackContext(TokenSession.this, state);
            final CallbackInvocation invocation = new CallbackInvocation(TokenSession.this, state, context);
            final CallbackEmitter emitter = new CallbackEmitter(TokenSession.this, state, context);
            final MacroResult result;
            try {
                result = Objects.requireNonNull(this.macro.expand(invocation, emitter), "result");
            } finally {
                invocation.invalidate();
                emitter.invalidate();
                context.invalidate();
            }
            TokenSession.this.ensureRunning();
            if (TokenSession.this.overflowOwner == this) {
                throw TokenSession.this.overflowSignal;
            }
            if (result instanceof final MacroResult.Failed failed) {
                TokenSession.this.recordProof(failed.proof());
                final Rows error = TokenSession.this.errorRow(this.data, this.name);
                TokenSession.this.tasks.removeLast();
                this.releaseRetained();
                TokenSession.this.emit(this.parent, error, 0);
                return;
            }
            TokenSession.this.finishInvocation(this, this.outputRows, this.origins);
            TokenSession.this.tasks.removeLast();
            this.outputTransferred = true;
            this.releaseRetained();
            if (this.outputRows.size() > 0) {
                TokenSession.this.frames.add(new RowsFrame(this.outputRows, true));
            }
        }

        /**
         * Releases callback output unless it has moved to an expansion frame.
         */
        @Override
        protected void releaseAdditional() {
            if (!this.outputTransferred) {
                TokenSession.this.releaseLiveRows(this.outputRows.size());
            }
        }
    }

    /**
     * Reads significant tokens from one root or included input unit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class UnitFrame implements InputFrame {

        /**
         * Source unit owned by this input frame.
         */
        @NotNull
        private final SourceUnit unit;
        /**
         * Complete tokenization of {@link #unit}.
         */
        @NotNull
        private final TokenBuffer tokens;
        /**
         * Significant raw token indices.
         */
        @NotNull
        private final int[] significant;
        /**
         * Logical-line starts parallel to {@link #significant}.
         */
        @NotNull
        private final boolean[] lineStarts;
        /**
         * Session-local source sequence.
         */
        private final int sequence;
        /**
         * Include link that entered this unit, or {@code null} for the root.
         */
        @Nullable
        private final IncludeLink enteredBy;
        /**
         * Per-unit textual include-guard detector.
         */
        @NotNull
        private final GuardTracker guard;
        /**
         * Whether this unit uses structural include semantics.
         */
        private final boolean structural;
        /**
         * Saved enclosing environment for a structural unit, or {@code null}.
         */
        @Nullable
        private final SessionScope.EnvironmentState savedEnvironment;
        /**
         * Final-output row count before this structural unit entered.
         */
        private final int outputStart;
        /**
         * Whether the unit entered while macro arguments were being collected.
         */
        private final boolean enteredWhileCollecting;
        /**
         * Pending line remaps committed once at unit exit.
         */
        @NotNull
        private final ArrayList<LineRemap> remaps = new ArrayList<>();
        /**
         * Current significant ordinal.
         */
        private int cursor;
        /**
         * Next raw token whose diagnostics have not been attributed.
         */
        private int nextDiagnosticToken;
        /**
         * Whether lexer diagnostics have been fully queued.
         */
        private boolean finished;
        /**
         * Whether pending remaps have been committed.
         */
        private boolean remapsCommitted;
        /**
         * Whether structural environment restoration has run.
         */
        private boolean environmentRestored;

        /**
         * Indexes one input unit's significant tokens and logical-line starts.
         *
         * @param unit source unit
         * @param tokens complete tokenization of the same unit
         * @param enteredBy include link that entered the unit, or {@code null}
         * @param structural whether structural include semantics apply
         * @param savedEnvironment enclosing environment for structural entry, or {@code null}
         * @param outputStart final-output size before entry
         * @param enteredWhileCollecting whether entry happened during argument collection
         * @throws NullPointerException if a required argument is {@code null}
         * @throws IllegalArgumentException if the token buffer belongs to another unit
         */
        private UnitFrame(@NotNull final SourceUnit unit,
                @NotNull final TokenBuffer tokens,
                @Nullable final IncludeLink enteredBy,
                final boolean structural,
                @Nullable final SessionScope.EnvironmentState savedEnvironment,
                final int outputStart,
                final boolean enteredWhileCollecting) {
            this.unit = Objects.requireNonNull(unit, "unit");
            this.tokens = Objects.requireNonNull(tokens, "tokens");
            this.enteredBy = enteredBy;
            this.structural = structural;
            this.savedEnvironment = savedEnvironment;
            this.outputStart = outputStart;
            this.enteredWhileCollecting = enteredWhileCollecting;
            this.guard = TokenSession.this.newGuardTracker(structural);
            if (tokens.unit() != unit) {
                throw new IllegalArgumentException("token buffer belongs to another source unit");
            }
            if (structural != (savedEnvironment != null)) {
                throw new IllegalArgumentException("structural unit environment state is inconsistent");
            }
            final int[] indexed = new int[tokens.size() - 1];
            int count = 0;
            for (int index = 0; index < tokens.size() - 1; index++) {
                TokenSession.this.rowOperation(unit.span(tokens.start(index), tokens.end(index)));
                if (!tokens.kind(index).isTrivia()) {
                    indexed[count++] = index;
                }
            }
            this.significant = Arrays.copyOf(indexed, count);
            this.sequence = TokenSession.this.freshSequence();
            this.lineStarts = TokenSession.this.config.directiveSyntax() == null
                    ? new boolean[count]
                    : DirectiveLines.logicalLineStarts(
                            tokens, this.significant,
                            TokenSession.this.config.directiveSyntax().spliceTrivia(),
                            TokenSession.this.cancellation);
        }

        /**
         * Returns the directive beginning at the cursor.
         *
         * @return recognized directive, or {@code null}
         */
        @Nullable
        private DirectiveLines.Recognized recognizeCurrent() {
            final TokenDirectiveSyntax syntax = TokenSession.this.config.directiveSyntax();
            if (syntax == null || this.cursor >= this.significant.length || !this.isDirectiveStart(this.cursor)) {
                return null;
            }
            return DirectiveLines.recognize(
                    this.tokens, this.significant, this.lineStarts, this.cursor, syntax,
                    TokenSession.this.cancellation);
        }

        /**
         * Tests a significant ordinal without constructing its directive line.
         *
         * @param ordinal significant ordinal
         * @return whether it starts a directive
         */
        private boolean isDirectiveStart(final int ordinal) {
            final TokenDirectiveSyntax syntax = TokenSession.this.config.directiveSyntax();
            return syntax != null && ordinal < this.significant.length && this.lineStarts[ordinal]
                    && this.tokens.kind(this.significant[ordinal]) == syntax.introducer();
        }

        /**
         * Returns one lookahead kind without crossing a directive boundary.
         *
         * @param offset logical offset
         * @return kind id, or {@code -1} at a boundary or end
         */
        private int kindBeforeDirective(final int offset) {
            if (offset < 0) {
                return -1;
            }
            for (int delta = 0; delta <= offset; delta++) {
                final int ordinal = this.cursor + delta;
                if (ordinal >= this.significant.length || this.isDirectiveStart(ordinal)) {
                    return -1;
                }
            }
            return this.tokens.kindId(this.significant[this.cursor + offset]);
        }

        /**
         * Queues diagnostics through one raw token index exactly once.
         *
         * @param inclusive last raw token to queue
         */
        private void queueDiagnosticsThrough(final int inclusive) {
            final int end = Math.min(inclusive, this.tokens.size() - 1);
            while (this.nextDiagnosticToken <= end) {
                TokenSession.this.pendingDiagnostics.addAll(this.tokens.diagnostics(this.nextDiagnosticToken));
                this.nextDiagnosticToken++;
            }
        }

        /**
         * Drops diagnostics through one raw token while skipping inactive input.
         *
         * @param inclusive last raw token to discard
         */
        private void dropDiagnosticsThrough(final int inclusive) {
            this.nextDiagnosticToken = Math.max(
                    this.nextDiagnosticToken, Math.min(inclusive + 1, this.tokens.size()));
        }

        /**
         * Returns the number of remaining significant rows.
         *
         * @return remaining significant row count
         */
        @Override
        public int remaining() {
            return this.significant.length - this.cursor;
        }

        /**
         * Returns one lookahead kind.
         *
         * @param offset logical lookahead
         * @return kind id
         */
        @Override
        public int kindAt(final int offset) {
            return this.tokens.kindId(this.significant[this.cursor + offset]);
        }

        /**
         * Appends one significant ordinal as an input row.
         *
         * @param destination destination rows
         * @param ordinal significant ordinal
         */
        private void appendOrdinal(@NotNull final Rows destination, final int ordinal) {
            final int raw = this.significant[ordinal];
            final int auxiliary = (ordinal > 0
                    && (this.tokens.flags(this.significant[ordinal - 1])
                    & TokenFlags.JOINT_WITH_NEXT) == 0 ? Rows.SPACE_BEFORE : 0) | Rows.ALL_ARGUMENT;
            destination.append(
                    this.tokens.kindId(raw),
                    this.tokens.flags(raw) & RETAINED_FLAGS,
                    auxiliary, 0, 0,
                    this.unit.id().index(), this.tokens.start(raw), this.tokens.end(raw),
                    this.unit.id().index(), this.tokens.start(raw), this.tokens.end(raw),
                    this.sequence, ordinal);
        }

        /**
         * Appends the current row to a destination.
         *
         * @param destination destination rows
         */
        @Override
        public void appendCurrent(@NotNull final Rows destination) {
            this.appendOrdinal(destination, this.cursor);
        }

        /**
         * Advances and queues diagnostics through the consumed raw token.
         */
        @Override
        public void advance() {
            final int raw = this.significant[this.cursor];
            this.queueDiagnosticsThrough(raw);
            TokenSession.this.output.extendGroup(this.unit, this.tokens.end(raw));
            this.cursor++;
        }

        /**
         * Queues remaining unit diagnostics exactly once.
         */
        @Override
        public void finish() {
            if (!this.finished) {
                this.finished = true;
                this.queueDiagnosticsThrough(this.tokens.size() - 1);
            }
        }

        /**
         * Commits pending line remaps exactly once.
         */
        private void commitRemaps() {
            if (!this.remapsCommitted && !this.remaps.isEmpty()) {
                this.remapsCommitted = true;
                TokenSession.this.sources.setLineRemaps(this.unit.id(), this.remaps);
            }
        }

        /**
         * Restores a structural unit's enclosing macro environment exactly once.
         */
        private void restoreEnvironment() {
            if (this.structural && !this.environmentRestored) {
                this.environmentRestored = true;
                TokenSession.this.scope.restoreIsolated(
                        Objects.requireNonNull(this.savedEnvironment, "savedEnvironment"));
            }
        }
    }

    /**
     * Reads tokens from an existing row store.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class RowsFrame implements InputFrame {

        /**
         * Source rows.
         */
        @NotNull
        private final Rows rows;
        /**
         * Whether exhaustion releases the source rows.
         */
        private final boolean owned;
        /**
         * Current row index.
         */
        private int cursor;
        /**
         * Whether the release hook ran.
         */
        private boolean finished;

        /**
         * Creates one rows frame.
         *
         * @param rows source rows
         * @param owned whether the frame owns and releases the rows
         */
        private RowsFrame(@NotNull final Rows rows, final boolean owned) {
            this.rows = rows;
            this.owned = owned;
        }

        /**
         * Returns the number of remaining rows.
         *
         * @return remaining row count
         */
        @Override
        public int remaining() {
            return this.rows.size() - this.cursor;
        }

        /**
         * Returns one lookahead kind.
         *
         * @param offset logical lookahead
         * @return kind id
         */
        @Override
        public int kindAt(final int offset) {
            return this.rows.kind(this.cursor + offset);
        }

        /**
         * Appends the current row to a destination.
         *
         * @param destination destination rows
         */
        @Override
        public void appendCurrent(@NotNull final Rows destination) {
            destination.appendFrom(this.rows, this.cursor);
        }

        /**
         * Advances the source cursor.
         */
        @Override
        public void advance() {
            this.cursor++;
        }

        /**
         * Releases owned rows at exhaustion.
         */
        @Override
        public void finish() {
            if (!this.finished && this.owned) {
                this.finished = true;
                TokenSession.this.releaseLiveRows(this.rows.size());
            }
        }
    }

    /**
     * Provides one logical input segment to an iterative scanner.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface InputFrame {
        /**
         * Returns the number of unconsumed logical rows.
         *
         * @return remaining logical row count
         */
        int remaining();

        /**
         * Returns one lookahead kind.
         *
         * @param offset logical lookahead offset
         * @return registry-local kind id
         */
        int kindAt(final int offset);

        /**
         * Appends the current row to a destination.
         *
         * @param destination destination rows
         */
        void appendCurrent(@NotNull final Rows destination);

        /**
         * Advances one row.
         */
        void advance();

        /**
         * Runs one exhaustion or forced-removal hook.
         */
        void finish();
    }

    /**
     * Distinguishes procedural macro, directive-handler, and condition-evaluator callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum CallbackKind {
        /**
         * Procedural macro callback.
         */
        MACRO,
        /**
         * Registered directive handler.
         */
        DIRECTIVE,
        /**
         * Conditional evaluator or host callback.
         */
        CONDITION
    }

    /**
     * Identifies one active callback to its package-local view implementations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class CallbackState {

        /**
         * Expansion owner used for limits and callback re-entry.
         */
        @NotNull private final InvocationTaskBase owner;
        /**
         * Callback capability kind.
         */
        @NotNull
        private final CallbackKind kind;
        /**
         * Input frame owning a directive callback, or {@code null}.
         */
        @Nullable
        private final UnitFrame unit;
        /**
         * Recognized directive metadata, or {@code null}.
         */
        @Nullable private final DirectiveLines.Recognized directive;

        /**
         * Creates one state handle.
         *
         * @param owner expansion owner
         * @param kind callback capability kind
         * @param unit directive input frame, or {@code null}
         * @param directive recognized directive, or {@code null}
         */
        private CallbackState(@NotNull final InvocationTaskBase owner,
                @NotNull final CallbackKind kind,
                @Nullable final UnitFrame unit,
                @Nullable final DirectiveLines.Recognized directive) {
            this.owner = owner;
            this.kind = kind;
            this.unit = unit;
            this.directive = directive;
        }
    }

    /**
     * Stores the origin semantics of one token emitted by a procedural callback.
     *
     * @param role copied role, or synthesized for a spelled row
     * @param spelled whether the row uses its scratch spelling
     * @param resolvedAt optional resolution override
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EmittedOrigin(@NotNull SegmentRole role,
            boolean spelled,
            @Nullable Span resolvedAt) {
    }

    /**
     * Stores one collected invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class InvocationData {

        /**
         * Name through closer rows.
         */
        @NotNull
        private final Rows consumed;
        /**
         * Raw argument rows by parameter index.
         */
        @NotNull
        private final Rows[] raw;
        /**
         * Public invocation call site.
         */
        @NotNull
        private final Span callSite;
        /**
         * Input location used by callback source-position queries.
         */
        @NotNull
        private final Span callbackNameSpan;
        /**
         * Complete invocation spelling when one ordered source span represents it.
         */
        @Nullable
        private final Span errorSpelling;
        /**
         * Complete invocation spelling for a mixed-source invocation, or {@code null} when a span suffices.
         */
        @Nullable
        private final String errorText;
        /**
         * Furthest argument offset in the call-site unit, captured before invocation row compaction.
         */
        private final int argumentEnd;
        /**
         * Whether raw arguments no longer count as separately retained working rows.
         */
        private boolean rawReleased;
        /**
         * Whether accounted rows have been released.
         */
        private boolean released;

        /**
         * Creates one invocation data holder.
         *
         * @param consumed name through closer
         * @param raw raw arguments
         * @param callSite public call site
         * @param callbackNameSpan input macro-name location for callback queries
         * @param errorSpelling complete ordered spelling span, or {@code null}
         * @param errorText complete mixed-source spelling, or {@code null}
         * @param argumentEnd furthest argument offset in the call-site unit before compaction
         */
        private InvocationData(@NotNull final Rows consumed,
                @NotNull final Rows[] raw,
                @NotNull final Span callSite,
                @NotNull final Span callbackNameSpan,
                @Nullable final Span errorSpelling,
                @Nullable final String errorText,
                final int argumentEnd) {
            this.consumed = consumed;
            this.raw = raw;
            this.callSite = callSite;
            this.callbackNameSpan = callbackNameSpan;
            this.errorSpelling = errorSpelling;
            this.errorText = errorText;
            this.argumentEnd = argumentEnd;
        }

        /**
         * Creates object-like invocation data by copying its name row.
         *
         * @param name one-row name store
         */
        private InvocationData(@NotNull final Rows name) {
            this.consumed = new Rows(1);
            this.consumed.appendFrom(name, 0);
            this.raw = new Rows[0];
            this.callSite = publicLocation(name, 0);
            this.callbackNameSpan = rowLocation(name, 0);
            this.errorSpelling = Span.of(
                    name.spellingUnit(0), name.spellingStart(0), name.spellingEnd(0));
            this.errorText = null;
            this.argumentEnd = this.callSite.end();
        }

        /**
         * Transfers raw-argument accounting to the pre-expansion and substitution phases.
         *
         * <p>The rows remain readable for stringizing and pasting, but their source storage is no longer an independent
         * output buffer once an isolated pre-expansion begins. Counting both copies would reject a valid identity
         * expansion before its final-output limit is reached.
         */
        private void releaseRawRows() {
            if (this.rawReleased) {
                return;
            }
            this.rawReleased = true;
            for (final Rows rows : this.raw) {
                TokenSession.this.releaseLiveRows(rows.size());
            }
        }

        /**
         * Releases retained rows exactly once.
         */
        private void release() {
            if (this.released) {
                return;
            }
            this.released = true;
            TokenSession.this.releaseLiveRows(this.consumed.size());
            this.releaseRawRows();
        }
    }

    /**
     * Computes one public call-site span from complete collected invocation rows.
     *
     * <p>Whitespace and comments are intentionally absent from rows, so reconstructing text from their spellings cannot
     * prove a physical call site. Every collected public location must instead remain ordered in one source sequence;
     * independently sourced rows then cause the precise name span to remain the only truthful anchor.
     *
     * @param consumed complete name-through-closer rows
     * @return complete ordered call site, or the name span when no physical source range represents it
     */
    @NotNull
    private Span invocationSpan(@NotNull final Rows consumed) {
        final Span nameSpan = publicLocation(consumed, 0);
        final int sequence = consumed.sourceSequence(0);
        int previousSourceIndex = consumed.sourceIndex(0);
        int previousEnd = nameSpan.end();
        for (int index = 1; index < consumed.size(); index++) {
            final Span span = publicLocation(consumed, index);
            if (sequence < 0
                    || consumed.sourceSequence(index) != sequence
                    || consumed.sourceIndex(index) != previousSourceIndex + 1
                    || !nameSpan.unit().equals(span.unit())
                    || span.start() < previousEnd) {
                return nameSpan;
            }
            previousSourceIndex = consumed.sourceIndex(index);
            previousEnd = span.end();
        }
        return Span.of(nameSpan.unit(), nameSpan.start(), previousEnd);
    }
}

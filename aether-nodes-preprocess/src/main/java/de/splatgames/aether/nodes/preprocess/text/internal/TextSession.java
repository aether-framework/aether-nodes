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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.DirectiveOccurrence;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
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
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.include.TextualCyclePolicy;
import de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting;
import de.splatgames.aether.nodes.preprocess.internal.PreprocessReporting.IncludeLink;
import de.splatgames.aether.nodes.preprocess.internal.RunSupport;
import de.splatgames.aether.nodes.preprocess.text.ExpandedText;
import de.splatgames.aether.nodes.preprocess.text.LineStructure;
import de.splatgames.aether.nodes.preprocess.text.ProceduralTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextMacroTable;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Executes one single-threaded textual preprocessing run with explicit unit and expansion work stacks.
 *
 * <p>Input-shaped work never recurses on the Java stack. The only supported re-entry comes from a user callback calling
 * context expansion, which is capped at 64 levels. Session-private stackless signals unwind sticky aborts through user
 * callbacks even when several engine layers are active.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TextSession {

    /**
     * Number of scanned UTF-16 units between cancellation and budget polls.
     */
    private static final long SCAN_POLL_INTERVAL = 65_536L;

    /**
     * Number of skipped physical lines between cancellation and budget polls.
     */
    private static final int SKIPPED_LINE_POLL_INTERVAL = 1_024;

    /**
     * Maximum callback-driven nested context expansion depth.
     */
    private static final int MAX_EXPAND_REENTRANCY = 64;

    /**
     * Stable unit name fragment for character-count diagnostics.
     */
    @NotNull
    private static final String CHARACTERS = "characters";

    /**
     * Stores immutable engine configuration.
     */
    @NotNull
    private final TextEngineConfig config;

    /**
     * Stores the caller request.
     */
    @NotNull
    private final PreprocessRequest request;

    /**
     * Stores the root source unit.
     */
    @NotNull
    private final SourceUnit root;

    /**
     * Stores the run source map.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Stores the open diagnostics collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Stores the resolver snapshot used for the whole run.
     */
    @NotNull
    private final ResourceSnapshot snapshot;

    /**
     * Stores caller and budget cancellation combined for the run.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Stores the optional external budget.
     */
    @Nullable
    private final Budget budget;

    /**
     * Stores the immutable predefined macro table.
     */
    @NotNull
    private final TextMacroTable predefined;

    /**
     * Stores the mutable root environment.
     */
    @NotNull
    private final Map<String, TextMacro> rootEnvironment;

    /**
     * Stores the environment currently visible to callbacks and expansion.
     */
    @NotNull
    private Map<String, TextMacro> currentEnvironment;

    /**
     * Stores the complete output before registration as one assembly unit.
     */
    @NotNull
    private final OutputSinks.Buffer assembly = new OutputSinks.Buffer();

    /**
     * Stores the shared total-output counter and limit.
     */
    @NotNull
    private final Counter assemblyCounter;

    /**
     * Stores entered source-unit frames from root to current.
     */
    @NotNull
    private final ArrayList<UnitFrame> units = new ArrayList<>();

    /**
     * Stores textual once marks by canonical resource identity.
     */
    @NotNull
    private final Set<ResourceId> once = new HashSet<>();

    /**
     * Stores completed textual include guards by canonical resource identity.
     */
    @NotNull
    private final Map<ResourceId, String> guards = new HashMap<>();

    /**
     * Stores structural output by canonical resource identity for this run.
     */
    @NotNull
    private final Map<ResourceId, CachedInclude> structuralCache = new HashMap<>();

    /**
     * Stores active macro-name paint reference counts.
     */
    @NotNull
    private final Map<String, Integer> paint = new HashMap<>();

    /**
     * Stores report metadata in processing order.
     */
    @NotNull
    private final PreprocessReport.Builder report = PreprocessReport.builder();

    /**
     * Stores the generic conditional state machine when configured.
     */
    @Nullable
    private final ConditionalStack conditionals;

    /**
     * Stores the directive and opaque-region recognizer when configured.
     */
    @Nullable
    private final DirectiveRecognizer recognizer;

    /**
     * Stores one session-private sticky stop signal.
     */
    @NotNull
    private final RunSignal stopSignal = new RunSignal("text preprocessing stopped");

    /**
     * Stores one session-private recoverable invocation-overflow signal.
     */
    @NotNull
    private final RunSignal overflowSignal = new RunSignal("text macro invocation overflowed");

    /**
     * Stores the accepted error count before this run starts.
     */
    private final int errorsBefore;

    /**
     * Stores the first effective error proof observed by the engine.
     */
    @Nullable
    private ErrorReported errorProof;

    /**
     * Counts accepted directive, include, and expansion steps.
     */
    private long steps;

    /**
     * Counts scanned UTF-16 units for bounded cancellation polling.
     */
    private long scannedChars;

    /**
     * Stores the next scanned-character polling threshold.
     */
    private long nextScanPoll = SCAN_POLL_INTERVAL;

    /**
     * Counts skipped lines since the last skipped-line poll.
     */
    private int skippedLines;

    /**
     * Stores the effective expansion-depth limit after continuation overflows.
     */
    private int effectiveExpansionDepth;

    /**
     * Counts callback-driven context expansion re-entry.
     */
    private int expandReentrancy;

    /**
     * Stores the macro expansion depth visible to a re-entrant callback.
     */
    private int callbackExpansionDepth;

    /**
     * Records whether a root-environment mutation occurred.
     */
    private boolean rootEnvironmentChanged;

    /**
     * Records sticky session stop state.
     */
    private boolean stopped;

    /**
     * Records whether finite preprocessing work was exhausted.
     */
    private boolean budgetExhausted;

    /**
     * Stores the handler call currently allowed to enter returned include units.
     */
    @Nullable
    private HandlerCall handlerCall;

    /**
     * Creates and validates one run session.
     *
     * @param config the immutable engine configuration
     * @param request the caller request
     * @param predefined the immutable predefined macro table
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the root is not the live unit with its id in its map
     * @throws IllegalStateException if the diagnostics collector is already finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is already requested
     */
    public TextSession(@NotNull final TextEngineConfig config,
            @NotNull final PreprocessRequest request,
            @NotNull final TextMacroTable predefined) {
        this.config = Objects.requireNonNull(config, "config");
        this.request = Objects.requireNonNull(request, "request");
        this.predefined = Objects.requireNonNull(predefined, "predefined");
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
        this.snapshot = RunSupport.snapshotFor(request.resolver());
        this.errorsBefore = this.diagnostics.errorCount();
        this.rootEnvironment = new HashMap<>();
        for (final TextMacro macro : predefined.macros()) {
            this.rootEnvironment.put(macro.name(), macro);
        }
        this.currentEnvironment = this.rootEnvironment;
        this.assemblyCounter = new Counter(config.limits().maxOutputChars());
        this.effectiveExpansionDepth = config.limits().maxExpansionDepth();
        if (config.conditionalKeywords() == null) {
            this.conditionals = null;
        } else {
            this.conditionals = new ConditionalStack(
                    config.conditionalKeywords(), config.limits(), this.diagnostics);
        }
        this.recognizer = config.directiveSyntax() == null ? null : new DirectiveRecognizer(config.directiveSyntax());
        this.pushRoot();
    }

    /**
     * Executes the complete run and registers its assembly unit.
     *
     * @return the immutable result
     * @throws IllegalStateException if budget exhaustion occurs without an error proof
     */
    @NotNull
    public TextPreprocessResult run() {
        try {
            this.processUnits();
        } catch (final RunSignal signal) {
            if (signal != this.stopSignal) {
                throw signal;
            }
        }
        final SourceUnit output = this.finishOutput();
        ErrorReported proof = this.errorProof;
        if (proof == null && this.diagnostics.errorCount() > this.errorsBefore) {
            proof = this.diagnostics.findErrorProof();
        }
        if (this.budgetExhausted && proof == null) {
            throw new IllegalStateException("budget exhaustion did not report an error");
        }
        for (final Span range : this.inactiveRanges()) {
            this.report.addInactiveRange(range);
        }
        final PreprocessReport completedReport = this.report
                .budgetExhausted(this.budgetExhausted)
                .errorProof(proof)
                .steps(this.steps)
                .outputSize(this.assembly.length())
                .build();
        final TextMacroTable macros = !this.rootEnvironmentChanged
                ? this.predefined
                : TextMacroTable.of(this.rootEnvironment.values());
        return TextPreprocessResult.of(output, completedReport, macros);
    }

    /**
     * Returns the session source map to callback views.
     *
     * @return the run map
     */
    @NotNull
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the open diagnostics collector to callback views.
     *
     * @return the run collector
     */
    @NotNull
    public Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns immutable run limits to callback views.
     *
     * @return the configured limits
     */
    @NotNull
    public PreprocessLimits limits() {
        return this.config.limits();
    }

    /**
     * Returns effective run cancellation to callback views.
     *
     * @return the combined cancellation signal
     */
    @NotNull
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns include options to callback views.
     *
     * @return the configured include options
     */
    @NotNull
    public IncludeOptions includeOptions() {
        return this.config.includeOptions();
    }

    /**
     * Returns the mutable environment currently visible to a callback.
     *
     * @return the session-owned current environment
     */
    @NotNull
    public Map<String, TextMacro> currentMacros() {
        return this.currentEnvironment;
    }

    /**
     * Marks a callback mutation when it affects the root environment.
     */
    public void markEnvironmentChanged() {
        if (this.currentEnvironment == this.rootEnvironment) {
            this.rootEnvironmentChanged = true;
        }
    }

    /**
     * Rethrows the private stop signal after sticky stop state.
     */
    public void ensureRunning() {
        if (this.stopped) {
            throw this.stopSignal;
        }
    }

    /**
     * Returns callback-visible conditional depth.
     *
     * @return zero without configured conditionals, otherwise the live depth
     */
    public int conditionalDepth() {
        return this.conditionals == null ? 0 : this.conditionals.depth();
    }

    /**
     * Returns callback-visible conditional activity.
     *
     * @return {@code true} without configured conditionals, otherwise live activity
     */
    public boolean conditionalActive() {
        return this.conditionals == null || this.conditionals.isActive();
    }

    /**
     * Returns the callback-visible innermost conditional opener.
     *
     * @return the opener, or {@code null}
     */
    @Nullable
    public Span conditionalOpener() {
        return this.conditionals == null ? null : this.conditionals.innermostOpener();
    }

    /**
     * Expands substitutions for one callback-requested live source range.
     *
     * @param context the active callback context
     * @param range the live source range
     * @param protectedNames names copied verbatim
     * @return expanded text and provenance
     * @throws NullPointerException if an argument or protected name is {@code null}
     * @throws IllegalArgumentException if the span is not live and in bounds
     */
    @NotNull
    public ExpandedText expandFromContext(@NotNull final CallbackContext context,
            @NotNull final Span range,
            @NotNull final Set<String> protectedNames) {
        context.requireValid();
        Objects.requireNonNull(range, "range");
        if (!UsableSpans.isLiveAndInBounds(this.sources, range)) {
            throw new IllegalArgumentException("range is not live and in bounds: " + range);
        }
        final Set<String> protectedCopy = Set.copyOf(Objects.requireNonNull(protectedNames, "protectedNames"));
        if (this.expandReentrancy >= MAX_EXPAND_REENTRANCY) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.EXPANSION_DEPTH_EXCEEDED,
                    range,
                    Arg.number("limit", MAX_EXPAND_REENTRANCY),
                    Arg.code("name", context.callbackName()));
            this.recordProof(proof);
            if (this.config.overflowAction() == OverflowAction.ABORT) {
                this.stop(true);
                throw this.stopSignal;
            }
            return new ExpandedText(this.sources.text(range), range);
        }
        this.expandReentrancy++;
        try {
            final OutputSinks.Buffer output = new OutputSinks.Buffer();
            final Counter counter = new Counter(this.config.limits().maxOutputChars());
            final Sink sink = new Sink(output, counter);
            final SourceUnit unit = Objects.requireNonNull(this.sources.findUnit(range.unit()), "range.unit");
            final ScanOutcome outcome = new ScanOutcome();
            this.scan(new LiveSource(unit), range.start(), range.end(), sink, this.callbackExpansionDepth,
                    protectedCopy, outcome);
            final String text = output.text();
            if (!outcome.changed) {
                return new ExpandedText(text, range);
            }
            if (this.config.detail() == ProvenanceDetail.NONE) {
                return new ExpandedText(text, range);
            }
            final OutputSinks.Buffer registered = this.config.detail() == ProvenanceDetail.FULL
                    ? output
                    : flattened(output, range);
            final SourceUnit expanded = this.registerExpansion(
                    range,
                    context.callbackName(),
                    ExpansionKind.DIRECTIVE,
                    null,
                    registered,
                    this.config.detail());
            return new ExpandedText(expanded.text().asString(), expanded.span());
        } finally {
            this.expandReentrancy--;
        }
    }

    /**
     * Appends a procedural copied span after validating provenance and the invocation output limit.
     *
     * @param build the active invocation accumulator
     * @param origin the live copied span
     * @param role definition or argument provenance
     * @throws NullPointerException if {@code origin} or {@code role} is {@code null}
     * @throws IllegalArgumentException if the role is synthesized or the span is not live and in bounds
     */
    public void emitterCopy(@NotNull final InvocationBuild build,
            @NotNull final Span origin,
            @NotNull final SegmentRole role) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(role, "role");
        if (role == SegmentRole.SYNTHESIZED) {
            throw new IllegalArgumentException("TextEmitter.copy does not accept SYNTHESIZED");
        }
        if (!UsableSpans.isLiveAndInBounds(this.sources, origin)) {
            throw new IllegalArgumentException("origin is not live and in bounds: " + origin);
        }
        this.requireInvocationCapacity(build, origin.length());
        build.output.appendCopied(this.sources, origin, role);
    }

    /**
     * Appends procedural synthesized text after validating its optional anchor and output limit.
     *
     * @param build the active invocation accumulator
     * @param text the synthesized text
     * @param anchor the optional live source anchor
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code anchor} is non-null and is not live and in bounds
     */
    public void emitterText(@NotNull final InvocationBuild build,
            @NotNull final String text,
            @Nullable final Span anchor) {
        Objects.requireNonNull(text, "text");
        if (anchor != null && !UsableSpans.isLiveAndInBounds(this.sources, anchor)) {
            throw new IllegalArgumentException("anchor is not live and in bounds: " + anchor);
        }
        this.requireInvocationCapacity(build, text.length());
        build.output.appendSynthesized(text, anchor);
    }

    /**
     * Appends one exact procedural invocation argument.
     *
     * @param build the active invocation accumulator
     * @param data the invocation data
     * @param index the zero-based argument index
     */
    public void emitterArgument(@NotNull final InvocationBuild build,
            @NotNull final InvocationData data,
            @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        final int start = data.argumentStart(index);
        final int end = data.argumentEnd(index);
        this.requireInvocationCapacity(build, end - start);
        data.source.appendRange(build.output, start, end, SegmentRole.ARGUMENT);
    }

    /**
     * Polls cancellation and the external budget deadline from a procedural callback.
     *
     * @param anchor the invocation responsible for the poll
     * @throws NullPointerException if {@code anchor} is {@code null}
     */
    public void checkpoint(@NotNull final Span anchor) {
        Objects.requireNonNull(anchor, "anchor");
        this.poll(anchor);
    }

    /**
     * Resolves one callback include request and records its edge.
     *
     * <p>Kept in step with {@code TokenSession.callbackInclude} and {@code TokenSession.loadInclude}.
     *
     * @param context the active directive-handler context
     * @param line the current directive line
     * @param requestText the exact resolver request
     * @param searchBase the optional explicit base
     * @param relative whether a missing explicit base resolves relative to the current unit
     * @return entry, policy suppression, cached splice, or reported failure
     * @throws NullPointerException if {@code context}, {@code line}, or {@code requestText} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not in the current unit
     */
    @NotNull
    public TextualInclude include(@NotNull final CallbackContext context,
            @NotNull final DirectiveLine line,
            @NotNull final String requestText,
            @Nullable final ResourceId searchBase,
            final boolean relative) {
        context.requireValid();
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(requestText, "request");
        if (line.unit() != context.currentUnit()) {
            throw new IllegalArgumentException("include line is not in the current unit");
        }
        this.chargeStep(line.line());
        this.cancellation.checkCancelled();
        final ResourceId base = relative && searchBase == null ? context.currentUnit().resource() : searchBase;
        final ResourceLookup lookup = this.snapshot.resolve(requestText, base);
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
        final IncludeOptions options = this.config.includeOptions();
        if (options.mode() == IncludeMode.TEXTUAL) {
            if (this.once.contains(id)) {
                this.addInclude(line, requestText, id, null, IncludeEdgeKind.SKIPPED_ONCE);
                return new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_ONCE);
            }
            final String guard = this.guards.get(id);
            if (guard != null && this.currentEnvironment.containsKey(guard)) {
                this.addInclude(line, requestText, id, null, IncludeEdgeKind.SKIPPED_GUARDED);
                return new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_GUARDED);
            }
        }

        final int activeIndex = this.activeResourceIndex(id);
        if (activeIndex >= 0) {
            if (options.mode() == IncludeMode.TEXTUAL) {
                final String candidate = this.units.get(activeIndex).guard.guardCandidate();
                if (candidate != null && this.currentEnvironment.containsKey(candidate)) {
                    this.addInclude(line, requestText, id, null, IncludeEdgeKind.SKIPPED_GUARDED);
                    return new TextualInclude.Skipped(IncludeEdgeKind.SKIPPED_GUARDED);
                }
                if (options.cyclePolicy() == TextualCyclePolicy.DEPTH_LIMITED) {
                    return this.loadInclude(context, line, requestText, id, false);
                }
            }
            final ErrorReported proof = PreprocessReporting.cycle(
                    this.diagnostics, line.line(), id, this.includeChain(activeIndex));
            this.recordProof(proof);
            this.addInclude(line, requestText, id, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(IncludeFailure.CYCLE, proof);
        }

        if (options.mode() == IncludeMode.STRUCTURAL) {
            final CachedInclude cached = this.structuralCache.get(id);
            if (cached != null) {
                this.appendBuffer(new Sink(this.assembly, this.assemblyCounter), cached.output, line.line());
                this.addInclude(line, requestText, id, cached.unit.id(), IncludeEdgeKind.CACHED);
                return new TextualInclude.Skipped(IncludeEdgeKind.CACHED);
            }
        }
        return this.loadInclude(context, line, requestText, id, options.mode() == IncludeMode.STRUCTURAL);
    }

    /**
     * Marks the active handler unit's resource for one-time textual processing.
     *
     * @param context the active directive-handler context
     */
    public void markOnce(@NotNull final CallbackContext context) {
        context.requireValid();
        final ResourceId resource = context.currentUnit().resource();
        if (resource != null) {
            this.once.add(resource);
        }
    }

    /**
     * Records or replaces one handler-only line remap.
     *
     * @param context the active callback context
     * @param line the handled directive line
     * @param nextLine the positive presented line for the following physical line
     * @param presentedName the optional presented source name
     * @throws NullPointerException if {@code context} or {@code line} is {@code null}
     * @throws IllegalArgumentException if the line or presented line is invalid
     * @throws IllegalStateException if the callback is not a directive handler
     */
    public void remap(@NotNull final CallbackContext context,
            @NotNull final DirectiveLine line,
            final int nextLine,
            @Nullable final String presentedName) {
        context.requireValid();
        Objects.requireNonNull(line, "line");
        if (!context.isDirectiveHandler()) {
            throw new IllegalStateException("line remapping is available only from directive handlers");
        }
        if (nextLine < 1) {
            throw new IllegalArgumentException("nextLine must be positive: " + nextLine);
        }
        final DirectiveLine current = context.line();
        if (line != current) {
            throw new IllegalArgumentException("line remapping requires the currently handled directive");
        }
        final UnitFrame frame = this.units.getLast();
        final LineRemap remap = new LineRemap(line.line().start(), nextLine, presentedName);
        if (!frame.remaps.isEmpty() && frame.remaps.getLast().offset() == remap.offset()) {
            frame.remaps.set(frame.remaps.size() - 1, remap);
        } else {
            frame.remaps.add(remap);
        }
    }

    /**
     * Computes one directive's presented line including pending remaps.
     *
     * <p>The formula intentionally mirrors {@link SourceMap#presumedPosition}; changes apply to both implementations.
     *
     * @param context the active callback context
     * @param line the directive line to locate
     * @return the positive one-based presented line
     * @throws NullPointerException if {@code context} or {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not in the current unit
     */
    public int presumedLine(@NotNull final CallbackContext context,
            @NotNull final DirectiveLine line) {
        context.requireValid();
        Objects.requireNonNull(line, "line");
        if (line.unit() != context.currentUnit()) {
            throw new IllegalArgumentException("line is not in the current unit");
        }
        final SourceUnit currentUnit = context.currentUnit();
        final UnitFrame frame = this.units.getLast();
        final LineMap lines = currentUnit.text().lines();
        final int physical = lines.lineOf(line.line().start());
        LineRemap selected = null;
        final List<LineRemap> remaps = frame.unit == currentUnit ? frame.remaps : List.of();
        for (final LineRemap remap : remaps) {
            if (remap.offset() <= line.line().start()) {
                selected = remap;
            } else {
                break;
            }
        }
        if (selected == null) {
            return (int) Math.min((long) physical + 1L, Integer.MAX_VALUE);
        }
        final long delta = (long) physical - lines.lineOf(selected.offset()) - 1L;
        return (int) Math.max(1L, Math.min((long) selected.presentedLine() + delta, Integer.MAX_VALUE));
    }

    /**
     * Pushes and initializes the root unit frame.
     */
    private void pushRoot() {
        if (this.conditionals != null) {
            this.conditionals.enterUnit(this.root);
        }
        final UnitFrame frame = new UnitFrame(
                this.root,
                null,
                false,
                null,
                0,
                this.newGuardTracker(false));
        this.units.add(frame);
        final ResourceId resource = this.root.resource();
        if (resource != null && this.config.includeOptions().onceByDefault()) {
            this.once.add(resource);
        }
    }

    /**
     * Creates guard detection for one textual unit frame.
     *
     * @param structural whether the unit has structural include semantics
     * @return a per-frame tracker enabled only for textual detection with an {@code ifndef} form
     */
    @NotNull
    private GuardTracker newGuardTracker(final boolean structural) {
        final boolean enabled = !structural
                && this.config.includeOptions().mode() == IncludeMode.TEXTUAL
                && this.config.includeOptions().detectGuards();
        final String ifndef = this.config.conditionalKeywords() == null
                ? null
                : this.config.conditionalKeywords().ifndefName();
        return new GuardTracker(enabled, ifndef);
    }

    /**
     * Runs the iterative unit-frame loop until completion or sticky stop.
     */
    private void processUnits() {
        while (!this.units.isEmpty()) {
            this.ensureRunning();
            final UnitFrame frame = this.units.getLast();
            final LineMap lines = frame.unit.text().lines();
            if (frame.line >= lines.lineCount()) {
                this.finishUnit(frame);
                continue;
            }
            this.processLine(frame, lines);
        }
    }

    /**
     * Processes one physical line of the current unit frame.
     *
     * @param frame the current frame
     * @param lines its immutable line map
     */
    private void processLine(@NotNull final UnitFrame frame, @NotNull final LineMap lines) {
        final int lineIndex = frame.line;
        final int lineStart = lines.lineStart(lineIndex);
        final int contentEnd = lines.lineContentEnd(lineIndex);
        final int lineEnd = lines.lineEnd(lineIndex);
        final String text = frame.unit.text().asString();
        final DirectiveRecognizer.Recognition recognition = this.recognizer == null
                ? null
                : this.recognizer.recognize(text, lineStart, contentEnd, frame.opaqueState);
        if (this.recognizer != null) {
            final DirectiveRecognizer.ScanResult scan = this.recognizer.scan(
                    text, lineStart, lineEnd, frame.opaqueState);
            frame.opaqueState = scan.state();
            frame.significantLine = scan.significantText();
        } else {
            frame.significantLine = containsSignificant(text, lineStart, contentEnd);
        }
        this.polledScan(lineEnd - lineStart, frame.unit.span(lineStart, lineEnd));
        frame.line++;

        final boolean active = this.conditionals == null || this.conditionals.isActive();
        if (!active) {
            this.processInactiveLine(frame, recognition, lineStart, contentEnd, lineEnd);
            return;
        }
        if (recognition != null) {
            this.processActiveDirective(frame, recognition, lineStart, contentEnd, lineEnd);
            return;
        }
        if (frame.significantLine) {
            frame.guard.significant();
        }
        final Sink sink = new Sink(this.assembly, this.assemblyCounter);
        final ScanOutcome outcome = new ScanOutcome();
        this.scan(new LiveSource(frame.unit), lineStart, contentEnd, sink, 0, Set.of(), outcome);
        this.appendLiveRange(
                sink,
                frame.unit,
                contentEnd,
                lineEnd,
                SegmentRole.ARGUMENT,
                frame.unit.span(contentEnd, lineEnd));
    }

    /**
     * Processes one line in an inactive conditional region.
     *
     * @param frame the current unit frame
     * @param recognition the optional recognized directive name
     * @param lineStart the physical line start
     * @param contentEnd the end before the terminator
     * @param lineEnd the end including the terminator
     */
    private void processInactiveLine(@NotNull final UnitFrame frame,
            @Nullable final DirectiveRecognizer.Recognition recognition,
            final int lineStart,
            final int contentEnd,
            final int lineEnd) {
        if (recognition != null && this.conditionals != null) {
            final String name = frame.unit.text().slice(recognition.nameStart(), recognition.nameEnd());
            final ConditionalDirective kind = this.conditionals.classify(name);
            if (kind != null) {
                final DirectiveLine line = DirectiveLine.of(
                        frame.unit,
                        frame.unit.span(lineStart, contentEnd),
                        frame.unit.span(recognition.nameStart(), recognition.nameEnd()));
                final int before = this.conditionals.depth();
                final boolean executed = this.conditionals.apply(kind, line, lineEnd, new Host());
                final int after = this.conditionals.depth();
                this.report.addDirective(new DirectiveOccurrence(name, line.line(), line.nameSpan(), executed));
                frame.guard.conditional(kind, line, before, after);
            }
        }
        this.skippedLines++;
        if (this.skippedLines >= SKIPPED_LINE_POLL_INTERVAL) {
            this.skippedLines = 0;
            this.poll(frame.unit.span(lineStart, contentEnd));
        }
        if (this.config.lineStructure() == LineStructure.PRESERVE_LINE_BREAKS) {
            this.appendLiveRange(
                    new Sink(this.assembly, this.assemblyCounter),
                    frame.unit,
                    contentEnd,
                    lineEnd,
                    SegmentRole.ARGUMENT,
                    frame.unit.span(contentEnd, lineEnd));
        }
    }

    /**
     * Executes one recognized active directive.
     *
     * @param frame the current frame
     * @param recognition the recognized name bounds
     * @param lineStart the physical line start
     * @param contentEnd the end before the terminator
     * @param lineEnd the end including the terminator
     * @throws NullPointerException if a handler returns {@code null}
     * @throws IllegalStateException if a handler returns an invalid outcome
     */
    private void processActiveDirective(@NotNull final UnitFrame frame,
            @NotNull final DirectiveRecognizer.Recognition recognition,
            final int lineStart,
            final int contentEnd,
            final int lineEnd) {
        final DirectiveLine line = DirectiveLine.of(
                frame.unit,
                frame.unit.span(lineStart, contentEnd),
                frame.unit.span(recognition.nameStart(), recognition.nameEnd()));
        final String name = line.name();
        this.chargeStep(line.line());
        final int outputBefore = this.assembly.length();
        final ConditionalDirective conditional = this.conditionals == null ? null : this.conditionals.classify(name);
        if (conditional != null) {
            final int before = this.conditionals.depth();
            final boolean executed = this.conditionals.apply(conditional, line, lineEnd, new Host());
            final int after = this.conditionals.depth();
            this.report.addDirective(new DirectiveOccurrence(name, line.line(), line.nameSpan(), executed));
            frame.guard.conditional(conditional, line, before, after);
            this.emitDirectiveTerminator(frame, contentEnd, lineEnd, outputBefore, false);
            return;
        }

        frame.guard.significant();
        final Directive<? super de.splatgames.aether.nodes.preprocess.text.TextDirectiveContext> handler =
                this.config.directives().get(name);
        if (handler == null) {
            this.report.addDirective(new DirectiveOccurrence(name, line.line(), line.nameSpan(), false));
            final ErrorReported proof = DirectiveReporting.unknownDirective(
                    this.diagnostics, this.config.unknownDirectivePolicy(), line);
            this.recordProof(proof);
            if (this.config.unknownDirectivePolicy() == UnknownDirectivePolicy.PASS_THROUGH) {
                this.appendLiveRange(
                        new Sink(this.assembly, this.assemblyCounter),
                        frame.unit,
                        lineStart,
                        lineEnd,
                        SegmentRole.ARGUMENT,
                        line.line());
                return;
            }
            this.emitDirectiveTerminator(frame, contentEnd, lineEnd, outputBefore, false);
            return;
        }

        this.report.addDirective(new DirectiveOccurrence(name, line.line(), line.nameSpan(), true));
        final HandlerCall call = new HandlerCall();
        this.handlerCall = call;
        final CallbackContext context = new CallbackContext(
                this, CallbackContext.Kind.DIRECTIVE, frame.unit, line, name);
        final DirectiveOutcome outcome;
        try {
            outcome = handler.handle(context, line);
        } catch (final RunSignal signal) {
            if (signal != this.stopSignal && signal != this.overflowSignal) {
                throw signal;
            }
            if (signal == this.overflowSignal && !this.stopped) {
                throw signal;
            }
            throw this.stopSignal;
        } finally {
            context.invalidate();
            this.handlerCall = null;
        }
        this.ensureRunning();
        if (outcome == null) {
            throw new NullPointerException("outcome");
        }
        boolean entered = false;
        switch (outcome) {
            case DirectiveOutcome.Done ignored -> {
            }
            case DirectiveOutcome.Failed failed -> this.recordProof(failed.proof());
            case DirectiveOutcome.EmitCopy copy -> {
                if (!line.line().contains(copy.span())) {
                    throw new IllegalStateException(
                            "directive " + name + " emitted a copy outside its line: " + copy.span());
                }
                this.appendLiveRange(
                        new Sink(this.assembly, this.assemblyCounter),
                        frame.unit,
                        copy.span().start(),
                        copy.span().end(),
                        SegmentRole.ARGUMENT,
                        copy.span());
            }
            case DirectiveOutcome.EmitText emitted -> {
                if (!UsableSpans.isLiveAndInBounds(this.sources, emitted.anchor())) {
                    throw new IllegalStateException(
                            "directive " + name + " emitted text with a non-live anchor: " + emitted.anchor());
                }
                this.appendSynthesized(
                        new Sink(this.assembly, this.assemblyCounter),
                        emitted.text(),
                        emitted.anchor(),
                        emitted.anchor());
            }
            case DirectiveOutcome.Enter enter -> {
                final Enterable include = call.find(enter.unit());
                if (include == null) {
                    throw new IllegalStateException(
                            "directive " + name + " entered a unit not returned by include during this handler: "
                                    + enter.unit().id());
                }
                frame.pendingTerminatorStart = contentEnd;
                frame.pendingTerminatorEnd = lineEnd;
                frame.pendingOutputBefore = outputBefore;
                this.pushIncluded(include);
                entered = true;
            }
        }
        if (!entered) {
            this.emitDirectiveTerminator(frame, contentEnd, lineEnd, outputBefore, false);
        }
    }

    /**
     * Emits a directive line terminator according to the configured structure policy.
     *
     * @param frame the directive's unit frame
     * @param contentEnd the terminator start
     * @param lineEnd the terminator end
     * @param outputBefore output length before the directive ran
     * @param passThrough whether the whole line was passed through
     */
    private void emitDirectiveTerminator(@NotNull final UnitFrame frame,
            final int contentEnd,
            final int lineEnd,
            final int outputBefore,
            final boolean passThrough) {
        if (contentEnd == lineEnd) {
            return;
        }
        final boolean preserve = this.config.lineStructure() == LineStructure.PRESERVE_LINE_BREAKS;
        final boolean produced = this.assembly.length() > outputBefore;
        final char last = this.assembly.lastChar();
        if (preserve || passThrough || produced && last != '\n' && last != '\r') {
            this.appendLiveRange(
                    new Sink(this.assembly, this.assemblyCounter),
                    frame.unit,
                    contentEnd,
                    lineEnd,
                    SegmentRole.ARGUMENT,
                    frame.unit.span(contentEnd, lineEnd));
        }
    }

    /**
     * Pushes a validated included source unit.
     *
     * @param enterable the handler-call include capability
     */
    private void pushIncluded(@NotNull final Enterable enterable) {
        final Map<String, TextMacro> saved;
        if (enterable.structural) {
            saved = this.currentEnvironment;
            final HashMap<String, TextMacro> fresh = new HashMap<>();
            for (final TextMacro macro : this.predefined.macros()) {
                fresh.put(macro.name(), macro);
            }
            this.currentEnvironment = fresh;
        } else {
            saved = null;
        }
        if (this.conditionals != null) {
            this.conditionals.enterUnit(enterable.unit);
        }
        final UnitFrame frame = new UnitFrame(
                enterable.unit,
                enterable.enteredBy,
                enterable.structural,
                saved,
                this.assembly.length(),
                this.newGuardTracker(enterable.structural));
        this.units.add(frame);
        final ResourceId resource = enterable.unit.resource();
        if (resource != null
                && !enterable.structural
                && this.config.includeOptions().onceByDefault()) {
            this.once.add(resource);
        }
    }

    /**
     * Completes one unit frame and resumes its parent.
     *
     * @param frame the current completed frame
     */
    private void finishUnit(@NotNull final UnitFrame frame) {
        if (this.conditionals != null) {
            this.conditionals.exitUnit();
        }
        if (!frame.remaps.isEmpty()) {
            this.sources.setLineRemaps(frame.unit.id(), frame.remaps);
        }
        final ResourceId resource = frame.unit.resource();
        if (resource != null && !frame.structural) {
            final String guard = frame.guard.finish();
            if (guard != null) {
                this.guards.put(resource, guard);
            }
        }
        if (resource != null && frame.structural) {
            this.structuralCache.put(resource, new CachedInclude(
                    frame.unit, this.assembly.slice(frame.outputStart, this.assembly.length())));
        }
        if (frame.structural) {
            this.currentEnvironment = Objects.requireNonNull(frame.savedEnvironment, "savedEnvironment");
        }
        this.units.remove(this.units.size() - 1);
        if (!this.units.isEmpty()) {
            final UnitFrame parent = this.units.getLast();
            if (parent.pendingTerminatorStart >= 0) {
                this.emitDirectiveTerminator(
                        parent,
                        parent.pendingTerminatorStart,
                        parent.pendingTerminatorEnd,
                        parent.pendingOutputBefore,
                        false);
                parent.pendingTerminatorStart = -1;
                parent.pendingTerminatorEnd = -1;
            }
        }
    }

    /**
     * Scans substitutions iteratively and appends their fully rescanned output.
     *
     * @param initialSource the live or pending text source
     * @param start the inclusive scan start in that source
     * @param end the exclusive scan end in that source
     * @param destination the output sink
     * @param depth the expansion depth before the range
     * @param protectedNames names copied verbatim
     * @param outcome mutable changed-state result
     */
    private void scan(@NotNull final TextSource initialSource,
            final int start,
            final int end,
            @NotNull final Sink destination,
            final int depth,
            @NotNull final Set<String> protectedNames,
            @NotNull final ScanOutcome outcome) {
        if (this.config.substitutionSyntax().isNone()) {
            this.appendSource(destination, initialSource, start, end, SegmentRole.ARGUMENT);
            return;
        }
        final ArrayList<Work> work = new ArrayList<>();
        work.add(new ScanWork(initialSource, start, end, destination, depth, protectedNames, outcome));
        try {
            while (!work.isEmpty()) {
                this.ensureRunning();
                final Work current = work.remove(work.size() - 1);
                if (current instanceof ActionWork action) {
                    this.performAction(action);
                    continue;
                }
                final ScanWork scan = (ScanWork) current;
                final ExpansionPlan plan = this.advanceScan(scan);
                if (plan == null) {
                    continue;
                }
                work.add(scan);
                if (plan.collector != null) {
                    work.add(new ActionWork(Action.FLUSH, plan.name, plan.collector, scan.destination,
                            plan.callSite, plan.definition));
                }
                work.add(new ActionWork(Action.UNPAINT, plan.name, null, null, null, null));
                work.add(new ScanWork(plan.source, 0, plan.source.length(),
                        plan.collector == null ? scan.destination : plan.collector,
                        plan.depth, scan.protectedNames, scan.outcome));
            }
        } catch (final RunSignal signal) {
            if (signal != this.stopSignal) {
                throw signal;
            }
            this.unwindScan(work);
            throw signal;
        } catch (final RuntimeException | Error failure) {
            this.unwindScan(work);
            throw failure;
        }
    }

    /**
     * Runs cleanup and collector actions left by an aborted iterative substitution scan.
     *
     * <p>Pending scan frames are deliberately discarded: their unscanned suffix must not reach truncated output. The
     * actions are consumed in stack order so nested paint scopes close before the top-level pending collector is
     * flushed.
     *
     * @param work the remaining explicit scan stack
     */
    private void unwindScan(@NotNull final ArrayList<Work> work) {
        while (!work.isEmpty()) {
            final Work current = work.remove(work.size() - 1);
            if (current instanceof ActionWork action) {
                this.performAction(action);
            }
        }
    }

    /**
     * Advances one scan frame until it finishes or schedules a successful macro expansion.
     *
     * @param scan the mutable scan frame
     * @return an expansion plan, or {@code null} after the frame finishes
     */
    @Nullable
    private ExpansionPlan advanceScan(@NotNull final ScanWork scan) {
        final String text = scan.source.text();
        final String open = this.config.substitutionSyntax().open();
        final String escape = this.config.substitutionSyntax().escape();
        while (scan.position < scan.end) {
            if (scan.lineLimit < scan.position) {
                scan.lineLimit = this.lineContentLimit(
                        text, scan.position, scan.end, scan.source.publicSpan(scan.position, scan.end));
                scan.lastClose = Integer.MIN_VALUE;
                scan.lastArgumentClose = Integer.MIN_VALUE;
                scan.nextEscape = Integer.MIN_VALUE;
                scan.unclosedOpeners.clear();
            }
            final int lineLimit = scan.lineLimit;
            if (scan.position == lineLimit) {
                final int terminatorEnd = lineTerminatorEnd(text, lineLimit, scan.end);
                this.appendSource(scan.destination, scan.source, scan.position, terminatorEnd, SegmentRole.ARGUMENT);
                scan.position = terminatorEnd;
                scan.lineLimit = -1;
                continue;
            }
            final Span searchSpan = scan.source.publicSpan(scan.position, lineLimit);
            final int openAt = this.findDelimiter(text, open, scan.position, lineLimit, searchSpan);
            if (escape != null && scan.nextEscape == Integer.MIN_VALUE) {
                scan.nextEscape = this.findDelimiter(text, escape, scan.position, lineLimit, searchSpan);
            }
            final int escapeAt = escape == null ? -1 : scan.nextEscape;
            final boolean escaped = escapeAt >= 0 && (openAt < 0 || escapeAt <= openAt);
            final int candidate = escaped ? escapeAt : openAt;
            if (candidate < 0) {
                this.appendSource(scan.destination, scan.source, scan.position, lineLimit, SegmentRole.ARGUMENT);
                scan.position = lineLimit;
                continue;
            }
            this.appendSource(scan.destination, scan.source, scan.position, candidate, SegmentRole.ARGUMENT);
            if (escaped) {
                final int escapeEnd = candidate + Objects.requireNonNull(escape, "escape").length();
                this.appendSource(
                        scan.destination,
                        scan.source,
                        escapeEnd - open.length(),
                        escapeEnd,
                        SegmentRole.ARGUMENT);
                this.polledScan(escapeEnd - candidate, scan.source.publicSpan(candidate, escapeEnd));
                scan.position = escapeEnd;
                scan.nextEscape = Integer.MIN_VALUE;
                scan.outcome.changed = true;
                continue;
            }

            if (scan.lastClose == Integer.MIN_VALUE) {
                scan.lastClose = this.lastDelimiterStart(text, this.config.substitutionSyntax().close(),
                        scan.position, lineLimit, searchSpan);
            }
            if (scan.lastArgumentClose == Integer.MIN_VALUE) {
                scan.lastArgumentClose = this.lastCharacter(text, this.config.substitutionSyntax().argumentClose(),
                        scan.position, lineLimit, searchSpan);
            }
            final SubstitutionParser.Result parsed = SubstitutionParser.parse(
                    text, candidate, lineLimit, this.config.substitutionSyntax(), scan.lastClose,
                    scan.lastArgumentClose, scan.unclosedOpeners, count -> this.polledScan(count, searchSpan));
            switch (parsed) {
                case SubstitutionParser.Literal literal -> {
                    this.appendSource(
                            scan.destination,
                            scan.source,
                            candidate,
                            literal.end(),
                            SegmentRole.ARGUMENT);
                    scan.position = literal.end();
                    if (scan.nextEscape >= 0 && scan.nextEscape < scan.position) {
                        scan.nextEscape = Integer.MIN_VALUE;
                    }
                }
                case SubstitutionParser.Unterminated unterminated -> {
                    final Span anchor = scan.source.publicSpan(candidate, candidate + open.length());
                    final ErrorReported proof = this.diagnostics.error(
                            PreprocessCodes.UNTERMINATED_SUBSTITUTION, anchor);
                    this.recordProof(proof);
                    this.appendSource(
                            scan.destination,
                            scan.source,
                            candidate,
                            unterminated.end(),
                            SegmentRole.ARGUMENT);
                    scan.position = unterminated.end();
                    if (scan.nextEscape >= 0 && scan.nextEscape < scan.position) {
                        scan.nextEscape = Integer.MIN_VALUE;
                    }
                }
                case SubstitutionParser.Invocation invocation -> {
                    final InvocationData data = new InvocationData(scan.source, candidate, invocation, text);
                    scan.position = invocation.end();
                    if (scan.nextEscape >= 0 && scan.nextEscape < scan.position) {
                        scan.nextEscape = Integer.MIN_VALUE;
                    }
                    final ExpansionPlan plan = this.prepareInvocation(data, scan);
                    if (plan != null) {
                        scan.outcome.changed = true;
                        return plan;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Applies protected, painted, undefined, limit, arity, template, and procedural invocation rules.
     *
     * @param data the parsed invocation data
     * @param scan the active scan frame
     * @return a successful expansion plan, or {@code null} after verbatim or empty handling
     * @throws NullPointerException if a procedural macro returns {@code null}
     */
    @Nullable
    private ExpansionPlan prepareInvocation(@NotNull final InvocationData data,
            @NotNull final ScanWork scan) {
        final String name = data.name();
        if (scan.protectedNames.contains(name)) {
            this.appendSource(scan.destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
            return null;
        }
        if (this.paint.containsKey(name)) {
            final ErrorReported proof = this.diagnostics.report(
                    PreprocessCodes.MACRO_SELF_REFERENCE,
                    data.callSite(),
                    Arg.code("name", name));
            this.recordProof(proof);
            this.appendSource(scan.destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
            return null;
        }
        final TextMacro macro = this.currentEnvironment.get(name);
        if (macro == null) {
            switch (this.config.undefinedPolicy()) {
                case ERROR -> {
                    final ErrorReported proof = this.diagnostics.error(
                            PreprocessCodes.UNKNOWN_MACRO, data.callSite(), Arg.code("name", name));
                    this.recordProof(proof);
                    this.appendSource(scan.destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
                }
                case KEEP -> this.appendSource(
                        scan.destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
                case EMPTY -> scan.outcome.changed = true;
            }
            return null;
        }
        try {
            this.chargeStep(data.callSite());
        } catch (final RunSignal signal) {
            if (signal != this.stopSignal) {
                throw signal;
            }
            this.appendAfterStop(scan.destination, data.source, data.start, data.end());
            throw signal;
        }
        final int proposedDepth = scan.depth + 1;
        if (proposedDepth > this.effectiveExpansionDepth) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.EXPANSION_DEPTH_EXCEEDED,
                    data.callSite(),
                    Arg.number("limit", this.effectiveExpansionDepth),
                    Arg.code("name", name));
            this.recordProof(proof);
            this.handleOverflow(scan.destination, data, true);
            return null;
        }

        final OutputSinks.Buffer expansion;
        final Span definition = UsableSpans.definition(this.sources, macro);
        if (macro instanceof TemplateTextMacro template) {
            final int found = data.argumentCount();
            final int expected = template.parameters().size();
            final boolean zeroEmptyList = expected == 0 && data.hasArgumentList() && found == 1
                    && data.argumentStart(0) == data.argumentEnd(0);
            if (found != expected && !zeroEmptyList) {
                final ErrorReported proof = this.diagnostics.error(
                        PreprocessCodes.MACRO_ARGUMENT_COUNT,
                        data.callSite(),
                        Arg.code("name", name),
                        Arg.number("expected", expected),
                        Arg.number("found", found));
                this.recordProof(proof);
                this.appendSource(scan.destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
                return null;
            }
            final InvocationBuild build = new InvocationBuild(name, data.callSite());
            try {
                this.buildTemplate(template, data, build);
            } catch (final RunSignal signal) {
                if (signal != this.overflowSignal) {
                    throw signal;
                }
                this.handleOverflow(scan.destination, data, false);
                return null;
            }
            expansion = build.output;
            this.paint(name);
        } else {
            final ProceduralTextMacro procedural = (ProceduralTextMacro) macro;
            final InvocationBuild build = new InvocationBuild(name, data.callSite());
            this.paint(name);
            boolean keepPaint = false;
            final SourceUnit currentUnit = data.source.currentUnit();
            final CallbackContext context = new CallbackContext(
                    this, CallbackContext.Kind.MACRO, currentUnit, null, name);
            final CallbackInvocation invocation = new CallbackInvocation(data, context);
            final CallbackEmitter emitter = new CallbackEmitter(this, data, build, context);
            final int savedDepth = this.callbackExpansionDepth;
            this.callbackExpansionDepth = proposedDepth;
            final MacroResult result;
            try {
                result = procedural.expand(invocation, emitter);
            } catch (final RunSignal signal) {
                if (signal == this.overflowSignal) {
                    this.unpaint(name);
                    this.handleOverflow(scan.destination, data, false);
                    return null;
                }
                throw signal;
            } catch (final RuntimeException | Error failure) {
                this.unpaint(name);
                throw failure;
            } finally {
                this.callbackExpansionDepth = savedDepth;
                invocation.invalidate();
                emitter.invalidate();
                context.invalidate();
            }
            this.ensureRunning();
            if (build.overflowed) {
                this.unpaint(name);
                this.handleOverflow(scan.destination, data, false);
                return null;
            }
            if (result == null) {
                this.unpaint(name);
                throw new NullPointerException("result");
            }
            if (result instanceof MacroResult.Failed failed) {
                this.unpaint(name);
                this.recordProof(failed.proof());
                this.appendSource(scan.destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
                return null;
            }
            keepPaint = true;
            if (!keepPaint) {
                this.unpaint(name);
            }
            expansion = build.output;
        }

        final boolean topLevel = data.source.isLive() && scan.depth == 0;
        if (this.config.detail() == ProvenanceDetail.FULL) {
            final SourceUnit unit = this.registerExpansion(
                    data.callSite(), name, ExpansionKind.TEXT_SUBSTITUTION, definition,
                    expansion, ProvenanceDetail.FULL);
            return new ExpansionPlan(
                    new LiveSource(unit), null, name, data.callSite(), definition, proposedDepth);
        }
        final PendingSource pending = new PendingSource(expansion, data.callSite());
        if (!topLevel) {
            return new ExpansionPlan(pending, null, name, data.callSite(), definition, proposedDepth);
        }
        final Sink collector = new Sink(new OutputSinks.Buffer(), scan.destination.counter);
        return new ExpansionPlan(pending, collector, name, data.callSite(), definition, proposedDepth);
    }

    /**
     * Builds one template's own output before rescanning it.
     *
     * @param template the validated template
     * @param data the invocation and arguments
     * @param build the per-invocation accumulator
     */
    private void buildTemplate(@NotNull final TemplateTextMacro template,
            @NotNull final InvocationData data,
            @NotNull final InvocationBuild build) {
        final String body = template.body();
        final Span bodySpan = UsableSpans.body(this.sources, template);
        final String open = this.config.substitutionSyntax().open();
        final String escape = this.config.substitutionSyntax().escape();
        final int lastClose = this.lastDelimiterStart(
                body, this.config.substitutionSyntax().close(), 0, body.length(), data.callSite());
        final int lastArgumentClose = this.lastCharacter(
                body, this.config.substitutionSyntax().argumentClose(), 0, body.length(), data.callSite());
        final Set<Integer> unclosedOpeners = new HashSet<>();
        int position = 0;
        int nextEscape = Integer.MIN_VALUE;
        while (position < body.length()) {
            final int openAt = this.findDelimiter(body, open, position, body.length(), bodySpan);
            if (escape != null && nextEscape == Integer.MIN_VALUE) {
                nextEscape = this.findDelimiter(body, escape, position, body.length(), bodySpan);
            }
            final int escapeAt = escape == null ? -1 : nextEscape;
            final boolean escaped = escapeAt >= 0 && (openAt < 0 || escapeAt <= openAt);
            final int candidate = escaped ? escapeAt : openAt;
            if (candidate < 0) {
                this.appendBodyPiece(build, body, bodySpan, position, body.length(), data.callSite());
                break;
            }
            this.appendBodyPiece(build, body, bodySpan, position, candidate, data.callSite());
            if (escaped) {
                final int escapeEnd = candidate + Objects.requireNonNull(escape, "escape").length();
                this.appendBodyPiece(build, body, bodySpan, candidate, escapeEnd, data.callSite());
                position = escapeEnd;
                nextEscape = Integer.MIN_VALUE;
                continue;
            }
            final SubstitutionParser.Result parsed = SubstitutionParser.parse(
                    body, candidate, body.length(), this.config.substitutionSyntax(), lastClose,
                    lastArgumentClose, unclosedOpeners, count -> this.polledScan(count, data.callSite()));
            if (parsed instanceof SubstitutionParser.Invocation invocation
                    && !invocation.hasArgumentList()) {
                final String reference = body.substring(invocation.nameStart(), invocation.nameEnd());
                final int parameter = template.parameters().indexOf(reference);
                if (parameter >= 0) {
                    final int argumentStart = data.argumentStart(parameter);
                    final int argumentEnd = data.argumentEnd(parameter);
                    this.requireInvocationCapacity(build, argumentEnd - argumentStart);
                    data.source.appendRange(
                            build.output, argumentStart, argumentEnd, SegmentRole.ARGUMENT);
                    position = invocation.end();
                    if (nextEscape >= 0 && nextEscape < position) {
                        nextEscape = Integer.MIN_VALUE;
                    }
                    continue;
                }
            }
            this.appendBodyPiece(build, body, bodySpan, candidate, candidate + open.length(), data.callSite());
            position = candidate + open.length();
            if (nextEscape >= 0 && nextEscape < position) {
                nextEscape = Integer.MIN_VALUE;
            }
        }
    }

    /**
     * Appends one body slice as definition provenance or synthesized call-site text.
     *
     * @param build the invocation accumulator
     * @param body the authoritative body text
     * @param bodySpan the usable body span, or {@code null}
     * @param start the inclusive body offset
     * @param end the exclusive body offset
     * @param callSite the fallback synthesized anchor
     */
    private void appendBodyPiece(@NotNull final InvocationBuild build,
            @NotNull final String body,
            @Nullable final Span bodySpan,
            final int start,
            final int end,
            @NotNull final Span callSite) {
        if (start == end) {
            return;
        }
        this.requireInvocationCapacity(build, end - start);
        if (bodySpan == null) {
            build.output.appendSynthesized(body.substring(start, end), callSite);
        } else {
            build.output.appendCopied(
                    this.sources,
                    new Span(bodySpan.unit(), bodySpan.start() + start, bodySpan.start() + end),
                    SegmentRole.DEFINITION);
        }
    }

    /**
     * Checks and reports the per-invocation output limit before an append.
     *
     * @param build the active invocation accumulator
     * @param additional the proposed UTF-16 append length
     */
    private void requireInvocationCapacity(@NotNull final InvocationBuild build, final int additional) {
        this.ensureRunning();
        if (build.overflowed) {
            throw this.overflowSignal;
        }
        if ((long) build.output.length() + additional <= this.config.limits().maxOutputPerInvocation()) {
            return;
        }
        build.overflowed = true;
        final ErrorReported proof = this.diagnostics.error(
                PreprocessCodes.INVOCATION_OUTPUT_LIMIT_EXCEEDED,
                build.callSite,
                Arg.code("name", build.name),
                Arg.number("limit", this.config.limits().maxOutputPerInvocation()),
                Arg.text("unit", CHARACTERS));
        this.recordProof(proof);
        throw this.overflowSignal;
    }

    /**
     * Applies configured handling after depth or invocation-output overflow.
     *
     * @param destination the current scan destination
     * @param data the offending invocation
     * @param depthOverflow whether the depth diagnostic caused the overflow
     */
    private void handleOverflow(@NotNull final Sink destination,
            @NotNull final InvocationData data,
            final boolean depthOverflow) {
        if (this.config.overflowAction() == OverflowAction.CONTINUE) {
            this.appendSource(destination, data.source, data.start, data.end(), SegmentRole.ARGUMENT);
            this.effectiveExpansionDepth = Math.max(1, this.effectiveExpansionDepth / 2);
            return;
        }
        this.appendAfterStop(destination, data.source, data.start, data.end());
        this.stop(true);
        if (depthOverflow) {
            throw this.stopSignal;
        }
        throw this.stopSignal;
    }

    /**
     * Performs unpaint and flattened/no-provenance collector flush actions.
     *
     * @param action the scheduled action
     */
    private void performAction(@NotNull final ActionWork action) {
        if (action.action == Action.UNPAINT) {
            this.unpaint(action.name);
            return;
        }
        final Sink collector = Objects.requireNonNull(action.source, "source");
        final Sink destination = Objects.requireNonNull(action.destination, "destination");
        final Span callSite = Objects.requireNonNull(action.callSite, "callSite");
        if (this.config.detail() == ProvenanceDetail.NONE) {
            destination.buffer.appendSynthesized(collector.buffer.text(),
                    OutputSinks.anchorFor(this.sources, callSite, collector.buffer.text()));
            return;
        }
        final OutputSinks.Buffer flat = this.flattened(collector.buffer, callSite);
        final SourceUnit unit = this.registerExpansion(
                callSite,
                action.name,
                ExpansionKind.TEXT_SUBSTITUTION,
                action.definition,
                flat,
                ProvenanceDetail.FLATTENED);
        destination.buffer.appendCopied(this.sources, unit.span(), SegmentRole.ARGUMENT);
    }

    /**
     * Creates one synthesized-piece flattened buffer.
     *
     * @param source the fully rescanned output
     * @param callSite the top-level invocation or directive range
     * @return a new one-piece buffer
     */
    @NotNull
    private OutputSinks.Buffer flattened(@NotNull final OutputSinks.Buffer source,
            @NotNull final Span callSite) {
        final OutputSinks.Buffer result = new OutputSinks.Buffer();
        final String text = source.text();
        result.appendSynthesized(text, OutputSinks.anchorFor(this.sources, callSite, text));
        return result;
    }

    /**
     * Registers one expansion unit and converts source limits to a sticky session stop.
     *
     * @param callSite the live expansion call site
     * @param name the expansion name
     * @param kind the expansion kind
     * @param definition the optional usable definition
     * @param output the expansion pieces
     * @param detail the recorded provenance detail
     * @return the registered or interned source unit
     */
    @NotNull
    private SourceUnit registerExpansion(@NotNull final Span callSite,
            @NotNull final String name,
            @NotNull final ExpansionKind kind,
            @Nullable final Span definition,
            @NotNull final OutputSinks.Buffer output,
            @NotNull final ProvenanceDetail detail) {
        try {
            final ExpansionBuilder builder = this.sources.beginExpansion(callSite, name, kind)
                    .layout(ExpansionLayout.TEXT)
                    .detail(detail);
            if (definition != null) {
                builder.definition(definition);
            }
            output.appendTo(this.sources, builder);
            return builder.finish();
        } catch (final SourceLimitException failure) {
            this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
            this.stop(false);
            throw this.stopSignal;
        }
    }

    /**
     * Polls cancellation and charges one preprocessing step, or stops before a refused step.
     *
     * @param anchor the operation's diagnostic anchor
     */
    private void chargeStep(@NotNull final Span anchor) {
        this.ensureRunning();
        this.poll(anchor);
        if (this.steps >= this.config.limits().maxSteps()) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.STEP_LIMIT_EXCEEDED,
                    anchor,
                    Arg.number("limit", this.config.limits().maxSteps()));
            this.recordProof(proof);
            this.stop(true);
            throw this.stopSignal;
        }
        if (this.budget != null) {
            try {
                this.budget.step();
            } catch (final BudgetExceededException failure) {
                this.recordProof(PreprocessReporting.budgetExhausted(this.diagnostics, failure, anchor));
                this.stop(true);
                throw this.stopSignal;
            }
        }
        this.steps++;
    }

    /**
     * Finds one delimiter while charging every examined candidate to bounded cancellation polling.
     *
     * <p>Delimited scans can examine a long suffix without copying it. Charging candidates here keeps cancellation
     * responsive and makes the scan's work observable independently of elapsed machine time.
     *
     * @param text text to search
     * @param delimiter non-empty delimiter to locate
     * @param start inclusive search offset
     * @param end exclusive search limit
     * @param anchor source span used when cancellation or a budget aborts
     * @return first delimiter offset, or {@code -1} when absent before {@code end}
     */
    private int findDelimiter(@NotNull final String text,
            @NotNull final String delimiter,
            final int start,
            final int end,
            @NotNull final Span anchor) {
        final int lastStart = end - delimiter.length();
        for (int index = start; index <= lastStart; index++) {
            this.polledScan(1, anchor);
            if (text.startsWith(delimiter, index)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Polls cancellation and the external budget without charging work.
     *
     * @param anchor the current operation's diagnostic anchor
     */
    private void poll(@NotNull final Span anchor) {
        this.cancellation.checkCancelled();
        if (this.budget != null) {
            try {
                this.budget.check();
            } catch (final BudgetExceededException failure) {
                this.recordProof(PreprocessReporting.budgetExhausted(this.diagnostics, failure, anchor));
                this.stop(true);
                throw this.stopSignal;
            }
        }
    }

    /**
     * Advances scanned-character polling thresholds and performs every crossed poll.
     *
     * @param count the newly scanned UTF-16 count
     * @param anchor the scanned source anchor
     */
    private void polledScan(final int count, @NotNull final Span anchor) {
        if (count <= 0) {
            return;
        }
        this.scannedChars = this.scannedChars > Long.MAX_VALUE - count
                ? Long.MAX_VALUE
                : this.scannedChars + count;
        while (this.scannedChars >= this.nextScanPoll) {
            this.poll(anchor);
            if (this.nextScanPoll > Long.MAX_VALUE - SCAN_POLL_INTERVAL) {
                this.nextScanPoll = Long.MAX_VALUE;
                return;
            }
            this.nextScanPoll += SCAN_POLL_INTERVAL;
        }
    }

    /**
     * Appends a source range after output-limit accounting and scan polling.
     *
     * @param destination the destination sink
     * @param source the live or pending source
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     * @param role the copied segment role for live sources
     */
    private void appendSource(@NotNull final Sink destination,
            @NotNull final TextSource source,
            final int start,
            final int end,
            @NotNull final SegmentRole role) {
        if (start == end) {
            return;
        }
        final Span anchor = source.publicSpan(start, end);
        this.polledScan(end - start, anchor);
        this.requireOutputCapacity(destination, end - start, anchor);
        source.appendRange(destination.buffer, start, end, role);
    }

    /**
     * Appends a live source range to one sink.
     *
     * @param destination the output sink
     * @param unit the source unit
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     * @param role definition or argument provenance
     * @param anchor the output-limit anchor
     */
    private void appendLiveRange(@NotNull final Sink destination,
            @NotNull final SourceUnit unit,
            final int start,
            final int end,
            @NotNull final SegmentRole role,
            @NotNull final Span anchor) {
        if (start == end) {
            return;
        }
        this.polledScan(end - start, anchor);
        this.requireOutputCapacity(destination, end - start, anchor);
        destination.buffer.appendCopied(this.sources, unit.span(start, end), role);
    }

    /**
     * Appends synthesized output after limit accounting.
     *
     * @param destination the output sink
     * @param text the synthesized text
     * @param anchor the optional provenance anchor
     * @param limitAnchor the diagnostic anchor
     */
    private void appendSynthesized(@NotNull final Sink destination,
            @NotNull final String text,
            @Nullable final Span anchor,
            @NotNull final Span limitAnchor) {
        this.requireOutputCapacity(destination, text.length(), limitAnchor);
        destination.buffer.appendSynthesized(text, anchor);
    }

    /**
     * Appends a completed buffer after output-limit accounting.
     *
     * @param destination the output sink
     * @param source the completed source buffer
     * @param anchor the output-limit anchor
     */
    private void appendBuffer(@NotNull final Sink destination,
            @NotNull final OutputSinks.Buffer source,
            @NotNull final Span anchor) {
        this.requireOutputCapacity(destination, source.length(), anchor);
        destination.buffer.append(source);
    }

    /**
     * Checks one sink's shared total-output counter before an append.
     *
     * @param destination the sink and counter
     * @param additional the proposed UTF-16 append length
     * @param anchor the diagnostic anchor
     */
    private void requireOutputCapacity(@NotNull final Sink destination,
            final int additional,
            @NotNull final Span anchor) {
        this.ensureRunning();
        if ((long) destination.counter.count + additional <= destination.counter.limit) {
            destination.counter.count += additional;
            return;
        }
        final ErrorReported proof = this.diagnostics.error(
                PreprocessCodes.OUTPUT_LIMIT_EXCEEDED,
                anchor,
                Arg.number("limit", destination.counter.limit),
                Arg.text("unit", CHARACTERS));
        this.recordProof(proof);
        this.stop(true);
        throw this.stopSignal;
    }

    /**
     * Keeps an offending invocation verbatim after an abort when it still fits, without reporting a second limit.
     *
     * @param destination the current output sink
     * @param source the invocation source
     * @param start the invocation start
     * @param end the invocation end
     */
    private void appendAfterStop(@NotNull final Sink destination,
            @NotNull final TextSource source,
            final int start,
            final int end) {
        final int length = end - start;
        if ((long) destination.counter.count + length > destination.counter.limit) {
            return;
        }
        destination.counter.count += length;
        source.appendRange(destination.buffer, start, end, SegmentRole.ARGUMENT);
    }

    /**
     * Records sticky stop state and its budget-exhaustion classification.
     *
     * @param exhausted whether a preprocessing budget or engine limit caused the stop
     */
    private void stop(final boolean exhausted) {
        this.stopped = true;
        this.budgetExhausted = exhausted;
    }

    /**
     * Retains the first non-null effective error proof.
     *
     * @param proof the optional emitted proof
     */
    private void recordProof(@Nullable final ErrorReported proof) {
        if (this.errorProof == null && proof != null) {
            this.errorProof = proof;
        }
    }

    /**
     * Increments one painted macro-name count.
     *
     * @param name the macro name entering expansion
     */
    private void paint(@NotNull final String name) {
        this.paint.merge(name, 1, Integer::sum);
    }

    /**
     * Decrements one painted macro-name count.
     *
     * @param name the macro name leaving expansion
     * @throws IllegalStateException if the name was not painted
     */
    private void unpaint(@NotNull final String name) {
        final Integer count = this.paint.get(name);
        if (count == null) {
            throw new IllegalStateException("macro paint underflow for " + name);
        }
        if (count == 1) {
            this.paint.remove(name);
        } else {
            this.paint.put(name, count - 1);
        }
    }

    /**
     * Loads and registers one resolved include after depth validation.
     *
     * @param context the active directive context
     * @param line the include directive
     * @param requestText the exact request text
     * @param id the canonical resolved target
     * @param structural whether the child gets an isolated environment
     * @return an entry or reported failure
     */
    @NotNull
    private TextualInclude loadInclude(@NotNull final CallbackContext context,
            @NotNull final DirectiveLine line,
            @NotNull final String requestText,
            @NotNull final ResourceId id,
            final boolean structural) {
        final int includeDepth = this.units.size() - 1;
        if (includeDepth + 1 > this.config.limits().maxIncludeDepth()) {
            final ErrorReported proof = PreprocessReporting.depthExceeded(
                    this.diagnostics,
                    line.line(),
                    this.config.limits().maxIncludeDepth(),
                    this.includeChain(0));
            this.recordProof(proof);
            this.addInclude(line, requestText, id, null, IncludeEdgeKind.FAILED);
            return new TextualInclude.Failed(IncludeFailure.DEPTH_EXCEEDED, proof);
        }
        final LoadResult load = this.snapshot.load(id, this.cancellation);
        if (load instanceof LoadResult.Failed failed) {
            final ErrorReported proof = SourceReports.loadFailed(this.diagnostics, failed.problem(), line.line());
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
        final HandlerCall call = Objects.requireNonNull(this.handlerCall, "handlerCall");
        call.enterables.add(new Enterable(unit, structural, new IncludeLink(line.line(), id)));
        return new TextualInclude.Enter(unit);
    }

    /**
     * Records one include edge in processing order.
     *
     * @param line the include directive
     * @param requestText the exact request
     * @param target the optional canonical target
     * @param unit the optional entered or cached unit
     * @param kind the observed edge kind
     */
    private void addInclude(@NotNull final DirectiveLine line,
            @NotNull final String requestText,
            @Nullable final ResourceId target,
            @Nullable final de.splatgames.aether.nodes.source.SourceId unit,
            @NotNull final IncludeEdgeKind kind) {
        this.report.addInclude(new IncludeEdge(line.line(), requestText, target, unit, kind));
    }

    /**
     * Finds a canonical resource on the active unit stack.
     *
     * @param resource the target identity
     * @return its outermost active frame index, or {@code -1}
     */
    private int activeResourceIndex(@NotNull final ResourceId resource) {
        for (int index = 0; index < this.units.size(); index++) {
            if (resource.equals(this.units.get(index).unit.resource())) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Builds an entered-link chain from one active frame through the current frame.
     *
     * @param first the first frame index to inspect
     * @return links in outermost-to-innermost order
     */
    @NotNull
    private List<IncludeLink> includeChain(final int first) {
        final ArrayList<IncludeLink> chain = new ArrayList<>();
        for (int index = Math.max(0, first); index < this.units.size(); index++) {
            final IncludeLink link = this.units.get(index).enteredBy;
            if (link != null) {
                chain.add(link);
            }
        }
        return List.copyOf(chain);
    }

    /**
     * Registers the final assembly or creates an empty fallback after a source-limit failure.
     *
     * @return the assembled output unit or standalone fallback
     */
    @NotNull
    private SourceUnit finishOutput() {
        final String name = "<preprocessed " + this.root.name() + ">";
        try {
            final ExpansionBuilder builder = this.sources
                    .beginExpansion(this.root.span(), name, ExpansionKind.PREPROCESSED_OUTPUT)
                    .unitName(name)
                    .layout(ExpansionLayout.TEXT)
                    .detail(this.config.detail());
            this.assembly.appendTo(this.sources, builder);
            return builder.finish();
        } catch (final SourceLimitException failure) {
            this.recordProof(SourceReports.limitExceeded(this.diagnostics, failure));
            this.budgetExhausted = false;
            return SourceUnit.standalone(SourceText.of(name, ""));
        }
    }

    /**
     * Returns conditional inactive ranges, or an empty list without configured conditionals.
     *
     * @return the immutable range snapshot
     */
    @NotNull
    private List<Span> inactiveRanges() {
        return this.conditionals == null ? List.of() : this.conditionals.inactiveRanges();
    }

    /**
     * Finds the first CR or LF in a bounded frame range.
     *
     * @param text the scanned text
     * @param start the inclusive range start
     * @param end the exclusive frame end
     * @param anchor source span used when cancellation or a budget aborts
     * @return the terminator start, or {@code end}
     */
    private int lineContentLimit(@NotNull final String text,
            final int start,
            final int end,
            @NotNull final Span anchor) {
        for (int index = start; index < end; index++) {
            this.polledScan(1, anchor);
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                return index;
            }
        }
        return end;
    }

    /**
     * Finds the final complete delimiter occurrence in one bounded physical line.
     *
     * <p>A reverse character scan keeps the search inside the line, unlike the unbounded two-argument
     * {@code String.lastIndexOf} overload. Callers cache the result for the line, so repeated malformed candidates do
     * not repeat a suffix scan.
     *
     * @param text the scanned text
     * @param delimiter the non-empty delimiter
     * @param start the inclusive line start
     * @param end the exclusive line-content end
     * @param anchor source span used when cancellation or a budget aborts
     * @return the final delimiter start, or {@code -1} when it is absent
     */
    private int lastDelimiterStart(@NotNull final String text,
            @NotNull final String delimiter,
            final int start,
            final int end,
            @NotNull final Span anchor) {
        for (int index = end - delimiter.length(); index >= start; index--) {
            this.polledScan(1, anchor);
            if (text.regionMatches(index, delimiter, 0, delimiter.length())) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Finds the final occurrence of one argument-list closing character in a bounded physical line.
     *
     * @param text the scanned text
     * @param value the closing character
     * @param start the inclusive line start
     * @param end the exclusive line-content end
     * @param anchor source span used when cancellation or a budget aborts
     * @return the final character offset, or {@code -1} when it is absent
     */
    private int lastCharacter(@NotNull final String text,
            final char value,
            final int start,
            final int end,
            @NotNull final Span anchor) {
        for (int index = end - 1; index >= start; index--) {
            this.polledScan(1, anchor);
            if (text.charAt(index) == value) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns the offset after one bounded LF, CR, or CRLF terminator.
     *
     * @param text the scanned text
     * @param start the terminator start or frame end
     * @param end the exclusive frame end
     * @return the offset after the terminator, or {@code end}
     */
    private static int lineTerminatorEnd(@NotNull final String text, final int start, final int end) {
        if (start >= end) {
            return end;
        }
        return text.charAt(start) == '\r' && start + 1 < end && text.charAt(start + 1) == '\n'
                ? start + 2
                : start + 1;
    }

    /**
     * Reports whether ordinary line content is significant to include-guard detection.
     *
     * @param text the source text
     * @param start the inclusive line start
     * @param end the exclusive content end
     * @return {@code true} for any code unit other than space or tab
     */
    private static boolean containsSignificant(@NotNull final String text,
            final int start,
            final int end) {
        for (int index = start; index < end; index++) {
            if (!TextNames.isHorizontalSpace(text.charAt(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adapts condition evaluation and argument diagnostics to the conditional stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Host implements ConditionalHost {

        /**
         * Creates one stateless session-bound host adapter.
         */
        private Host() {
        }

        /**
         * Evaluates one expression-style condition.
         *
         * @param line the non-empty conditional line
         * @return the non-null evaluator result
         * @throws NullPointerException if the evaluator returns {@code null}
         */
        @NotNull
        @Override
        public Condition evaluate(@NotNull final DirectiveLine line) {
            final CallbackContext context = new CallbackContext(
                    TextSession.this, CallbackContext.Kind.CONDITION, line.unit(), line, line.name());
            try {
                final Condition condition = Objects.requireNonNull(
                        TextSession.this.config.conditionEvaluator(), "conditionEvaluator").evaluate(context, line);
                if (condition == null) {
                    throw new NullPointerException("condition");
                }
                if (condition instanceof Condition.Invalid invalid) {
                    TextSession.this.recordProof(invalid.proof());
                }
                return condition;
            } finally {
                context.invalidate();
            }
        }

        /**
         * Parses and tests one defined-family macro name.
         *
         * <p>Kept in step with {@code TokenSession.TokenConditionalHost.isDefined}; each host adapts the same
         * conditional contract to its engine's token or text representation.
         *
         * @param line the conditional line
         * @return true, false, or an already-reported invalid result
         */
        @NotNull
        @Override
        public Condition isDefined(@NotNull final DirectiveLine line) {
            final String argument = line.argumentText();
            if (argument.isEmpty() || !TextNames.isMacroNameStart(argument.charAt(0))) {
                final Span anchor = argument.isEmpty() ? line.nameSpan() : line.argument();
                final ErrorReported proof = TextSession.this.diagnostics.error(
                        PreprocessCodes.DIRECTIVE_EXPECTS,
                        anchor,
                        Arg.keyword("directive", line.name()),
                        Arg.text("expected", "a macro name"));
                TextSession.this.recordProof(proof);
                return new Condition.Invalid(proof);
            }
            int end = 1;
            while (end < argument.length() && TextNames.isMacroNamePart(argument.charAt(end))) {
                end++;
            }
            int extra = end;
            while (extra < argument.length() && TextNames.isHorizontalSpace(argument.charAt(extra))) {
                extra++;
            }
            if (extra < argument.length()) {
                final Span extraSpan = line.unit().span(line.argument().start() + extra, line.argument().end());
                TextSession.this.recordProof(TextSession.this.diagnostics.report(
                        PreprocessCodes.EXTRA_DIRECTIVE_TEXT,
                        extraSpan,
                        Arg.keyword("directive", line.name())));
            }
            final String name = argument.substring(0, end);
            return Condition.of(TextSession.this.currentEnvironment.containsKey(name));
        }

        /**
         * Reports extra text on an active {@code else} or {@code endif}.
         *
         * @param line the line with an argument
         */
        @Override
        public void extraArgument(@NotNull final DirectiveLine line) {
            TextSession.this.recordProof(TextSession.this.diagnostics.report(
                    PreprocessCodes.EXTRA_DIRECTIVE_TEXT,
                    line.argument(),
                    Arg.keyword("directive", line.name())));
        }
    }

    /**
     * Abstracts exact text and provenance for live and pending scan sources.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface TextSource permits LiveSource, PendingSource {

        /**
         * Returns complete scan text.
         *
         * @return the immutable source text
         */
        @NotNull
        String text();

        /**
         * Returns complete source length.
         *
         * @return the UTF-16 length
         */
        int length();

        /**
         * Returns the unit exposed to a procedural callback.
         *
         * @return the exact live unit or pending top-level call-site unit
         */
        @NotNull
        SourceUnit currentUnit();

        /**
         * Reports whether spans can identify exact source offsets.
         *
         * @return {@code true} for a live unit source
         */
        boolean isLive();

        /**
         * Returns the public span for one source range.
         *
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @return the exact live span or pending top-level call site
         */
        @NotNull
        Span publicSpan(final int start, final int end);

        /**
         * Appends one source range to a piece buffer.
         *
         * @param destination the receiving piece buffer
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @param role the copied role for live text
         */
        void appendRange(@NotNull final OutputSinks.Buffer destination,
                final int start,
                final int end,
                @NotNull final SegmentRole role);
    }

    /**
     * Adapts one live source unit to substitution scanning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class LiveSource implements TextSource {

        /**
         * Stores the exact live unit.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Stores its materialized immutable string.
         */
        @NotNull
        private final String text;

        /**
         * Creates a live source adapter.
         *
         * @param unit the live unit
         */
        private LiveSource(@NotNull final SourceUnit unit) {
            this.unit = unit;
            this.text = unit.text().asString();
        }

        /**
         * Returns the unit's materialized text.
         *
         * @return the immutable source text
         */
        @NotNull
        @Override
        public String text() {
            return this.text;
        }

        /**
         * Returns the unit's complete length.
         *
         * @return the UTF-16 length
         */
        @Override
        public int length() {
            return this.text.length();
        }

        /**
         * Returns the exact live unit.
         *
         * @return the live source unit
         */
        @NotNull
        @Override
        public SourceUnit currentUnit() {
            return this.unit;
        }

        /**
         * Reports that source offsets map exactly to the unit.
         *
         * @return {@code true}
         */
        @Override
        public boolean isLive() {
            return true;
        }

        /**
         * Returns an exact span in the unit.
         *
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @return the exact live span
         */
        @NotNull
        @Override
        public Span publicSpan(final int start, final int end) {
            return this.unit.span(start, end);
        }

        /**
         * Appends one exact copied range.
         *
         * @param destination the receiving piece buffer
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @param role the copied segment role
         */
        @Override
        public void appendRange(@NotNull final OutputSinks.Buffer destination,
                final int start,
                final int end,
                @NotNull final SegmentRole role) {
            destination.appendCopied(TextSession.this.sources, this.unit.span(start, end), role);
        }
    }

    /**
     * Adapts unregistered expansion pieces to substitution scanning.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class PendingSource implements TextSource {

        /**
         * Stores unregistered source pieces.
         */
        @NotNull
        private final OutputSinks.Buffer pieces;

        /**
         * Stores materialized pending text.
         */
        @NotNull
        private final String text;

        /**
         * Stores the top-level live call site exposed by callback spans.
         */
        @NotNull
        private final Span callSite;

        /**
         * Stores the live call-site unit.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Creates a pending source adapter.
         *
         * @param pieces the unregistered expansion pieces
         * @param callSite the top-level live call site
         */
        private PendingSource(@NotNull final OutputSinks.Buffer pieces, @NotNull final Span callSite) {
            this.pieces = pieces;
            this.text = pieces.text();
            this.callSite = callSite;
            this.unit = TextSession.this.sources.unit(callSite.unit());
        }

        /**
         * Returns the pending pieces' materialized text.
         *
         * @return the immutable source text
         */
        @NotNull
        @Override
        public String text() {
            return this.text;
        }

        /**
         * Returns the pending text's complete length.
         *
         * @return the UTF-16 length
         */
        @Override
        public int length() {
            return this.text.length();
        }

        /**
         * Returns the unit containing the top-level call site.
         *
         * @return the live call-site unit
         */
        @NotNull
        @Override
        public SourceUnit currentUnit() {
            return this.unit;
        }

        /**
         * Reports that pending offsets have no registered source unit.
         *
         * @return {@code false}
         */
        @Override
        public boolean isLive() {
            return false;
        }

        /**
         * Returns the top-level call site after validating the pending range.
         *
         * @param start the inclusive pending offset
         * @param end the exclusive pending offset
         * @return the top-level live call site
         */
        @NotNull
        @Override
        public Span publicSpan(final int start, final int end) {
            Objects.checkFromToIndex(start, end, this.text.length());
            return this.callSite;
        }

        /**
         * Appends a provenance-preserving slice of the pending pieces.
         *
         * @param destination the receiving piece buffer
         * @param start the inclusive pending offset
         * @param end the exclusive pending offset
         * @param role ignored because each pending piece retains its original role
         */
        @Override
        public void appendRange(@NotNull final OutputSinks.Buffer destination,
                final int start,
                final int end,
                @NotNull final SegmentRole role) {
            destination.appendSlice(this.pieces, start, end);
        }
    }

    /**
     * Stores parsed invocation source and bounds shared by callback views and expansion logic.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class InvocationData {

        /**
         * Stores the invocation's live or pending source.
         */
        @NotNull
        private final TextSource source;

        /**
         * Stores the opening delimiter start.
         */
        private final int start;

        /**
         * Stores the completed parser result.
         */
        @NotNull
        private final SubstitutionParser.Invocation parsed;

        /**
         * Stores exact source text.
         */
        @NotNull
        private final String text;

        /**
         * Stores the exact parsed macro name.
         */
        @NotNull
        private final String name;

        /**
         * Stores the public exact or top-level call site.
         */
        @NotNull
        private final Span callSite;

        /**
         * Stores public exact or collapsed argument spans.
         */
        @NotNull
        private final List<Span> publicArgumentSpans;

        /**
         * Creates immutable invocation data.
         *
         * @param source the live or pending source
         * @param start the opening delimiter start
         * @param parsed the complete parser result
         * @param text the complete source text
         */
        private InvocationData(@NotNull final TextSource source,
                final int start,
                @NotNull final SubstitutionParser.Invocation parsed,
                @NotNull final String text) {
            this.source = source;
            this.start = start;
            this.parsed = parsed;
            this.text = text;
            this.name = text.substring(parsed.nameStart(), parsed.nameEnd());
            this.callSite = source.publicSpan(start, parsed.end());
            final ArrayList<Span> spans = new ArrayList<>(parsed.argumentCount());
            for (int index = 0; index < parsed.argumentCount(); index++) {
                spans.add(source.publicSpan(parsed.argumentStart(index), parsed.argumentEnd(index)));
            }
            this.publicArgumentSpans = List.copyOf(spans);
        }

        /**
         * Returns the exact macro name.
         *
         * @return the parsed name
         */
        @NotNull
        public String name() {
            return this.name;
        }

        /**
         * Returns the public call site.
         *
         * @return the exact or collapsed call site
         */
        @NotNull
        public Span callSite() {
            return this.callSite;
        }

        /**
         * Returns public argument spans.
         *
         * @return the immutable argument list
         */
        @NotNull
        public List<Span> publicArgumentSpans() {
            return this.publicArgumentSpans;
        }

        /**
         * Returns exact argument text.
         *
         * @param index the zero-based argument index
         * @return the exact trimmed text
         */
        @NotNull
        public String argumentText(final int index) {
            return this.text.substring(this.argumentStart(index), this.argumentEnd(index));
        }

        /**
         * Returns parsed argument count.
         *
         * @return zero without a list, otherwise separators plus one
         */
        public int argumentCount() {
            return this.parsed.argumentCount();
        }

        /**
         * Reports whether explicit argument punctuation occurred.
         *
         * @return {@code true} for an argument list
         */
        public boolean hasArgumentList() {
            return this.parsed.hasArgumentList();
        }

        /**
         * Returns one argument start.
         *
         * @param index the argument index
         * @return the inclusive source offset
         */
        public int argumentStart(final int index) {
            return this.parsed.argumentStart(index);
        }

        /**
         * Returns one argument end.
         *
         * @param index the argument index
         * @return the exclusive source offset
         */
        public int argumentEnd(final int index) {
            return this.parsed.argumentEnd(index);
        }

        /**
         * Returns the complete invocation end.
         *
         * @return the offset after the closing delimiter
         */
        public int end() {
            return this.parsed.end();
        }
    }

    /**
     * Holds one macro's own output and sticky per-invocation overflow state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class InvocationBuild {

        /**
         * Stores the macro name used in overflow diagnostics.
         */
        @NotNull
        private final String name;

        /**
         * Stores the invocation call site used in overflow diagnostics.
         */
        @NotNull
        private final Span callSite;

        /**
         * Stores output pieces before rescanning.
         */
        @NotNull
        private final OutputSinks.Buffer output = new OutputSinks.Buffer();

        /**
         * Records whether output overflow was reported.
         */
        private boolean overflowed;

        /**
         * Creates an empty per-invocation accumulator.
         *
         * @param name the macro name
         * @param callSite the complete invocation span
         */
        private InvocationBuild(@NotNull final String name, @NotNull final Span callSite) {
            this.name = name;
            this.callSite = callSite;
        }
    }

    /**
     * Stores one entered unit's iterative processing state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnitFrame {

        /**
         * Stores the exact entered unit.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Stores the include link that entered the unit, or {@code null} for root.
         */
        @Nullable
        private final IncludeLink enteredBy;

        /**
         * Records structural environment isolation.
         */
        private final boolean structural;

        /**
         * Stores the includer's environment while structural processing is active.
         */
        @Nullable
        private final Map<String, TextMacro> savedEnvironment;

        /**
         * Stores the assembly offset at structural entry.
         */
        private final int outputStart;

        /**
         * Tracks a conventional textual include guard.
         */
        @NotNull
        private final GuardTracker guard;

        /**
         * Accumulates presentation remaps for the unit.
         */
        @NotNull
        private final ArrayList<LineRemap> remaps = new ArrayList<>();

        /**
         * Stores opaque-region state at the next line start.
         */
        @NotNull
        private DirectiveRecognizer.OpaqueState opaqueState = DirectiveRecognizer.OpaqueState.outside();

        /**
         * Stores the next physical line index.
         */
        private int line;

        /**
         * Stores whether the current line contains significant outside text.
         */
        private boolean significantLine;

        /**
         * Stores a parent directive's deferred terminator start, or {@code -1}.
         */
        private int pendingTerminatorStart = -1;

        /**
         * Stores a parent directive's deferred terminator end, or {@code -1}.
         */
        private int pendingTerminatorEnd = -1;

        /**
         * Stores output length before the parent include directive.
         */
        private int pendingOutputBefore;

        /**
         * Creates one unit frame.
         *
         * @param unit the entered unit
         * @param enteredBy the optional entering include link
         * @param structural whether the frame has an isolated environment
         * @param savedEnvironment the includer's environment for restoration
         * @param outputStart the assembly offset at entry
         * @param guard the configured per-unit include-guard tracker
         */
        private UnitFrame(@NotNull final SourceUnit unit,
                @Nullable final IncludeLink enteredBy,
                final boolean structural,
                @Nullable final Map<String, TextMacro> savedEnvironment,
                final int outputStart,
                @NotNull final GuardTracker guard) {
            this.unit = unit;
            this.enteredBy = enteredBy;
            this.structural = structural;
            this.savedEnvironment = savedEnvironment;
            this.outputStart = outputStart;
            this.guard = guard;
        }
    }

    /**
     * Shares one output limit count between a destination and nested collectors.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {

        /**
         * Stores the inclusive maximum output count.
         */
        private final int limit;

        /**
         * Stores accepted output count.
         */
        private int count;

        /**
         * Creates an empty counter.
         *
         * @param limit the positive output limit
         */
        private Counter(final int limit) {
            this.limit = limit;
        }
    }

    /**
     * Couples one piece buffer to a possibly shared output-limit counter.
     *
     * @param buffer the physical destination
     * @param counter the shared limit counter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Sink(@NotNull OutputSinks.Buffer buffer, @NotNull Counter counter) {

        /**
         * Validates both sink components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Sink {
            Objects.requireNonNull(buffer, "buffer");
            Objects.requireNonNull(counter, "counter");
        }
    }

    /**
     * Marks whether substitution or escaping changed one scanned range.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScanOutcome {

        /**
         * Records whether any successful expansion, escape, or empty undefined invocation changed text.
         */
        private boolean changed;

        /**
         * Creates an unchanged outcome.
         */
        private ScanOutcome() {
        }
    }

    /**
     * Represents one item on the explicit substitution work stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Work permits ScanWork, ActionWork {
    }

    /**
     * Stores one mutable scan range on the explicit work stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScanWork implements Work {

        /**
         * Stores the scanned source.
         */
        @NotNull
        private final TextSource source;

        /**
         * Stores the exclusive scan end.
         */
        private final int end;

        /**
         * Stores the current physical line's content end, or {@code -1} before it is discovered.
         */
        private int lineLimit = -1;

        /**
         * Stores the current physical line's final closing-delimiter start, or an undiscovered sentinel.
         */
        private int lastClose = Integer.MIN_VALUE;

        /**
         * Stores the current physical line's final argument-list closer, or an undiscovered sentinel.
         */
        private int lastArgumentClose = Integer.MIN_VALUE;

        /**
         * Stores the current physical line's next escape start, {@code -1}, or an undiscovered sentinel.
         */
        private int nextEscape = Integer.MIN_VALUE;

        /**
         * Stores nested openers known to have no matching close in the current physical line.
         */
        @NotNull
        private final Set<Integer> unclosedOpeners = new HashSet<>();

        /**
         * Stores the destination sink.
         */
        @NotNull
        private final Sink destination;

        /**
         * Stores the expansion depth before this source.
         */
        private final int depth;

        /**
         * Stores names protected by the enclosing context expansion.
         */
        @NotNull
        private final Set<String> protectedNames;

        /**
         * Stores shared changed-state output.
         */
        @NotNull
        private final ScanOutcome outcome;

        /**
         * Stores the next scan position.
         */
        private int position;

        /**
         * Creates one scan frame.
         *
         * @param source the live or pending source
         * @param start the inclusive scan start
         * @param end the exclusive scan end
         * @param destination the output sink
         * @param depth the expansion depth before this source
         * @param protectedNames names retained verbatim
         * @param outcome shared changed-state output
         */
        private ScanWork(@NotNull final TextSource source,
                final int start,
                final int end,
                @NotNull final Sink destination,
                final int depth,
                @NotNull final Set<String> protectedNames,
                @NotNull final ScanOutcome outcome) {
            this.source = source;
            this.position = start;
            this.end = end;
            this.destination = destination;
            this.depth = depth;
            this.protectedNames = protectedNames;
            this.outcome = outcome;
        }
    }

    /**
     * Enumerates completion work scheduled around one expansion scan.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Action {

        /**
         * Removes a macro name from the active paint set.
         */
        UNPAINT,

        /**
         * Flushes a top-level pending collector according to the detail mode.
         */
        FLUSH
    }

    /**
     * Stores one completion action on the explicit substitution work stack.
     *
     * @param action the action kind
     * @param name the macro name
     * @param source the optional collector source
     * @param destination the optional parent destination
     * @param callSite the optional top-level call site
     * @param definition the optional usable definition site
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ActionWork(@NotNull Action action,
            @NotNull String name,
            @Nullable Sink source,
            @Nullable Sink destination,
            @Nullable Span callSite,
            @Nullable Span definition) implements Work {

        /**
         * Validates required action and name values.
         *
         * @throws NullPointerException if {@code action} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ActionWork {
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * Describes one successful macro expansion scheduled for rescanning.
     *
     * @param source the live or pending expansion source
     * @param collector the optional top-level pending collector
     * @param name the painted macro name
     * @param callSite the public call site
     * @param definition the optional usable definition site
     * @param depth the expansion depth of the scheduled source
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExpansionPlan(@NotNull TextSource source,
            @Nullable Sink collector,
            @NotNull String name,
            @NotNull Span callSite,
            @Nullable Span definition,
            int depth) {

        /**
         * Validates required expansion-plan components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ExpansionPlan {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(callSite, "callSite");
        }
    }

    /**
     * Stores one include capability returned during the active handler call.
     *
     * @param unit the exact included unit
     * @param structural whether entry isolates the environment
     * @param enteredBy the include-chain link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Enterable(@NotNull SourceUnit unit,
            boolean structural,
            @NotNull IncludeLink enteredBy) {

        /**
         * Validates capability components.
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
     * Tracks include units that one directive handler may return in an enter outcome.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HandlerCall {

        /**
         * Stores enterable capabilities in call order.
         */
        @NotNull
        private final ArrayList<Enterable> enterables = new ArrayList<>();

        /**
         * Creates an empty handler-call capability set.
         */
        private HandlerCall() {
        }

        /**
         * Finds a capability by source-unit identity.
         *
         * @param unit the outcome unit
         * @return the matching capability, or {@code null}
         */
        @Nullable
        private Enterable find(@NotNull final SourceUnit unit) {
            for (final Enterable enterable : this.enterables) {
                if (enterable.unit == unit) {
                    return enterable;
                }
            }
            return null;
        }
    }

    /**
     * Stores one structural include's reusable output pieces and source unit.
     *
     * @param unit the included source unit
     * @param output the completed output slice
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CachedInclude(@NotNull SourceUnit unit, @NotNull OutputSinks.Buffer output) {

        /**
         * Validates both cached values.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private CachedInclude {
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(output, "output");
        }
    }
}

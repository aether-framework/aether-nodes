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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Reportable;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Collects diagnostics through policy mapping, speculation, deduplication, visibility limits and a sink.
 *
 * <p>Every emission follows one deterministic path. Errors and bugs are never lowered or suppressed. Lint policy is
 * resolved before warning promotion and minimum-severity filtering. Non-bug diagnostics emitted in a speculation are
 * buffered. Exact duplicates are dropped only at a root collector. Error and warning limits hide complete diagnostics
 * after their visible ledger is full while continuing to count them; {@code AN1101} or {@code AN1102} is delivered
 * once when the corresponding limit is crossed.
 *
 * <h2>Basic collection</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=collectErrors :
 * final Diagnostics diagnostics = Diagnostics.create();
 * final ErrorReported proof = diagnostics.error(span, "expected an expression");
 * final DiagnosticList result = diagnostics.finish();
 * return result.size() + ":" + diagnostics.vouchesFor(proof);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * {@link #finish()} flushes stashed diagnostics, conditionally reports delayed bugs and detects leaked builders,
 * unclosed speculations and unjoined forks. It is idempotent and returns the same {@link DiagnosticList} instance.
 * Emission, building, speculation, stashing and forking reject use after finish. Pure severity queries remain legal on
 * a finished root collector.
 *
 * <h2>Thread safety and parallel work</h2>
 * A collector is mutable and confined to one thread. {@link #fork()} creates a child confined to its worker thread;
 * the parent thread later calls {@link #join(Diagnostics)}. Children always buffer accepted diagnostics and never call
 * the root sink. Joining children in a fixed order defines output order. The only cross-thread state is the root's
 * volatile error-saturation flag, exposed by {@link #isSaturated()}.
 *
 * <h2>Memory and cost</h2>
 * A fresh root collector lazily allocates all variable-sized state. Emission is constant-time on average apart from
 * sink work and structural hashing. {@link #emitAll(Iterable)} is linear in the caller-supplied element count and has
 * no cancellation overload because the diagnostic package cannot depend on control APIs.
 * {@link Builder#retain(boolean)} can disable retained output for bounded-memory streaming while preserving exact
 * counters and sink delivery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticPolicy
 * @see DiagnosticBuilder
 * @see Speculation
 */
public final class Diagnostics {

    /**
     * Maximum simultaneously open speculation frames.
     */
    private static final int MAX_SPECULATION_DEPTH = 1_024;

    /**
     * Maximum nested fork depth.
     */
    private static final int MAX_FORK_DEPTH = 1_024;

    /**
     * Maximum throwable frames retained in an internal-error note.
     */
    private static final int MAX_INTERNAL_ERROR_FRAMES = 16;

    /**
     * Maximum leaked-builder creation sites retained in a finish-time note.
     */
    private static final int MAX_BUILDER_SITES = 10;

    /**
     * Immutable policy shared by a root and all descendants.
     */
    @NotNull
    private final DiagnosticPolicy policy;

    /**
     * Root-only external sink; children never deliver directly.
     */
    @Nullable
    private final DiagnosticSink sink;

    /**
     * Whether a root retains delivered diagnostics; children always buffer.
     */
    private final boolean retain;

    /**
     * Root retained output or child replay buffer, allocated lazily for a root.
     */
    @Nullable
    private ArrayList<Diagnostic> retained;

    /**
     * Child-only indexes whose replay must retain fatal visibility-limit bypass.
     */
    @Nullable
    private BitSet fatalReplay;

    /**
     * Child-only count of replay values processed before a root sink interrupted joining.
     */
    private int replayedAtJoin;

    /**
     * Root-only exact-deduplication membership set, allocated on first accepted value.
     */
    @Nullable
    private Set<Diagnostic> seen;

    /**
     * Deferred diagnostic slots in first-insertion order.
     */
    @Nullable
    private LinkedHashMap<StashSlot, StashEntry> stash;

    /**
     * Delayed host defects in recording order.
     */
    @Nullable
    private ArrayList<DelayedBug> delayed;

    /**
     * Open speculation stack in outermost-to-innermost iteration order.
     */
    @Nullable
    private ArrayDeque<Speculation> speculations;

    /**
     * Outermost frames detached for resumable replay in detachment order.
     */
    @Nullable
    private ArrayList<Speculation> committingSpeculations;

    /**
     * Accepted error and bug count after deduplication at a root.
     */
    private int errorCount;

    /**
     * Accepted warning count after deduplication at a root.
     */
    private int warningCount;

    /**
     * Count dropped by lint allowance or minimum-severity policy.
     */
    private int suppressedCount;

    /**
     * Accepted errors hidden by the root error limit.
     */
    private int hiddenErrorCount;

    /**
     * Accepted warnings hidden by the root warning limit.
     */
    private int hiddenWarningCount;

    /**
     * Root-only visible ERROR ledger; bugs never consume it.
     */
    private int visibleErrors;

    /**
     * Root-only visible WARNING ledger.
     */
    private int visibleWarnings;

    /**
     * Builders registered but not terminally consumed.
     */
    private int openBuilders;

    /**
     * Tracked builder creation sites in registration order.
     */
    @Nullable
    private LinkedHashMap<DiagnosticBuilder, String> openBuilderSites;

    /**
     * Number of open speculation frames inherited from joined children.
     */
    private int abandonedSpeculations;

    /**
     * Inherited speculation buffer sizes in deterministic join order.
     */
    @Nullable
    private ArrayList<Integer> abandonedSpeculationSizes;

    /**
     * Number of direct or inherited child collectors not yet joined.
     */
    private int unjoinedForks;

    /**
     * Whether delayed-bug eligibility was fixed before a possibly failing finish delivery.
     */
    private boolean flushingDelayedBugs;

    /**
     * Whether the current leaked-builder report already reached delivery.
     */
    private boolean unemittedBuildersReported;

    /**
     * Number of detached-commit speculation reports already delivered or retained before sink failure.
     */
    private int reportedCommittingSpeculations;

    /**
     * Number of root-open speculation reports already delivered or retained before sink failure.
     */
    private int reportedOpenSpeculations;

    /**
     * Number of inherited speculation reports already delivered or retained before sink failure.
     */
    private int reportedAbandonedSpeculations;

    /**
     * Whether the current unjoined-fork report already reached delivery.
     */
    private boolean unjoinedForksReported;

    /**
     * Number of currently stashed effective errors.
     */
    private int stashedErrorCount;

    /**
     * Root-only flag observed across worker threads.
     */
    private volatile boolean errorLimitReached;

    /**
     * Root-only warning-limit notification flag.
     */
    private boolean warningLimitReached;

    /**
     * Lazily allocated ultimate collector identity for every proof minted in this tree.
     */
    @Nullable
    private ProofScope rootScope;

    /**
     * Direct parent for a fork, or {@code null} for a root collector.
     */
    @Nullable
    private final Diagnostics parent;

    /**
     * Fork nesting depth, with zero denoting a root.
     */
    private final int depth;

    /**
     * Current collector lifecycle.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Cached root finish result.
     */
    @Nullable
    private DiagnosticList finished;

    /**
     * Cached sink view that routes acceptance back through emission.
     */
    @Nullable
    private DiagnosticSink sinkView;

    /**
     * Creates a root collector from validated builder settings.
     *
     * @param policy the immutable reporting policy
     * @param sink the synchronous root sink
     * @param retain whether root output is retained
     */
    private Diagnostics(@NotNull final DiagnosticPolicy policy, @NotNull final DiagnosticSink sink,
                        final boolean retain) {
        this.policy = policy;
        this.sink = sink;
        this.retain = retain;
        this.parent = null;
        this.depth = 0;
    }

    /**
     * Creates a child collector that always buffers accepted diagnostics for replay.
     *
     * @param parent the direct parent
     */
    private Diagnostics(@NotNull final Diagnostics parent) {
        this.policy = parent.policy;
        this.sink = null;
        this.retain = true;
        this.retained = new ArrayList<>();
        this.rootScope = parent.ensureRootScope();
        this.parent = parent;
        this.depth = parent.depth + 1;
    }

    /**
     * Creates a retaining collector using {@link DiagnosticPolicy#DEFAULT} and a discarding sink.
     *
     * @return a new open collector
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Diagnostics create() {
        return builder().build();
    }

    /**
     * Creates a retaining collector with a policy and a discarding sink.
     *
     * @param policy the immutable reporting policy
     * @return a new open collector
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Diagnostics create(@NotNull final DiagnosticPolicy policy) {
        return builder().policy(policy).build();
    }

    /**
     * Starts a collector builder with the default policy, a discarding sink and retention enabled.
     *
     * @return a new reusable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Emits a codeless error with one unlabeled primary span.
     *
     * @param span the primary source location
     * @param message the exact headline
     * @return the non-null proof for the accepted error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    public ErrorReported error(@NotNull final Span span, @NotNull final String message) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(message, "message");
        return requireProof(this.emit(Diagnostic.builder(Severity.ERROR, Message.text(message))
                .label(Label.primary(span)).build()));
    }

    /**
     * Emits a locationless codeless error.
     *
     * @param message the exact headline
     * @return the non-null proof for the accepted error
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    public ErrorReported error(@NotNull final String message) {
        Objects.requireNonNull(message, "message");
        return requireProof(this.emit(Diagnostic.builder(Severity.ERROR, Message.text(message)).build()));
    }

    /**
     * Emits a codeless warning with one unlabeled primary span.
     *
     * @param span the primary source location
     * @param message the exact headline
     * @return a proof if policy promotes the warning to an error, otherwise {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported warning(@NotNull final Span span, @NotNull final String message) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(message, "message");
        return this.emit(Diagnostic.builder(Severity.WARNING, Message.text(message))
                .label(Label.primary(span)).build());
    }

    /**
     * Emits codeless information with one unlabeled primary span.
     *
     * @param span the primary source location
     * @param message the exact headline
     * @return {@code null}; information is never promoted to an error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported info(@NotNull final Span span, @NotNull final String message) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(message, "message");
        return this.emit(Diagnostic.builder(Severity.INFO, Message.text(message))
                .label(Label.primary(span)).build());
    }

    /**
     * Emits a codeless hint with one unlabeled primary span.
     *
     * @param span the primary source location
     * @param message the exact headline
     * @return {@code null}; a hint is never promoted to an error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported hint(@NotNull final Span span, @NotNull final String message) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(message, "message");
        return this.emit(Diagnostic.builder(Severity.HINT, Message.text(message))
                .label(Label.primary(span)).build());
    }

    /**
     * Emits a codeless bug with an optional primary span.
     *
     * <p>Bugs bypass speculation and visibility limits.
     *
     * @param span the primary source location, or {@code null} for a locationless bug
     * @param message the exact headline
     * @return the non-null proof for the accepted bug
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public ErrorReported bug(@Nullable final Span span, @NotNull final String message) {
        Objects.requireNonNull(message, "message");
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.BUG, Message.text(message));
        if (span != null) {
            builder.label(Label.primary(span));
        }
        return requireProof(this.emit(builder.build()));
    }

    /**
     * Decorates and automatically emits one anchored codeless error.
     *
     * <h4>Decoration</h4>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=decoratedError :
     * final ErrorReported proof = diagnostics.error(span, "invalid declaration", builder -> {
     *     final DiagnosticBuilder _ = builder
     *             .primaryLabel("declaration starts here")
     *             .note("a name is required")
     *             .help("add an identifier after the keyword");
     * });
     * return diagnostics.vouchesFor(proof);
     * }
     * <!-- @formatter:on -->
     * The callback may use mutators but not terminal operations. If it throws, the builder is unregistered and the
     * exception propagates without emitting a diagnostic.
     *
     * @param span the primary source location
     * @param message the exact headline
     * @param decorate the synchronous mutator callback
     * @return the non-null proof for the accepted error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the callback invokes a terminal builder operation or the collector is not open
     */
    @NotNull
    public ErrorReported error(@NotNull final Span span, @NotNull final String message,
                               @NotNull final Consumer<? super DiagnosticBuilder> decorate) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(decorate, "decorate");
        this.requireOpen();
        final DiagnosticBuilder builder = new DiagnosticBuilder(
                this, Severity.ERROR, null, span, Message.text(message), true);
        try {
            decorate.accept(builder);
        } catch (final RuntimeException | Error failure) {
            builder.cancelOwned();
            throw failure;
        }
        return builder.emitOwnedError();
    }

    /**
     * Binds and emits a coded diagnostic whose declared severity is an error or bug.
     *
     * @param code the error or bug code with a non-null template
     * @param span the optional primary source location
     * @param args exactly one argument for every distinct template placeholder
     * @return the non-null proof for the accepted diagnostic
     * @throws NullPointerException if {@code code}, {@code args} or an argument is {@code null}
     * @throws IllegalArgumentException if the code is not declared as an error, has no template or binding fails
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    public ErrorReported error(@NotNull final DiagnosticCode code, @Nullable final Span span,
                               @NotNull final Arg... args) {
        Objects.requireNonNull(code, "code");
        if (!code.defaultSeverity().isError()) {
            throw new IllegalArgumentException("error requires an ERROR or BUG code: " + code.id());
        }
        return requireProof(this.report(code, span, args));
    }

    /**
     * Binds a code template and emits the resulting diagnostic using its declared severity.
     *
     * @param code the code with a non-null template
     * @param span the optional primary source location
     * @param args exactly one argument for every distinct template placeholder
     * @return a proof when the effective severity is an error or bug, otherwise {@code null}
     * @throws NullPointerException if {@code code}, {@code args} or an argument is {@code null}
     * @throws IllegalArgumentException if the code has no template or binding fails
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    @SuppressWarnings("CheckReturnValue")
    public ErrorReported report(@NotNull final DiagnosticCode code, @Nullable final Span span,
                                @NotNull final Arg... args) {
        Objects.requireNonNull(code, "code");
        final MessageTemplate template = code.template();
        if (template == null) {
            throw new IllegalArgumentException("diagnostic code has no message template: " + code.id());
        }
        final Arg[] checked = checkedArgs(args);
        final Diagnostic.Builder builder = Diagnostic.builder(code, template.bind(checked));
        if (span != null) {
            builder.label(Label.primary(span));
        }
        return this.emit(builder.build());
    }

    /**
     * Reports whether a coded occurrence survives lint and minimum-severity policy.
     *
     * <p>The query does not inspect deduplication or limits and changes no counters. It remains legal after a root
     * collector finishes. A lint suppression provider is consulted exactly as it would be during emission.
     *
     * @param code the code to query
     * @param anchor the optional primary span
     * @return {@code true} when policy produces an effective severity
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public boolean isEnabled(@NotNull final DiagnosticCode code, @Nullable final Span anchor) {
        return this.effectiveSeverity(code, anchor) != null;
    }

    /**
     * Computes the effective severity after lint mapping, warning promotion and minimum filtering.
     *
     * <p>The query does not inspect deduplication or limits and changes no counters. Errors and bugs are returned
     * unchanged. A {@code null} result means the occurrence would be suppressed.
     *
     * @param code the code to query
     * @param anchor the optional primary span
     * @return the effective severity, or {@code null} when policy suppresses the occurrence
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalStateException if invoked on a joined child
     */
    @Nullable
    @Contract(pure = true)
    public Severity effectiveSeverity(@NotNull final DiagnosticCode code, @Nullable final Span anchor) {
        this.requireNotJoined();
        Objects.requireNonNull(code, "code");
        return this.mapSeverity(code.defaultSeverity(), code, anchor);
    }

    /**
     * Starts a registered builder with an explicit declared severity.
     *
     * @param severity the severity before reporting policy
     * @param anchor the optional primary source location
     * @param message the immutable headline
     * @return a new open builder
     * @throws NullPointerException if {@code severity} or {@code message} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    @CheckReturnValue
    public DiagnosticBuilder build(@NotNull final Severity severity, @Nullable final Span anchor,
                                   @NotNull final Message message) {
        this.requireOpen();
        return new DiagnosticBuilder(this, Objects.requireNonNull(severity, "severity"), null, anchor,
                Objects.requireNonNull(message, "message"));
    }

    /**
     * Starts a registered builder using a code's declared severity and identity.
     *
     * @param code the code retained on the diagnostic
     * @param anchor the optional primary source location
     * @param message the immutable headline
     * @return a new open builder
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    @CheckReturnValue
    public DiagnosticBuilder build(@NotNull final DiagnosticCode code, @Nullable final Span anchor,
                                   @NotNull final Message message) {
        this.requireOpen();
        Objects.requireNonNull(code, "code");
        return new DiagnosticBuilder(this, code.defaultSeverity(), code, anchor,
                Objects.requireNonNull(message, "message"));
    }

    /**
     * Emits one immutable diagnostic through the complete collection pipeline.
     *
     * @param diagnostic the diagnostic to map and accept
     * @return a proof when an effective error or bug is accepted or deduplicated, otherwise {@code null}
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported emit(@NotNull final Diagnostic diagnostic) {
        this.requireOpen();
        Diagnostic mapped = Objects.requireNonNull(diagnostic, "diagnostic");
        mapped = this.attachCreationSite(mapped);
        final Severity severity = this.mapSeverity(mapped.severity(), mapped.code(), mapped.anchorSpan());
        if (severity == null) {
            this.suppressedCount++;
            return null;
        }
        if (severity != mapped.severity()) {
            mapped = mapped.withSeverity(severity);
        }
        final Speculation speculation = this.currentSpeculation();
        if (speculation != null && severity != Severity.BUG) {
            return speculation.buffer(mapped);
        }
        return this.accept(mapped);
    }

    /**
     * Converts and emits one typed reportable value.
     *
     * @param reportable the synchronous value conversion
     * @return a proof when an effective error or bug is accepted, otherwise {@code null}
     * @throws NullPointerException if {@code reportable} or its result is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported emit(@NotNull final Reportable reportable) {
        Objects.requireNonNull(reportable, "reportable");
        final Diagnostic diagnostic = Objects.requireNonNull(
                reportable.toDiagnostic(), "reportable.toDiagnostic()");
        return this.emit(diagnostic);
    }

    /**
     * Emits diagnostics in iteration order and reports whether any effective error was accepted.
     *
     * <p>Runtime is linear in the number of supplied elements apart from sink work and diagnostic hashing. The package
     * cannot depend on control APIs, so this caller-supplied iteration has no cancellation overload.
     *
     * @param diagnostics the ordered diagnostic source
     * @return a proof if at least one element produced an effective error or bug, otherwise {@code null}
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported emitAll(@NotNull final Iterable<Diagnostic> diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        ErrorReported proof = null;
        int index = 0;
        for (final Diagnostic diagnostic : diagnostics) {
            final Diagnostic checked = Objects.requireNonNull(diagnostic, "diagnostics[" + index + "]");
            final ErrorReported emitted = this.emit(checked);
            if (emitted != null) {
                proof = emitted;
            }
            index++;
        }
        return proof;
    }

    /**
     * Emits an error or bug immediately and creates a stackless control-flow exception for it.
     *
     * <p>Fatal emission bypasses severity mapping, suppression, speculation and visibility limits. Exact
     * deduplication and counters still apply. A child buffers the diagnostic until join.
     *
     * @param diagnostic the error or bug to emit
     * @return a new stackless exception carrying the accepted diagnostic and proof
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalArgumentException if its severity is not {@link Severity#ERROR} or {@link Severity#BUG}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new")
    public FatalDiagnosticException fatal(@NotNull final Diagnostic diagnostic) {
        this.requireOpen();
        Diagnostic emitted = Objects.requireNonNull(diagnostic, "diagnostic");
        if (!emitted.severity().isError()) {
            throw new IllegalArgumentException("fatal diagnostic must have ERROR or BUG severity");
        }
        emitted = this.attachCreationSite(emitted);
        final ErrorReported proof = requireProof(this.acceptFatal(emitted));
        return new FatalDiagnosticException(emitted, proof);
    }

    /**
     * Records a possible bug that surfaces at finish only when no ordinary error was accepted.
     *
     * <p>The record bypasses open speculation and therefore survives a discarded tentative path.
     *
     * @param span the optional primary source location
     * @param reason the exact defect description
     * @return the root proof, which remains valid because either this bug or another error will surface
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    public ErrorReported delayedBug(@Nullable final Span span, @NotNull final String reason) {
        this.requireOpen();
        Objects.requireNonNull(reason, "reason");
        if (this.delayed == null) {
            this.delayed = new ArrayList<>();
        }
        final String site = this.policy.trackCreationSites() ? CreationSites.capture() : null;
        this.delayed.add(new DelayedBug(span, reason, site));
        return this.ensureRootScope().proof();
    }

    /**
     * Converts an unexpected throwable into an immediate bug diagnostic.
     *
     * <p>Up to 16 frames from the throwable itself are included as one note; causes are not traversed. A
     * {@link StackOverflowError} is converted. Every other {@link VirtualMachineError} is rethrown unchanged because
     * the virtual machine is no longer trustworthy.
     *
     * @param failure the unexpected throwable
     * @param span the optional primary source location
     * @return the non-null proof for the emitted bug
     * @throws NullPointerException if {@code failure} is {@code null}
     * @throws VirtualMachineError if {@code failure} is one other than {@link StackOverflowError}
     * @throws IllegalStateException if the collector is not open
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    public ErrorReported internalError(@NotNull final Throwable failure, @Nullable final Span span) {
        this.requireOpen();
        Objects.requireNonNull(failure, "failure");
        if (failure instanceof final VirtualMachineError virtualMachineError
                && !(failure instanceof StackOverflowError)) {
            throw virtualMachineError;
        }
        final String failureMessage = failure.getMessage() == null ? "no message" : failure.getMessage();
        final Message message = ReportingCodes.INTERNAL_ERROR.template().bind(
                Arg.type("type", failure.getClass().getName()), Arg.text("message", failureMessage));
        final Diagnostic.Builder builder = Diagnostic.builder(ReportingCodes.INTERNAL_ERROR, message);
        if (span != null) {
            builder.label(Label.primary(span));
        }
        final String stack = stackNote(failure.getStackTrace());
        if (stack != null) {
            builder.child(Note.note(stack));
        }
        return requireProof(this.emit(builder.build()));
    }

    /**
     * Opens a nested speculation frame.
     *
     * @return a new innermost frame
     * @throws IllegalStateException if the collector is not open or already has 1,024 open frames
     */
    @NotNull
    @CheckReturnValue
    public Speculation speculate() {
        this.requireOpen();
        if (this.speculations != null && this.speculations.size() == MAX_SPECULATION_DEPTH) {
            throw new IllegalStateException("speculation depth exceeds " + MAX_SPECULATION_DEPTH);
        }
        if (this.speculations == null) {
            this.speculations = new ArrayDeque<>();
        }
        final Speculation speculation = new Speculation(this);
        this.speculations.addLast(speculation);
        return speculation;
    }

    /**
     * Defers one policy-mapped diagnostic under a key and its exact anchor.
     *
     * <p>Stashing bypasses open speculation. Replacing the same key and anchor preserves the slot's original flush
     * position and invalidates the replaced proof. Exact deduplication is deferred until finish.
     *
     * @param key the logical stash kind
     * @param diagnostic the diagnostic to map and defer
     * @return a valid proof for a stashed effective error, otherwise {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public ErrorReported stash(@NotNull final StashKey key, @NotNull final Diagnostic diagnostic) {
        this.requireOpen();
        Objects.requireNonNull(key, "key");
        Diagnostic mapped = this.attachCreationSite(Objects.requireNonNull(diagnostic, "diagnostic"));
        final Severity severity = this.mapSeverity(mapped.severity(), mapped.code(), mapped.anchorSpan());
        if (severity == null) {
            this.suppressedCount++;
            return null;
        }
        if (severity != mapped.severity()) {
            mapped = mapped.withSeverity(severity);
        }
        if (this.stash == null) {
            this.stash = new LinkedHashMap<>();
        }
        final ProofScope scope = ProofScope.pending(this.ensureRootScope());
        scope.validate();
        final StashSlot slot = new StashSlot(key, mapped.anchorSpan());
        final StashEntry previous = this.stash.put(slot, new StashEntry(mapped, scope));
        if (previous != null) {
            previous.scope().discard();
            if (previous.diagnostic().severity().isError()) {
                this.stashedErrorCount--;
            }
        }
        if (mapped.severity().isError()) {
            this.stashedErrorCount++;
            return scope.proof();
        }
        return null;
    }

    /**
     * Removes and returns one stashed diagnostic without emitting it.
     *
     * @param key the logical stash kind
     * @param anchor the exact anchor, or {@code null} for a locationless slot
     * @return the removed policy-mapped diagnostic, or {@code null} when no slot matches
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    public Diagnostic steal(@NotNull final StashKey key, @Nullable final Span anchor) {
        this.requireOpen();
        Objects.requireNonNull(key, "key");
        if (this.stash == null) {
            return null;
        }
        final StashEntry entry = this.stash.remove(new StashSlot(key, anchor));
        if (entry == null) {
            return null;
        }
        entry.scope().discard();
        if (entry.diagnostic().severity().isError()) {
            this.stashedErrorCount--;
        }
        return entry.diagnostic();
    }

    /**
     * Creates a child collector for work on another thread.
     *
     * <h4>Deterministic joining</h4>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=forkAndJoin :
     * final Diagnostics first = diagnostics.fork();
     * final Diagnostics second = diagnostics.fork();
     * first.error("first worker failed");
     * second.error("second worker failed");
     * diagnostics.join(second);
     * diagnostics.join(first);
     * return diagnostics.finish().all().stream()
     *         .map(diagnostic -> diagnostic.message().toPlainString())
     *         .toList();
     * }
     * <!-- @formatter:on -->
     * Output follows join calls rather than fork creation order or worker interleaving.
     *
     * @return a new child that buffers every accepted diagnostic
     * @throws IllegalStateException if the collector is not open or nesting would exceed 1,024 levels
     */
    @NotNull
    @CheckReturnValue
    public Diagnostics fork() {
        this.requireOpen();
        if (this.depth == MAX_FORK_DEPTH) {
            throw new IllegalStateException("fork depth exceeds " + MAX_FORK_DEPTH);
        }
        final Diagnostics child = new Diagnostics(this);
        this.unjoinedForks++;
        return child;
    }

    /**
     * Replays one direct child's work and permanently joins it.
     *
     * <p>Diagnostics are deduplicated, limited, counted and delivered now. If a root sink throws during replay, a
     * later call resumes after the diagnostic already processed before the sink invocation. Stash slots keep parent
     * insertion positions on collision while taking the child's value. Delayed bugs, leaked builders, abandoned
     * speculations and unjoined descendants transfer in join order after replay completes.
     *
     * @param child an open direct child of this collector
     * @throws NullPointerException if {@code child} is {@code null}
     * @throws IllegalArgumentException if {@code child} is not a direct child or is this collector
     * @throws IllegalStateException if this collector is not open or the child was already joined
     */
    public void join(@NotNull final Diagnostics child) {
        Objects.requireNonNull(child, "child");
        this.requireOpen();
        if (child == this || child.parent != this) {
            throw new IllegalArgumentException("only a direct child may be joined");
        }
        if (child.state == State.JOINED) {
            throw new IllegalStateException("child collector was already joined");
        }
        final List<Diagnostic> childDiagnostics = child.retained == null ? List.of() : child.retained;
        while (child.replayedAtJoin < childDiagnostics.size()) {
            final int index = child.replayedAtJoin;
            final Diagnostic diagnostic = childDiagnostics.get(index);
            child.replayedAtJoin++;
            if (child.fatalReplay != null && child.fatalReplay.get(index)) {
                this.acceptFatal(diagnostic);
            } else {
                this.accept(diagnostic);
            }
        }
        this.suppressedCount += child.suppressedCount;
        this.transferStash(child);
        this.transferDelayed(child);
        this.transferBuilders(child);
        this.transferSpeculations(child);
        this.unjoinedForks = this.unjoinedForks - 1 + child.unjoinedForks;
        child.state = State.JOINED;
    }

    /**
     * Reports whether accepted, stashed or delayed state guarantees a failed result.
     *
     * @return {@code true} when an error was accepted or remains guaranteed to surface at finish
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        this.requireNotJoined();
        return this.errorCount != 0 || this.stashedErrorCount != 0
                || (this.delayed != null && !this.delayed.isEmpty());
    }

    /**
     * Returns the root proof when failed state exists.
     *
     * @return the root proof, or {@code null} while {@link #hasErrors()} is false
     * @throws IllegalStateException if invoked on a joined child
     */
    @Nullable
    @Contract(pure = true)
    public ErrorReported findErrorProof() {
        return this.hasErrors() ? this.ensureRootScope().proof() : null;
    }

    /**
     * Returns the accepted error and bug count after root deduplication.
     *
     * @return the non-negative visible and hidden error count
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int errorCount() {
        this.requireNotJoined();
        return this.errorCount;
    }

    /**
     * Returns the accepted warning count after root deduplication.
     *
     * @return the non-negative visible and hidden warning count
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int warningCount() {
        this.requireNotJoined();
        return this.warningCount;
    }

    /**
     * Returns how many emissions were dropped by lint allowance or minimum severity.
     *
     * @return the non-negative suppressed count
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int suppressedCount() {
        this.requireNotJoined();
        return this.suppressedCount;
    }

    /**
     * Returns how many accepted errors and warnings were hidden by root visibility limits.
     *
     * @return hidden errors plus hidden warnings
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int hiddenCount() {
        this.requireNotJoined();
        return this.hiddenErrorCount + this.hiddenWarningCount;
    }

    /**
     * Reports whether the ultimate root has crossed its error limit.
     *
     * <p>The root flag is volatile so a worker using a fork can stop optional work while the parent accepts errors.
     * Warning saturation does not affect this query.
     *
     * @return {@code true} after the first error hidden by the configured limit
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public boolean isSaturated() {
        this.requireNotJoined();
        return this.ultimateRoot().errorLimitReached;
    }

    /**
     * Reports whether this collector's root currently validates a proof.
     *
     * @param proof the proof to validate
     * @return {@code true} when the proof belongs to this root and its scope survived deferral
     * @throws NullPointerException if {@code proof} is {@code null}
     * @throws IllegalStateException if invoked on a joined child
     */
    @Contract(pure = true)
    public boolean vouchesFor(@NotNull final ErrorReported proof) {
        this.requireNotJoined();
        Objects.requireNonNull(proof, "proof");
        return this.rootScope != null && proof.scope().rootScope() == this.rootScope
                && proof.scope().effectiveState() == ProofScope.State.VALID;
    }

    /**
     * Returns the immutable policy shared by the root and every fork.
     *
     * <p>The accessor remains legal on a joined child for debugger and cleanup code.
     *
     * @return the collector policy
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticPolicy policy() {
        return this.policy;
    }

    /**
     * Reports whether a root collector completed successfully.
     *
     * <p>A child cannot finish; a joined child returns {@code false} rather than throwing so lifecycle inspection stays
     * safe.
     *
     * @return {@code true} only for a finished root
     */
    @Contract(pure = true)
    public boolean isFinished() {
        return this.state == State.FINISHED;
    }

    /**
     * Copies currently retained diagnostics without flushing deferred state.
     *
     * <p>A non-retaining root always returns an empty list. A child returns its replay buffer. The operation is legal
     * before and after root finish but not after a child is joined.
     *
     * @return a new immutable snapshot
     * @throws IllegalStateException if invoked on a joined child
     */
    @NotNull
    public DiagnosticList snapshot() {
        this.requireNotJoined();
        if (this.retained == null || (!this.retain && this.parent == null)) {
            return DiagnosticList.empty();
        }
        return DiagnosticList.of(this.retained);
    }

    /**
     * Flushes all deferred root state and returns the final retained diagnostics.
     *
     * <p>Stash slots flush in insertion order. Delayed bugs surface only when no accepted error remains after that
     * flush. Leaked builders, each open, detached committing or inherited speculation and unjoined forks then produce
     * bug diagnostics in that order. If a sink throws, the exception propagates and the collector stays open; already
     * removed stash
     * entries are not delivered again when finish is retried.
     *
     * @return the same cached immutable list on every successful call
     * @throws IllegalStateException if invoked on a child collector
     */
    @NotNull
    public DiagnosticList finish() {
        if (this.parent != null) {
            throw new IllegalStateException("a fork must be joined rather than finished");
        }
        if (this.state == State.FINISHED) {
            return Objects.requireNonNull(this.finished, "finished");
        }
        this.requireOpen();
        this.flushStash();
        this.flushDelayedBugs();
        this.reportUnemittedBuilders();
        this.reportUnclosedSpeculations();
        this.reportUnjoinedForks();
        this.state = State.FINISHED;
        this.finished = this.retain && this.retained != null
                ? DiagnosticList.of(this.retained)
                : DiagnosticList.empty();
        return this.finished;
    }

    /**
     * Returns a cached sink view whose acceptance routes through {@link #emit(Diagnostic)}.
     *
     * @return the same sink view on every call
     * @throws IllegalStateException if invoked on a joined child
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticSink asSink() {
        this.requireNotJoined();
        if (this.sinkView == null) {
            this.sinkView = this::emit;
        }
        return this.sinkView;
    }

    /**
     * Returns a bounded lifecycle and counter summary without dumping diagnostics.
     *
     * @return state, errors, warnings and hidden count
     */
    @NotNull
    @Override
    public String toString() {
        return "Diagnostics[" + this.state.name().toLowerCase(Locale.ROOT)
                + ", errors=" + this.errorCount
                + ", warnings=" + this.warningCount
                + ", hidden=" + (this.hiddenErrorCount + this.hiddenWarningCount) + "]";
    }

    /**
     * Registers one builder and optionally captures its caller frame.
     *
     * @param builder the newly created builder
     * @throws NullPointerException if {@code builder} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    void registerBuilder(@NotNull final DiagnosticBuilder builder) {
        this.requireOpen();
        Objects.requireNonNull(builder, "builder");
        this.openBuilders++;
        if (this.policy.trackCreationSites()) {
            final String site = CreationSites.capture();
            if (site != null) {
                if (this.openBuilderSites == null) {
                    this.openBuilderSites = new LinkedHashMap<>();
                }
                this.openBuilderSites.put(builder, site);
            }
        }
    }

    /**
     * Unregisters one builder after any terminal operation.
     *
     * @param builder the consumed builder
     * @throws NullPointerException if {@code builder} is {@code null}
     * @throws IllegalStateException if internal registration accounting is inconsistent
     */
    @SuppressWarnings("CollectionIncompatibleType")
    void unregisterBuilder(@NotNull final DiagnosticBuilder builder) {
        Objects.requireNonNull(builder, "builder");
        this.requireOpen();
        if (this.openBuilders == 0) {
            throw new IllegalStateException("diagnostic builder was not registered");
        }
        this.openBuilders--;
        if (this.openBuilderSites != null) {
            this.openBuilderSites.remove(builder);
        }
    }

    /**
     * Returns the shared root scope for deferred child scopes.
     *
     * @return the ultimate root identity
     */
    @NotNull
    ProofScope rootScope() {
        return this.ensureRootScope();
    }

    /**
     * Allocates the root proof identity only when an error or deferred scope needs it.
     *
     * @return the shared root identity
     */
    @NotNull
    private ProofScope ensureRootScope() {
        if (this.rootScope == null) {
            this.rootScope = ProofScope.root();
        }
        return this.rootScope;
    }

    /**
     * Returns the innermost speculation or {@code null} when the stack is empty.
     *
     * @return the current innermost frame, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    Speculation currentSpeculation() {
        return this.speculations == null ? null : this.speculations.peekLast();
    }

    /**
     * Verifies that a frame is the current innermost open speculation.
     *
     * @param speculation the frame attempting a stack operation
     * @throws NullPointerException if {@code speculation} is {@code null}
     * @throws IllegalStateException if another frame is innermost
     */
    void requireInnermost(@NotNull final Speculation speculation) {
        if (this.currentSpeculation() != Objects.requireNonNull(speculation, "speculation")) {
            throw new IllegalStateException("only the innermost speculation may commit or close");
        }
    }

    /**
     * Pops an already verified innermost frame.
     *
     * @param speculation the expected innermost frame
     * @throws IllegalStateException if the stack no longer matches
     */
    void popSpeculation(@NotNull final Speculation speculation) {
        this.requireInnermost(speculation);
        this.speculations.removeLast();
    }

    /**
     * Tracks an outermost frame whose replay may resume after a sink failure.
     *
     * @param speculation the detached committing frame
     * @throws NullPointerException if {@code speculation} is {@code null}
     */
    void registerCommittingSpeculation(@NotNull final Speculation speculation) {
        if (this.committingSpeculations == null) {
            this.committingSpeculations = new ArrayList<>();
        }
        this.committingSpeculations.add(Objects.requireNonNull(speculation, "speculation"));
    }

    /**
     * Stops tracking a detached frame after it commits or its owner closes it.
     *
     * @param speculation the detached committing frame
     * @throws NullPointerException if {@code speculation} is {@code null}
     * @throws IllegalStateException if the frame was not tracked
     */
    void unregisterCommittingSpeculation(@NotNull final Speculation speculation) {
        final Speculation expected = Objects.requireNonNull(speculation, "speculation");
        if (this.committingSpeculations == null) {
            throw new IllegalStateException("committing speculation was not tracked");
        }
        final int index = this.committingSpeculations.indexOf(expected);
        if (index < 0) {
            throw new IllegalStateException("committing speculation was not tracked");
        }
        this.committingSpeculations.remove(index);
        if (index < this.reportedCommittingSpeculations) {
            this.reportedCommittingSpeculations--;
        }
    }

    /**
     * Accepts one already policy-mapped diagnostic committed by an outermost speculation.
     *
     * @param diagnostic the effective diagnostic
     * @return a proof for an error, otherwise {@code null}
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalStateException if the collector is not open
     */
    @Nullable
    ErrorReported acceptDeferred(@NotNull final Diagnostic diagnostic) {
        this.requireOpen();
        return this.accept(Objects.requireNonNull(diagnostic, "diagnostic"));
    }

    /**
     * Applies exact deduplication, limits, counters and delivery to a policy-mapped diagnostic.
     *
     * @param diagnostic the effective diagnostic
     * @return a root proof for an error, otherwise {@code null}
     */
    @Nullable
    private ErrorReported accept(@NotNull final Diagnostic diagnostic) {
        if (this.parent != null) {
            this.retainForReplay(diagnostic, false);
            this.count(diagnostic);
            return diagnostic.severity().isError() ? this.ensureRootScope().proof() : null;
        }
        if (this.isDuplicate(diagnostic)) {
            return diagnostic.severity().isError() ? this.ensureRootScope().proof() : null;
        }
        if (diagnostic.severity() == Severity.ERROR && this.errorLimitExceeded()) {
            this.hiddenErrorCount++;
            this.errorCount++;
            this.reportErrorLimit();
            return this.ensureRootScope().proof();
        }
        if (diagnostic.severity() == Severity.WARNING && this.warningLimitExceeded()) {
            this.hiddenWarningCount++;
            this.warningCount++;
            this.reportWarningLimit();
            return null;
        }
        this.count(diagnostic);
        if (diagnostic.severity() == Severity.ERROR) {
            this.visibleErrors++;
        } else if (diagnostic.severity() == Severity.WARNING) {
            this.visibleWarnings++;
        }
        this.deliver(diagnostic);
        return diagnostic.severity().isError() ? this.ensureRootScope().proof() : null;
    }

    /**
     * Counts and delivers one finish-time bug without allowing exact deduplication to hide a distinct defect.
     *
     * @param diagnostic the generated framework bug
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    private void acceptFinishBug(@NotNull final Diagnostic diagnostic) {
        final Diagnostic accepted = Objects.requireNonNull(diagnostic, "diagnostic");
        this.count(accepted);
        this.deliver(accepted);
    }

    /**
     * Accepts fatal emission while deliberately bypassing root visibility limits.
     *
     * @param diagnostic the effective error or bug
     * @return the root proof, including for a duplicate
     */
    @NotNull
    private ErrorReported acceptFatal(@NotNull final Diagnostic diagnostic) {
        if (this.parent != null) {
            this.retainForReplay(diagnostic, true);
            this.count(diagnostic);
            return this.ensureRootScope().proof();
        }
        if (this.isDuplicate(diagnostic)) {
            return this.ensureRootScope().proof();
        }
        this.count(diagnostic);
        if (diagnostic.severity() == Severity.ERROR) {
            this.visibleErrors++;
        }
        this.deliver(diagnostic);
        return this.ensureRootScope().proof();
    }

    /**
     * Reports whether exact root deduplication has already accepted an equal value.
     *
     * @param diagnostic the effective diagnostic
     * @return {@code true} when an equal diagnostic was seen before
     */
    private boolean isDuplicate(@NotNull final Diagnostic diagnostic) {
        if (this.policy.deduplication() != Deduplication.EXACT) {
            return false;
        }
        if (this.seen == null) {
            this.seen = new HashSet<>();
        }
        return !this.seen.add(diagnostic);
    }

    /**
     * Checks whether the root ERROR ledger is already full.
     *
     * @return {@code true} when the supplied error must be hidden
     */
    private boolean errorLimitExceeded() {
        final int limit = this.policy.errorLimit();
        return limit != 0 && this.visibleErrors >= limit;
    }

    /**
     * Delivers the one-time error-limit diagnostic after the hidden error has been counted.
     */
    private void reportErrorLimit() {
        if (!this.errorLimitReached) {
            this.errorLimitReached = true;
            this.deliver(this.limitDiagnostic(ReportingCodes.ERROR_LIMIT_REACHED, this.policy.errorLimit()));
        }
    }

    /**
     * Checks whether the root WARNING ledger is already full.
     *
     * @return {@code true} when the supplied warning must be hidden
     */
    private boolean warningLimitExceeded() {
        final int limit = this.policy.warningLimit();
        return limit != 0 && this.visibleWarnings >= limit;
    }

    /**
     * Delivers the one-time warning-limit diagnostic after the hidden warning has been counted.
     */
    private void reportWarningLimit() {
        if (!this.warningLimitReached) {
            this.warningLimitReached = true;
            this.deliver(this.limitDiagnostic(ReportingCodes.WARNING_LIMIT_REACHED, this.policy.warningLimit()));
        }
    }

    /**
     * Creates a locationless limit diagnostic outside normal pipeline processing.
     *
     * @param code the matching limit code
     * @param limit the configured non-zero limit
     * @return a new immutable diagnostic
     */
    @NotNull
    private Diagnostic limitDiagnostic(@NotNull final ReportingCodes code, final int limit) {
        return Diagnostic.builder(code, code.template().bind(Arg.number("limit", limit))).build();
    }

    /**
     * Retains before invoking the root sink so sink failure cannot lose accepted data.
     *
     * @param diagnostic the accepted root diagnostic
     */
    private void deliver(@NotNull final Diagnostic diagnostic) {
        if (this.retain) {
            this.retain(diagnostic);
        }
        Objects.requireNonNull(this.sink, "root sink").accept(diagnostic);
    }

    /**
     * Lazily appends one diagnostic to root output or the child replay buffer.
     *
     * @param diagnostic the value to retain
     */
    private void retain(@NotNull final Diagnostic diagnostic) {
        if (this.retained == null) {
            this.retained = new ArrayList<>();
        }
        this.retained.add(diagnostic);
    }

    /**
     * Appends one child replay value and records whether join must bypass visibility limits.
     *
     * @param diagnostic the effective diagnostic
     * @param fatal whether the value came from {@link #fatal(Diagnostic)}
     */
    private void retainForReplay(@NotNull final Diagnostic diagnostic, final boolean fatal) {
        final int index = this.retained == null ? 0 : this.retained.size();
        this.retain(diagnostic);
        if (fatal) {
            if (this.fatalReplay == null) {
                this.fatalReplay = new BitSet();
            }
            this.fatalReplay.set(index);
        }
    }

    /**
     * Updates only the public ERROR/BUG and WARNING counters.
     *
     * @param diagnostic the accepted effective diagnostic
     */
    private void count(@NotNull final Diagnostic diagnostic) {
        if (diagnostic.severity().isError()) {
            this.errorCount++;
        } else if (diagnostic.severity() == Severity.WARNING) {
            this.warningCount++;
        }
    }

    /**
     * Attaches one caller frame when policy requests it and the value lacks a site.
     *
     * @param diagnostic the incoming immutable value
     * @return the original value or a copy carrying a captured site
     */
    @NotNull
    private Diagnostic attachCreationSite(@NotNull final Diagnostic diagnostic) {
        if (!this.policy.trackCreationSites() || diagnostic.creationSite() != null) {
            return diagnostic;
        }
        final String site = CreationSites.capture();
        return site == null ? diagnostic : diagnostic.withCreationSite(site);
    }

    /**
     * Applies lint precedence, warning promotion and minimum-severity filtering.
     *
     * @param declared the declared severity
     * @param code the optional code
     * @param anchor the optional anchor span
     * @return the effective severity, or {@code null} when suppressed
     */
    @Nullable
    private Severity mapSeverity(@NotNull final Severity declared, @Nullable final DiagnosticCode code,
                                 @Nullable final Span anchor) {
        if (declared.isError()) {
            return declared;
        }
        Severity effective = declared;
        final LintInfo lint = code == null ? null : code.lint();
        if (lint != null) {
            final LintLevel level = this.lintLevel(code, lint, anchor);
            effective = level.severity();
            if (effective == null) {
                return null;
            }
        }
        if (effective == Severity.WARNING && this.policy.warningsAsErrors()) {
            effective = Severity.ERROR;
        }
        return effective.isAtLeast(this.policy.minimumSeverity()) ? effective : null;
    }

    /**
     * Resolves one lint level with policy FORBID entries ahead of source-local suppression.
     *
     * @param code the lint code
     * @param lint the code's metadata
     * @param anchor the optional occurrence anchor
     * @return the selected non-null level
     */
    @NotNull
    private LintLevel lintLevel(@NotNull final DiagnosticCode code, @NotNull final LintInfo lint,
                                @Nullable final Span anchor) {
        final LintLevel codeLevel = this.policy.configuredLevel(code.id());
        final LintLevel nameLevel = this.policy.configuredLevel(lint.name());
        final LintLevel groupLevel = lint.group() == null ? null : this.policy.configuredLevel(lint.group());
        if (codeLevel == LintLevel.FORBID || nameLevel == LintLevel.FORBID || groupLevel == LintLevel.FORBID) {
            return LintLevel.FORBID;
        }
        final LintLevel local = this.policy.suppressions().levelAt(code, anchor);
        if (local != null) {
            return local;
        }
        if (codeLevel != null) {
            return codeLevel;
        }
        if (nameLevel != null) {
            return nameLevel;
        }
        return groupLevel == null ? lint.defaultLevel() : groupLevel;
    }

    /**
     * Transfers child stash entries while preserving parent slot positions on collision.
     *
     * @param child the direct child being joined
     */
    private void transferStash(@NotNull final Diagnostics child) {
        if (child.stash == null || child.stash.isEmpty()) {
            return;
        }
        if (this.stash == null) {
            this.stash = new LinkedHashMap<>();
        }
        for (final Map.Entry<StashSlot, StashEntry> childEntry : child.stash.entrySet()) {
            final StashEntry previous = this.stash.put(childEntry.getKey(), childEntry.getValue());
            if (previous != null) {
                previous.scope().discard();
                if (previous.diagnostic().severity().isError()) {
                    this.stashedErrorCount--;
                }
            }
            if (childEntry.getValue().diagnostic().severity().isError()) {
                this.stashedErrorCount++;
            }
        }
        child.stash.clear();
        child.stashedErrorCount = 0;
    }

    /**
     * Appends delayed child bugs in deterministic recording and join order.
     *
     * @param child the direct child being joined
     */
    private void transferDelayed(@NotNull final Diagnostics child) {
        if (child.delayed == null || child.delayed.isEmpty()) {
            return;
        }
        if (this.delayed == null) {
            this.delayed = new ArrayList<>();
        }
        this.delayed.addAll(child.delayed);
        child.delayed.clear();
    }

    /**
     * Transfers leaked-builder accounting and tracked sites from a child.
     *
     * @param child the direct child being joined
     */
    private void transferBuilders(@NotNull final Diagnostics child) {
        this.openBuilders += child.openBuilders;
        if (child.openBuilderSites != null && !child.openBuilderSites.isEmpty()) {
            if (this.openBuilderSites == null) {
                this.openBuilderSites = new LinkedHashMap<>();
            }
            this.openBuilderSites.putAll(child.openBuilderSites);
        }
    }

    /**
     * Records every child speculation still open at join together with earlier inherited frames.
     *
     * @param child the direct child being joined
     */
    private void transferSpeculations(@NotNull final Diagnostics child) {
        final int childCommitting = child.committingSpeculations == null ? 0 : child.committingSpeculations.size();
        final int childOpen = child.speculations == null ? 0 : child.speculations.size();
        final int inherited = child.abandonedSpeculations;
        if (childCommitting + childOpen + inherited == 0) {
            return;
        }
        if (this.abandonedSpeculationSizes == null) {
            this.abandonedSpeculationSizes = new ArrayList<>();
        }
        if (child.committingSpeculations != null) {
            for (final Speculation speculation : child.committingSpeculations) {
                this.abandonedSpeculationSizes.add(speculation.size());
            }
        }
        if (child.speculations != null) {
            for (final Speculation speculation : child.speculations) {
                this.abandonedSpeculationSizes.add(speculation.size());
            }
        }
        if (child.abandonedSpeculationSizes != null) {
            this.abandonedSpeculationSizes.addAll(child.abandonedSpeculationSizes);
        }
        this.abandonedSpeculations += childCommitting + childOpen + inherited;
    }

    /**
     * Flushes stashed diagnostics in slot insertion order, removing each before sink delivery.
     */
    private void flushStash() {
        if (this.stash == null || this.stash.isEmpty()) {
            return;
        }
        final Iterator<Map.Entry<StashSlot, StashEntry>> entries = this.stash.entrySet().iterator();
        while (entries.hasNext()) {
            final StashEntry entry = entries.next().getValue();
            entries.remove();
            if (entry.diagnostic().severity().isError()) {
                this.stashedErrorCount--;
            }
            this.accept(entry.diagnostic());
        }
    }

    /**
     * Emits delayed bugs in recording order only when no accepted error explains the failed path.
     */
    @SuppressWarnings("CheckReturnValue")
    private void flushDelayedBugs() {
        if (this.delayed == null || this.delayed.isEmpty()) {
            return;
        }
        if (!this.flushingDelayedBugs) {
            if (this.errorCount != 0) {
                this.delayed.clear();
                return;
            }
            this.flushingDelayedBugs = true;
        }
        final Iterator<DelayedBug> bugs = this.delayed.iterator();
        while (bugs.hasNext()) {
            final DelayedBug bug = bugs.next();
            bugs.remove();
            final Diagnostic.Builder builder = Diagnostic.builder(
                    ReportingCodes.DELAYED_BUG,
                    ReportingCodes.DELAYED_BUG.template().bind(Arg.text("reason", bug.reason())));
            if (bug.span() != null) {
                builder.label(Label.primary(bug.span()));
            }
            if (bug.creationSite() != null) {
                builder.child(Note.note(bug.creationSite()));
            }
            this.acceptFinishBug(builder.build());
        }
    }

    /**
     * Emits one bug for all builders still registered when finishing.
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportUnemittedBuilders() {
        if (this.openBuilders == 0 || this.unemittedBuildersReported) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(
                ReportingCodes.UNEMITTED_BUILDERS,
                ReportingCodes.UNEMITTED_BUILDERS.template().bind(Arg.number("count", this.openBuilders)));
        final String sites = this.builderSitesNote();
        if (sites != null) {
            builder.child(Note.note(sites));
        }
        this.unemittedBuildersReported = true;
        this.acceptFinishBug(builder.build());
    }

    /**
     * Formats up to ten tracked leaked-builder sites with a bounded omitted-count suffix.
     *
     * @return the note text, or {@code null} when no site was captured
     */
    @Nullable
    private String builderSitesNote() {
        if (this.openBuilderSites == null || this.openBuilderSites.isEmpty()) {
            return null;
        }
        final StringBuilder result = new StringBuilder();
        int shown = 0;
        for (final String site : this.openBuilderSites.values()) {
            if (shown == MAX_BUILDER_SITES) {
                break;
            }
            if (shown != 0) {
                result.append('\n');
            }
            result.append(site);
            shown++;
        }
        final int omitted = this.openBuilderSites.size() - shown;
        if (omitted != 0) {
            result.append('\n').append("... ").append(omitted).append(" more");
        }
        return result.toString();
    }

    /**
     * Emits one bug per detached, root-open and child-inherited speculation in deterministic order.
     */
    private void reportUnclosedSpeculations() {
        if (this.committingSpeculations != null) {
            for (int index = this.reportedCommittingSpeculations;
                 index < this.committingSpeculations.size(); index++) {
                this.reportedCommittingSpeculations++;
                this.reportUnclosedSpeculation(this.committingSpeculations.get(index).size());
            }
        }
        if (this.speculations != null) {
            int index = 0;
            for (final Speculation speculation : this.speculations) {
                if (index >= this.reportedOpenSpeculations) {
                    this.reportedOpenSpeculations++;
                    this.reportUnclosedSpeculation(speculation.size());
                }
                index++;
            }
        }
        if (this.abandonedSpeculationSizes != null) {
            for (int index = this.reportedAbandonedSpeculations;
                 index < this.abandonedSpeculationSizes.size(); index++) {
                this.reportedAbandonedSpeculations++;
                this.reportUnclosedSpeculation(this.abandonedSpeculationSizes.get(index));
            }
        }
    }

    /**
     * Emits one unclosed-speculation bug without passing through a still-open speculation stack.
     *
     * @param size the discarded frame's buffer size
     */
    private void reportUnclosedSpeculation(final int size) {
        final Diagnostic diagnostic = Diagnostic.builder(
                ReportingCodes.UNCLOSED_SPECULATION,
                ReportingCodes.UNCLOSED_SPECULATION.template().bind(Arg.number("count", size))).build();
        this.acceptFinishBug(diagnostic);
    }

    /**
     * Emits one bug with the number of child collectors still unjoined.
     */
    private void reportUnjoinedForks() {
        if (this.unjoinedForks == 0 || this.unjoinedForksReported) {
            return;
        }
        final Diagnostic diagnostic = Diagnostic.builder(
                ReportingCodes.UNJOINED_FORKS,
                ReportingCodes.UNJOINED_FORKS.template().bind(Arg.number("count", this.unjoinedForks))).build();
        this.unjoinedForksReported = true;
        this.acceptFinishBug(diagnostic);
    }

    /**
     * Returns the ultimate root without recursion through at most 1,024 parent links.
     *
     * @return the root collector
     */
    @NotNull
    private Diagnostics ultimateRoot() {
        Diagnostics current = this;
        while (current.parent != null) {
            current = current.parent;
        }
        return current;
    }

    /**
     * Rejects every operation that is not explicitly safe after joining.
     *
     * @throws IllegalStateException if this child was joined
     */
    private void requireNotJoined() {
        if (this.state == State.JOINED) {
            throw new IllegalStateException("child collector was already joined");
        }
    }

    /**
     * Requires the mutable open lifecycle for an operation.
     *
     * @throws IllegalStateException if the collector is finished or joined
     */
    void requireOpen() {
        if (this.state != State.OPEN) {
            throw new IllegalStateException("diagnostics collector is not open: "
                    + this.state.name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * Checks and clones a varargs array while naming the exact null element.
     *
     * @param args the caller-supplied arguments
     * @return a shallow clone containing no null elements
     * @throws NullPointerException if {@code args} or an element is {@code null}
     */
    @NotNull
    private static Arg[] checkedArgs(@NotNull final Arg[] args) {
        Objects.requireNonNull(args, "args");
        final Arg[] checked = args.clone();
        for (int index = 0; index < checked.length; index++) {
            Objects.requireNonNull(checked[index], "args[" + index + "]");
        }
        return checked;
    }

    /**
     * Narrows a proof promised by an error-only path.
     *
     * @param proof the nullable pipeline result
     * @return the non-null proof
     * @throws NullPointerException if an internal error path failed to mint a proof
     */
    @NotNull
    private static ErrorReported requireProof(@Nullable final ErrorReported proof) {
        return Objects.requireNonNull(proof, "an accepted error always returns a proof");
    }

    /**
     * Builds a bounded throwable-frame note without traversing causes.
     *
     * @param frames the throwable's own frames
     * @return note text, or {@code null} for an empty trace
     * @throws NullPointerException if {@code frames} is {@code null}
     */
    @Nullable
    private static String stackNote(@NotNull final StackTraceElement[] frames) {
        Objects.requireNonNull(frames, "frames");
        if (frames.length == 0) {
            return null;
        }
        final StringBuilder result = new StringBuilder();
        final int shown = Math.min(frames.length, MAX_INTERNAL_ERROR_FRAMES);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append('\n');
            }
            result.append("at ").append(frames[index]);
        }
        if (frames.length > shown) {
            result.append('\n').append("... ").append(frames.length - shown).append(" more frames");
        }
        return result.toString();
    }

    /**
     * Describes mutable, completed and permanently joined collector lifecycles.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {

        /**
         * Emission and deferred-work operations are legal.
         */
        OPEN,

        /**
         * A root finished and cached its immutable result.
         */
        FINISHED,

        /**
         * A child transferred all owned state to its direct parent.
         */
        JOINED
    }

    /**
     * Configures a root collector without exposing constructor growth in the stable API.
     *
     * <p>Instances are reusable and confined to one thread. Repeated setters use the last value; each build returns a
     * new collector with independent mutable state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Diagnostics#builder()
     */
    public static final class Builder {

        /**
         * Current immutable policy.
         */
        @NotNull
        private DiagnosticPolicy policy = DiagnosticPolicy.DEFAULT;

        /**
         * Current synchronous sink.
         */
        @NotNull
        private DiagnosticSink sink = DiagnosticSink.discarding();

        /**
         * Current root-retention setting.
         */
        private boolean retain = true;

        /**
         * Creates a builder with documented defaults.
         */
        private Builder() {
        }

        /**
         * Sets the immutable reporting policy.
         *
         * @param policy the policy shared by the root and its future children
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder policy(@NotNull final DiagnosticPolicy policy) {
            this.policy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Sets the root sink invoked after retention and counting.
         *
         * @param sink the synchronous sink
         * @return this builder
         * @throws NullPointerException if {@code sink} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder sink(@NotNull final DiagnosticSink sink) {
            this.sink = Objects.requireNonNull(sink, "sink");
            return this;
        }

        /**
         * Sets whether the root stores delivered diagnostics for snapshots and finish results.
         *
         * <p>Children always buffer for join regardless of this setting.
         *
         * @param retain whether root output is retained
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder retain(final boolean retain) {
            this.retain = retain;
            return this;
        }

        /**
         * Creates a new open root collector from the current settings.
         *
         * @return a new independent collector
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        public Diagnostics build() {
            return new Diagnostics(this.policy, this.sink, this.retain);
        }
    }
}

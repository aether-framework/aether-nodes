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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Drives value and event parses and converts parser failures according to the selected grammar-bug policy.
 *
 * <p>The short overloads create a private retaining collector. Long overloads submit into the caller's collector while
 * every returned result still lists what the parse submitted independently of collector policy. Neither form finishes
 * the collector.
 *
 * <h2>Usage</h2>
 * Value parsing returns the entry rule's result:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseValue :
 * final ParseResult<Integer> result = Parsing.parse(
 *         tokens, parser -> parser, parser -> {
 *             while (!parser.atEof()) {
 *                 parser.bump();
 *             }
 *             return parser.position();
 *         });
 * return result.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * Event parsing lets the driver own the required root marker:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseTree :
 * final ParseResult<Void> result = Parsing.parseTree(
 *         tokens, kind(RecoveryKind.ROOT), parser -> parser, parser -> {
 *             while (!parser.atEof()) {
 *                 parser.bump();
 *             }
 *         });
 * return Objects.requireNonNull(result.events()).dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Failure boundary</h2>
 * Parser {@link GrammarException}s with bug severity propagate under {@link GrammarBugPolicy#THROW} and become aborted
 * results under {@link GrammarBugPolicy#REPORT}. Input-limit errors become aborted results under either policy.
 * Cancellation, user-code exceptions and structural {@link IllegalStateException}s from finalization propagate
 * unchanged.
 *
 * <h2>Tree mode</h2>
 * {@link #parseTree(TokenInput, SyntaxKind, Function, Consumer)} owns and completes the one required root marker.
 * A value parse using {@link TreeMode#EVENTS} must make its entry function leave exactly one completed top-level node.
 *
 * <h2>Thread safety</h2>
 * Parse drivers retain no shared mutable state. {@link #onLargeStack(long, Supplier)} uses one atomic counter only to
 * name workers and is safe for concurrent callers. Each parser and diagnostics collector remains confined to the thread
 * that executes its parse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser
 * @see ParseResult
 */
public final class Parsing {

    /**
     * Minimum platform-thread stack-size hint accepted by {@link #onLargeStack(long, Supplier)}.
     */
    public static final long MIN_STACK_BYTES = 65_536L;

    /**
     * Monotonic suffix source for diagnosable large-stack worker names.
     */
    @NotNull
    private static final AtomicLong LARGE_STACK_COUNTER = new AtomicLong();

    /**
     * Prevents construction of the static driver holder.
     */
    private Parsing() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs one non-null task on a fresh daemon platform thread with an explicit stack-size hint.
     *
     * <p>The worker is always a platform thread because virtual-thread stack size is not configurable. The hint may be
     * rounded or ignored by the JVM, and the achievable recursion depth depends on grammar frame size and compilation;
     * no depth is part of the contract. A stack that the operating system cannot allocate may make thread creation fail
     * with {@link OutOfMemoryError}. The parser's default nesting limit does not require a large-stack worker.
     *
     * <p>The caller blocks until the worker terminates. Interruption is forwarded to the worker, joining continues, and
     * the caller's interrupt status is restored before return or failure relay. A {@link RuntimeException} or
     * {@link Error}, including {@link StackOverflowError}, escapes as the same instance with its worker stack trace. A
     * checked throwable produced through an unchecked escape is wrapped in {@link IllegalStateException}. The operation
     * catches no stack overflow and provides no cancellation or timeout of its own.
     *
     * <p>The task runs on a different thread. Thread-confined objects, including a parser and diagnostics collector,
     * are therefore best created inside the task. Each invocation creates and discards exactly one worker.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=largeStackParse :
     * final String threadName = Parsing.onLargeStack(8L << 20,
     *         () -> Thread.currentThread().getName());
     * return threadName.startsWith("aether-nodes-large-stack-");
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> the non-null task result type
     * @param stackBytes the requested worker stack-size hint in bytes, at least {@value #MIN_STACK_BYTES}
     * @param task the operation executed once on the worker
     * @return the task's non-null result after the worker terminates
     * @throws NullPointerException if {@code task} is {@code null} or returns {@code null}
     * @throws IllegalArgumentException if {@code stackBytes} is less than {@value #MIN_STACK_BYTES}
     * @throws RuntimeException if the task throws one; the same instance is rethrown
     * @throws Error if worker creation fails or the task throws one; the same task error is rethrown
     * @throws IllegalStateException if the task escapes a checked throwable
     */
    @NotNull
    @Blocking
    @ApiStatus.Experimental
    public static <T> T onLargeStack(
            @Range(from = MIN_STACK_BYTES, to = Long.MAX_VALUE) final long stackBytes,
            @NotNull final Supplier<? extends T> task) {
        Objects.requireNonNull(task, "task");
        if (stackBytes < MIN_STACK_BYTES) {
            throw new IllegalArgumentException(
                    "stackBytes must be at least " + MIN_STACK_BYTES + ": " + stackBytes);
        }
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform()
                .name("aether-nodes-large-stack-" + LARGE_STACK_COUNTER.incrementAndGet())
                .daemon(true)
                .stackSize(stackBytes)
                .uncaughtExceptionHandler((_, throwable) -> failure.set(throwable))
                .unstarted(() -> result.set(Objects.requireNonNull(task.get(), "task returned null")));
        worker.start();
        boolean interrupted = false;
        while (true) {
            try {
                worker.join();
                break;
            } catch (final InterruptedException _) {
                interrupted = true;
                worker.interrupt();
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        final Throwable escaped = failure.get();
        if (escaped instanceof final RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (escaped instanceof final Error error) {
            throw error;
        }
        if (escaped != null) {
            throw new IllegalStateException("task failed", escaped);
        }
        return Objects.requireNonNull(result.get(), "task returned null");
    }

    /**
     * Runs a value parse with production defaults and a private diagnostics collector.
     *
     * @param <P> the grammar object type
     * @param <T> the entry-rule result type
     * @param tokens the indexed token input ending in EOF
     * @param grammar the factory receiving the new parser
     * @param entry the entry rule applied to the grammar object
     * @return an immutable value-mode parse result
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarException if a bug escapes a non-default policy selected inside user code
     * @throws IllegalStateException if parser finalization detects a structural grammar defect
     * @throws RuntimeException if grammar or entry user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    public static <P, T> ParseResult<T> parse(@NotNull final TokenInput tokens,
                                               @NotNull final Function<? super Parser, ? extends P> grammar,
                                               @NotNull final Function<? super P, ? extends T> entry) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(entry, "entry");
        return parse(tokens, ParseOptions.defaults(), Diagnostics.create(), grammar, entry);
    }

    /**
     * Runs a value parse with explicit settings and diagnostic collection.
     *
     * <p>In event mode the entry rule must leave exactly one completed top-level node because no root kind is supplied.
     * The stopped position is captured before finalization inserts trailing tokens and EOF.
     *
     * @param <P> the grammar object type
     * @param <T> the entry-rule result type
     * @param tokens the indexed token input ending in EOF
     * @param options immutable parser settings
     * @param diagnostics the open synchronous collector
     * @param grammar the factory receiving the new parser
     * @param entry the entry rule applied to the grammar object
     * @return an immutable parse result
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarException when bug policy is {@link GrammarBugPolicy#THROW}
     * @throws IllegalStateException if parser finalization detects a structural grammar defect
     * @throws RuntimeException if grammar or entry user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    public static <P, T> ParseResult<T> parse(@NotNull final TokenInput tokens,
                                               @NotNull final ParseOptions options,
                                               @NotNull final Diagnostics diagnostics,
                                               @NotNull final Function<? super Parser, ? extends P> grammar,
                                               @NotNull final Function<? super P, ? extends T> entry) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(entry, "entry");
        final Parser parser = Parser.create(tokens, options, diagnostics);
        try {
            final P grammarObject = grammar.apply(parser);
            final T value = entry.apply(grammarObject);
            final int end = parser.position();
            final ParseEvents events = parser.finish();
            return result(parser, events, value, false, end);
        } catch (final GrammarException failure) {
            if (shouldThrow(options, failure)) {
                throw failure;
            }
            return abort(parser, failure, parser.vocabulary().errorNode());
        }
    }

    /**
     * Runs an event parse with a driver-owned root using production tree defaults and a private collector.
     *
     * @param <P> the grammar object type
     * @param tokens the indexed token input ending in EOF
     * @param root a node kind from the input vocabulary
     * @param grammar the factory receiving the new parser
     * @param entry the entry rule consuming the grammar object
     * @return an immutable event-mode result whose value is {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code root} is foreign or not a node kind
     * @throws GrammarException when a selected throwing policy propagates a grammar bug
     * @throws IllegalStateException if parser finalization detects a structural grammar defect
     * @throws RuntimeException if grammar or entry user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    public static <P> ParseResult<Void> parseTree(@NotNull final TokenInput tokens,
                                                   @NotNull final SyntaxKind root,
                                                   @NotNull final Function<? super Parser, ? extends P> grammar,
                                                   @NotNull final Consumer<? super P> entry) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(entry, "entry");
        return parseTree(tokens, root, ParseOptions.tree(), Diagnostics.create(), grammar, entry);
    }

    /**
     * Runs an event parse with a driver-owned root and explicit settings and collection.
     *
     * @param <P> the grammar object type
     * @param tokens the indexed token input ending in EOF
     * @param root a node kind from the input vocabulary
     * @param options event-mode parser settings
     * @param diagnostics the open synchronous collector
     * @param grammar the factory receiving the new parser
     * @param entry the entry rule consuming the grammar object
     * @return an immutable event-mode result whose value is {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if options use value mode or {@code root} is foreign or not a node kind
     * @throws GrammarException when bug policy is {@link GrammarBugPolicy#THROW}
     * @throws IllegalStateException if parser finalization detects a structural grammar defect
     * @throws RuntimeException if grammar or entry user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    @SuppressWarnings("ReferenceEquality")
    public static <P> ParseResult<Void> parseTree(@NotNull final TokenInput tokens,
                                                   @NotNull final SyntaxKind root,
                                                   @NotNull final ParseOptions options,
                                                   @NotNull final Diagnostics diagnostics,
                                                   @NotNull final Function<? super Parser, ? extends P> grammar,
                                                   @NotNull final Consumer<? super P> entry) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(entry, "entry");
        if (options.treeMode() != TreeMode.EVENTS) {
            throw new IllegalArgumentException("parseTree requires TreeMode.EVENTS, found " + options.treeMode());
        }
        if (root.registry() != tokens.vocabulary().registry()) {
            throw new IllegalArgumentException("root belongs to a foreign registry");
        }
        if (!root.isNode()) {
            throw new IllegalArgumentException("root must be a node kind: " + root.qualifiedName());
        }
        final Parser parser = Parser.create(tokens, options, diagnostics);
        try {
            final P grammarObject = grammar.apply(parser);
            final Marker rootMarker = parser.open();
            entry.accept(grammarObject);
            rootMarker.complete(root);
            final int end = parser.position();
            final ParseEvents events = parser.finish();
            return result(parser, events, null, false, end);
        } catch (final GrammarException failure) {
            if (shouldThrow(options, failure)) {
                throw failure;
            }
            return abort(parser, failure, root);
        }
    }

    /**
     * Converts a failure from a directly driven parser into an aborted result.
     *
     * <p>The fallback uses the vocabulary's error-node kind as its outer node. Event mode therefore yields nested error
     * nodes covering every significant token and EOF; value mode records no events.
     *
     * @param <T> the absent value type
     * @param parser the parser that raised {@code failure}
     * @param failure the parser resource or grammar-contract failure
     * @return an aborted result carrying the failure diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public static <T> ParseResult<T> abortResult(@NotNull final Parser parser,
                                                  @NotNull final GrammarException failure) {
        Objects.requireNonNull(parser, "parser");
        Objects.requireNonNull(failure, "failure");
        return abort(parser, failure, parser.vocabulary().errorNode());
    }

    /**
     * Reports whether one parser exception must propagate under the selected policy.
     *
     * @param options the parser settings
     * @param failure the caught parser exception
     * @return {@code true} only for bug severity under the throwing policy
     */
    private static boolean shouldThrow(@NotNull final ParseOptions options,
                                       @NotNull final GrammarException failure) {
        return options.grammarBugPolicy() == GrammarBugPolicy.THROW
                && failure.code().defaultSeverity() == Severity.BUG;
    }

    /**
     * Builds global-failure events and assembles an aborted result.
     *
     * @param <T> the absent result value type
     * @param parser the failed parser
     * @param failure the caught failure
     * @param outerNode the fallback outer node
     * @return an aborted immutable result
     */
    @NotNull
    private static <T> ParseResult<T> abort(@NotNull final Parser parser,
                                             @NotNull final GrammarException failure,
                                             @NotNull final SyntaxKind outerNode) {
        final int end = parser.lastPosition();
        final ParseEvents fallback = parser.abortEvents(outerNode, failure);
        return result(parser, fallback, null, true, end);
    }

    /**
     * Snapshots parser-owned lists, computes status and creates one immutable result.
     *
     * @param <T> the result value type
     * @param parser the completed or aborted parser
     * @param events the finish or fallback artifact
     * @param value the optional grammar value
     * @param aborted whether failure forced fallback output
     * @param end the stopped significant position
     * @return a new immutable result
     */
    @NotNull
    private static <T> ParseResult<T> result(@NotNull final Parser parser, @NotNull final ParseEvents events,
                                              @Nullable final T value, final boolean aborted, final int end) {
        final List<Diagnostic> submitted = List.copyOf(parser.submittedDiagnostics());
        final List<Diagnostic> suppressed = new ArrayList<>();
        for (final SyntaxError error : parser.syntaxErrors()) {
            if (error.suppressed()) {
                suppressed.add(error.diagnostic());
            }
        }
        final InputStatus status = classify(parser, submitted, parser.submittedOrigins(), aborted);
        final ParseEvents exposedEvents = parser.options().treeMode() == TreeMode.EVENTS ? events : null;
        return new ParseResult<>(value, exposedEvents, parser.tokens(), submitted, suppressed,
                parser.errorReported(), status, aborted, end);
    }

    /**
     * Computes the closed input-status classification from submitted diagnostics and their origins.
     *
     * @param parser the completed parser
     * @param submitted submitted diagnostics in order
     * @param origins syntax-error origins parallel to {@code submitted}
     * @param aborted whether fallback output was required
     * @return the closed input classification
     */
    @NotNull
    private static InputStatus classify(@NotNull final Parser parser,
                                        @NotNull final List<Diagnostic> submitted,
                                        @NotNull final int[] origins, final boolean aborted) {
        if (aborted) {
            return InputStatus.INVALID;
        }
        boolean hasErrors = false;
        for (int index = 0; index < submitted.size(); index++) {
            final Diagnostic diagnostic = submitted.get(index);
            if (!diagnostic.severity().isError()) {
                continue;
            }
            hasErrors = true;
            final int origin = origins[index];
            if (origin >= 0) {
                final SyntaxError error = parser.syntaxErrors().get(origin);
                if (!error.atEndOfInput() || diagnostic.code() == ParseCodes.NESTING_TOO_DEEP) {
                    return InputStatus.INVALID;
                }
            } else if (!lexerDiagnosticAtEnd(parser.tokens(), diagnostic)) {
                return InputStatus.INVALID;
            }
        }
        if (!hasErrors) {
            return parser.hasSignificantInput() ? InputStatus.COMPLETE : InputStatus.EMPTY;
        }
        return InputStatus.INCOMPLETE;
    }

    /**
     * Tests whether a lexer diagnostic is attached to an unterminated token ending at the input end.
     *
     * @param tokens the parse's final token input
     * @param diagnostic the submitted lexer diagnostic
     * @return {@code true} only when a token buffer proves the qualifying attachment
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean lexerDiagnosticAtEnd(@NotNull final TokenInput tokens,
                                                @NotNull final Diagnostic diagnostic) {
        if (!(tokens instanceof TokenBuffer buffer)) {
            return false;
        }
        final int inputEnd = buffer.end(buffer.size() - 1);
        for (int raw = buffer.size() - 1; raw >= 0 && buffer.end(raw) == inputEnd; raw--) {
            if ((buffer.flags(raw) & TokenFlags.UNTERMINATED) == 0) {
                continue;
            }
            final List<Diagnostic> attached = buffer.diagnostics(raw);
            for (int index = 0; index < attached.size(); index++) {
                if (attached.get(index) == diagnostic) {
                    return true;
                }
            }
        }
        return false;
    }
}

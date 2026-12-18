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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.ExpectationScope;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses and evaluates expressions from an immutable {@link OperatorTable} without recursive operator chains.
 *
 * <h2>Tree parsing</h2>
 * {@link #expression(Parser, OperatorTable, Atom)} asks the atom callback for primaries and records operator nodes with
 * parser markers. Missing operands report {@code AN0200} and leave a partial node. A non-associative chain reports one
 * {@code AN0204} per chain, labels the first and second operators, and continues with a left-associated tree. For a
 * glued operator each label covers its first raw token while the message names the synthetic glued kind. Before
 * invoking
 * an atom, the driver records {@link OperatorTable#operandLabel()} when configured and hides the atom's probes at that
 * position; otherwise it records {@code expression} and keeps those probes.
 *
 * <p>In {@link TreeMode#EVENTS}, the returned marker identifies the complete expression node produced by the atom or
 * table. In {@link TreeMode#NONE}, parsing consumes the same tokens and reports the same diagnostics but returns the
 * parser's shared inert marker; callers may only test it for {@code null}.
 *
 * <h2>Value evaluation</h2>
 * {@link #evaluate(Parser, OperatorTable, ValueAtom, PrattValues)} opens no marker. It sends reductions to callbacks
 * and passes {@code null} for a missing operand after reporting it. In event mode consumed operator and atom tokens
 * remain a flat run in whatever node the caller has open. The
 * {@link #evaluateWithNodes(Parser, OperatorTable, ValueAtom, PrattValues)} variant evaluates through the same loop
 * and additionally records the table's operator nodes in event mode.
 *
 * <h2>Contract</h2>
 * Every entry opens one {@link Parser#nest()} scope. An overflow has already reported {@code AN0202} and consumed a
 * balanced group or token into an error node; the method returns {@code null}, and callers must not retry from the old
 * position. A table and parser must share a registry. Runtime exceptions from atoms, rules and value callbacks,
 * {@link GrammarException}s from parser contracts, and cancellation all propagate unchanged. Open frames are
 * deliberately not completed while an exception unwinds because the parsing boundary owns abort recovery.
 *
 * <p>The minimum-level overload restricts only top-level operators that take an already parsed left operand: infix,
 * postfix, delimited and ternary operators. It admits those operators when their level is at least {@code minLevel};
 * zero admits all of them. Prefix operators always apply while the driver awaits an operand, regardless of
 * {@code minLevel}. Parenthesized atoms, ternary middles and delimited inner rules start their own guarded grammar
 * call.
 *
 * <h2>Precedence</h2>
 * Operators apply when their left binding power is at least the current limit. Equal boundaries therefore enter the
 * right operand. The exact binding-power mapping and equal-level cross-role behaviour are specified by
 * {@link OperatorTable}.
 *
 * <h2>Thread safety</h2>
 * Operations retain no shared state. Each call and its parser remain confined to the parser's thread; immutable tables
 * may be shared.
 *
 * <h2>Performance</h2>
 * Significant-token work is linear: every token is consumed once, every pending frame is pushed and popped once, and
 * each token position is classified exactly once even when a reduction cascade is deep. A lookup is constant time plus
 * one probe per glued candidate sharing the current first component, each of at most eight comparisons. Heap use is
 * linear in unreduced prefix and right-associative operators.
 *
 * <p>Prefix, infix, postfix and reduction chains are iterative and do not consume the Java call stack. Recursion is
 * limited to atoms, ternary middles and delimited inner rules, each guarded by parser nesting. The state of an
 * expression lives on the heap while such a call runs, so one nested atom or ternary middle keeps two small driver
 * frames on the thread stack in addition to the frames of the atom itself. Reduction-only loops
 * poll the parser's cancellation source every 1,024 frames; token lookups and consumption use the parser's own
 * bounded polls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OperatorTable
 * @see PrattValues
 */
public final class Pratt {

    /**
     * Number of parser-free reductions between cooperative cancellation checks.
     */
    private static final int REDUCTION_CANCELLATION_INTERVAL = 1_024;

    /**
     * Driver step: the expression is complete and the run holds its result.
     */
    private static final int STEP_DONE = 0;

    /**
     * Driver step: the atom of the next operand is called next.
     */
    private static final int STEP_ATOM = 1;

    /**
     * Driver step: the group of the pending delimited operator is parsed next.
     */
    private static final int STEP_DELIMITED = 2;

    /**
     * Driver step: the middle operand of the pending ternary operator is parsed next.
     */
    private static final int STEP_TERNARY = 3;

    /**
     * Prevents construction of the static expression driver holder.
     */
    private Pratt() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses one tree-producing expression with no minimum precedence.
     *
     * <p>The method is equivalent to {@link #expression(Parser, OperatorTable, Atom, int)} with a minimum level of
     * zero. A {@code null} result normally means no expression began at the current position and the driver consumed
     * nothing. The exceptions are nesting overflow, which consumes and diagnoses the offending group, and an atom
     * that consumed after reporting an error. Callers must not retry from the old position in either case.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=prattExpression :
     * final Pratt.Atom atom = parser -> {
     *     if (!parser.at(kind(PrattKind.NUMBER))) {
     *         return null;
     *     }
     *     final Marker literal = parser.open();
     *     parser.bump();
     *     return literal.complete(kind(PrattKind.LITERAL));
     * };
     * final ParseResult<Void> result = Parsing.parseTree(
     *         tokens, kind(PrattKind.ROOT), parser -> parser,
     *         parser -> Pratt.expression(parser, table, atom));
     * return Objects.requireNonNull(result.events()).dump();
     * }
     * <!-- @formatter:on -->
     *
     * @param parser the active parser receiving tokens, events and diagnostics
     * @param table the immutable table built for the parser's kind registry
     * @param atom the callback that recognizes primary expressions
     * @return the completed expression marker, or {@code null} when absent, after an atom reports an error or skipped
     *         for nesting overflow
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the table belongs to another registry
     * @throws GrammarException if a parser limit or grammar contract configured to throw is reached
     * @throws IllegalStateException if the parser was finished or user code rejects its callback contract
     * @throws RuntimeException if atom or inner-rule user code throws; the exception propagates unchanged
     */
    @Nullable
    public static CompletedMarker expression(@NotNull final Parser parser, @NotNull final OperatorTable table,
                                             @NotNull final Atom atom) {
        return parseTree(TreeRun.create(parser, table, atom, 0));
    }

    /**
     * Parses one tree-producing expression whose top-level operators meet a minimum precedence.
     *
     * <p>An infix, postfix, delimited or ternary operator applies at the top level when its left binding power is at
     * least {@code 2 * minLevel}. Prefix operators always apply while the driver awaits an operand, regardless of
     * {@code minLevel}. Level 1000 remains accepted. A {@code null} result normally means no expression began at the
     * current position and the driver consumed nothing. The exceptions are nesting overflow, which consumes and
     * diagnoses the offending balanced group or token, and an atom that consumed after reporting an error. Callers must
     * not retry from the old position in either case.
     *
     * <p>Before invoking the atom, the driver records the table's {@link OperatorTable#operandLabel()} and hides the
     * atom's probes at that position when a label is configured. Without one it records {@code expression} and
     * keeps the
     * atom's expectations. Missing right operands call {@link Parser#errorExpected()}, reduce every pending frame
     * into a
     * partial node and leave the unexpected token for the caller.
     *
     * @param parser the active parser receiving tokens, events and diagnostics
     * @param table the immutable table built for the parser's kind registry
     * @param atom the callback that recognizes primary expressions
     * @param minLevel the inclusive minimum top-level level from 0 through 1000
     * @return the completed expression marker, or {@code null} when absent, after an atom reports an error or skipped
     *         for nesting overflow
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code minLevel} is outside 0 through 1000 or the table is foreign
     * @throws GrammarException if a parser limit or grammar contract configured to throw is reached
     * @throws IllegalStateException if the parser was finished or user code rejects its callback contract
     * @throws RuntimeException if atom or inner-rule user code throws; the exception propagates unchanged
     */
    @Nullable
    public static CompletedMarker expression(@NotNull final Parser parser, @NotNull final OperatorTable table,
                                             @NotNull final Atom atom,
                                             @Range(from = 0, to = 1000) final int minLevel) {
        return parseTree(TreeRun.create(parser, table, atom, minLevel));
    }

    /**
     * Evaluates one expression with value callbacks and no minimum precedence.
     *
     * <p>A {@code null} result means no expression began, nesting overflow consumed a diagnosed group, or the value
     * atom consumed after reporting an error. Callers must not retry from the old position in either consuming case.
     * Once an atom produces a non-null value, every reduction callback must return a non-null recovery value; missing
     * later operands are passed into callbacks as {@code null}. The driver records no markers.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=prattEvaluate :
     * final Pratt.ValueAtom<Long> atom = parser -> {
     *     if (!parser.at(kind(PrattKind.NUMBER))) {
     *         return null;
     *     }
     *     final long value = Long.parseLong(parser.currentText());
     *     parser.bump();
     *     return value;
     * };
     * final PrattValues<Long> values = (operator, left, right) ->
     *         operator.id() == kind(PrattKind.PLUS).id()
     *                 ? value(left) + value(right) : value(left) * value(right);
     * final ParseResult<Long> result = Parsing.parse(
     *         tokens, parser -> parser,
     *         parser -> Pratt.evaluate(parser, table, atom, values));
     * return Objects.requireNonNull(result.value());
     * }
     * <!-- @formatter:on -->
     *
     * @param <V> the non-null recovery-capable value type
     * @param parser the active parser receiving tokens and diagnostics
     * @param table the immutable table built for the parser's kind registry
     * @param atom the callback that recognizes and evaluates primary expressions
     * @param values the callbacks that evaluate operator reductions
     * @return the evaluated value, or {@code null} when the whole expression is absent, after an atom reports an
     *         error or skipped for nesting overflow
     * @throws NullPointerException if an argument is {@code null} or a reduction callback violates its non-null result
     *         contract
     * @throws IllegalArgumentException if the table belongs to another registry
     * @throws GrammarException if a parser limit or grammar contract configured to throw is reached
     * @throws IllegalStateException if the parser was finished or a declared operator callback was not implemented
     * @throws RuntimeException if atom, inner-rule or callback user code throws; the exception propagates unchanged
     */
    @Nullable
    public static <V> V evaluate(@NotNull final Parser parser, @NotNull final OperatorTable table,
                                 @NotNull final ValueAtom<V> atom, @NotNull final PrattValues<V> values) {
        return evaluateRun(ValueRun.create(parser, table, atom, values, false));
    }

    /**
     * Evaluates one expression and records its operator nodes when parser events are enabled.
     *
     * <p>Token consumption, atom calls, reduction order, callback arguments, diagnostics and returned values are
     * exactly those of {@link #evaluate(Parser, OperatorTable, ValueAtom, PrattValues)}. In {@link TreeMode#NONE} this
     * method
     * opens no marker and makes the same parser calls as that method. In {@link TreeMode#EVENTS}, each prefix, infix,
     * postfix, delimited and ternary application additionally becomes one node of the kind declared by its operator.
     * The node covers the operator token or tokens and every operand, with precedence and associativity reflected by
     * nesting. Events recorded by the atom remain inside the operator node. An operand not wrapped by an operator gains
     * no extra node.
     *
     * <p>A missing operand reports {@code AN0200}, and pending applications are completed as partial nodes from the
     * innermost out. A non-associative chain reports {@code AN0204} once per chain and is still reduced left to right.
     * The table's operand label, nesting limit, glued-token handling and value callback contracts are identical to
     * {@code evaluate}. Every entry uses one {@link Parser#nest()} level.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=prattEvaluateWithNodes :
     * final Pratt.ValueAtom<Long> atom = parser -> {
     *     if (!parser.at(kind(PrattKind.NUMBER))) {
     *         return null;
     *     }
     *     final long value = Long.parseLong(parser.currentText());
     *     parser.bump();
     *     return value;
     * };
     * final PrattValues<Long> values = (operator, left, right) ->
     *         operator.id() == kind(PrattKind.PLUS).id()
     *                 ? value(left) + value(right) : value(left) * value(right);
     * final AtomicReference<Long> value = new AtomicReference<>();
     * final ParseResult<Void> result = Parsing.parseTree(
     *         tokens, kind(PrattKind.ROOT), parser -> parser,
     *         parser -> value.set(Pratt.evaluateWithNodes(parser, table, atom, values)));
     * return value.get() + "\n" + Objects.requireNonNull(result.events()).dump();
     * }
     * <!-- @formatter:on -->
     *
     * @param <V> the non-null recovery-capable value type
     * @param parser the active parser receiving tokens, events and diagnostics
     * @param table the immutable table built for the parser's kind registry
     * @param atom the callback that recognizes and evaluates primary expressions
     * @param values the callbacks that evaluate operator reductions
     * @return the evaluated value, or {@code null} when the whole expression is absent, after an atom reports an error
     *         or skipped for nesting overflow
     * @throws NullPointerException if an argument is {@code null} or a reduction callback violates its non-null result
     *         contract
     * @throws IllegalArgumentException if the table belongs to another registry
     * @throws GrammarException if a parser limit or grammar contract configured to throw is reached
     * @throws IllegalStateException if the parser was finished or a declared operator callback was not implemented
     * @throws RuntimeException if atom, inner-rule or callback user code throws; the exception propagates unchanged
     * @see #evaluate(Parser, OperatorTable, ValueAtom, PrattValues)
     */
    @Nullable
    public static <V> V evaluateWithNodes(@NotNull final Parser parser, @NotNull final OperatorTable table,
                                          @NotNull final ValueAtom<V> atom, @NotNull final PrattValues<V> values) {
        return evaluateRun(ValueRun.create(parser, table, atom, values, true));
    }

    /**
     * Drives one marker-mode expression after opening its nesting scope on the small driver frame.
     *
     * <p>The driver makes the calls that nest most deeply and nothing else: the atom and a ternary middle. All
     * parsing between two such calls and every value that outlives a nested call belong to the {@link TreeRun} on the
     * heap. The scope stays local to this small driver frame, while the large operator-loop frame has returned before
     * a nested call starts. A delimited group is parsed by {@link TreeRun#delimited()}, whose frame only a nested group
     * keeps.
     *
     * <p>A failure of a nested call or of the run closes the open scopes innermost first, records a failure to close
     * as suppressed and propagates unchanged, exactly as nested {@code try}-with-resources statements would.
     *
     * @param run the validated expression state
     * @return the completed expression, or {@code null} when absent or skipped for nesting overflow
     */
    @Nullable
    private static CompletedMarker parseTree(@NotNull final TreeRun run) {
        try (NestingScope nesting = run.parser.nest()) {
            if (nesting.overflowed()) {
                return null;
            }
            try {
                int step = run.awaitOperand();
                while (step != STEP_DONE) {
                    if (step == STEP_ATOM) {
                        step = run.operand(run.atom.parse(run.parser));
                    } else if (step == STEP_DELIMITED) {
                        step = run.delimited();
                    } else {
                        step = run.closeTernary(parseTree(TreeRun.create(run.parser, run.table, run.atom, 0)));
                    }
                }
            } catch (final Throwable failure) {
                run.abort(failure);
                throw failure;
            }
            return run.lhs;
        }
    }

    /**
     * Drives one value-mode expression after opening its nesting scope on the small driver frame.
     *
     * <p>Like {@link #parseTree(TreeRun)}, the driver only calls the atom and a ternary middle and leaves everything
     * else to the {@link ValueRun} on the heap, so that one level of expression nesting keeps two small frames on the
     * thread stack.
     *
     * @param <V> the evaluated value type
     * @param run the validated expression state
     * @return the evaluated expression, or {@code null} when absent or skipped for nesting overflow
     */
    @Nullable
    private static <V> V evaluateRun(@NotNull final ValueRun<V> run) {
        try (NestingScope nesting = run.parser.nest()) {
            if (nesting.overflowed()) {
                return null;
            }
            try {
                int step = run.awaitOperand();
                while (step != STEP_DONE) {
                    if (step == STEP_ATOM) {
                        step = run.operand(run.atom.parse(run.parser));
                    } else if (step == STEP_DELIMITED) {
                        step = run.delimited();
                    } else {
                        step = run.closeTernary(evaluateRun(
                                ValueRun.create(run.parser, run.table, run.atom, run.values, run.nodes)));
                    }
                }
            } catch (final Throwable failure) {
                run.abort(failure);
                throw failure;
            }
            return run.lhs;
        }
    }

    /**
     * Closes the run-owned scopes that remain open, innermost first, while a failure propagates.
     *
     * <p>A failure to close is recorded as suppressed, as a {@code try}-with-resources statement would record it. The
     * whole-expression scope is local to the driver and closes after the failure cleanup.
     *
     * @param expectation the expectation scope around the atom call, or {@code null} when it is not open
     * @param group the nesting scope of a delimited group, or {@code null} when it is not open
     * @param failure the propagating failure
     */
    private static void closeAfterFailure(@Nullable final ExpectationScope expectation,
                                          @Nullable final NestingScope group,
                                          @NotNull final Throwable failure) {
        if (expectation != null) {
            try {
                expectation.close();
            } catch (final Throwable suppressed) {
                failure.addSuppressed(suppressed);
            }
        }
        if (group != null) {
            try {
                group.close();
            } catch (final Throwable suppressed) {
                failure.addSuppressed(suppressed);
            }
        }
    }

    /**
     * Opens an operator marker around the current value-mode left operand.
     *
     * <p>The pending marker starts before a bare atom. Once an earlier operator has completed, its completed marker is
     * preceded instead so the next operator wraps the already built node.
     *
     * @param pending the marker opened before the atom, or {@code null} after an operator wrapped it
     * @param completed the most recently completed operator node, or {@code null} while {@code pending} is available
     * @return the open marker that wraps the left operand
     * @throws NullPointerException if both {@code pending} and {@code completed} are {@code null}
     */
    @NotNull
    private static Marker wrapValueNode(@Nullable final Marker pending, @Nullable final CompletedMarker completed) {
        return pending != null ? pending : Objects.requireNonNull(completed, "completed").precede();
    }

    /**
     * Classifies the current token once, preferring the longest matching glued candidate.
     *
     * @param parser the active parser
     * @param table the registry-compatible table
     * @return the applicable operator, or {@code null}
     */
    @Nullable
    private static Operator lookAhead(@NotNull final Parser parser, @NotNull final OperatorTable table) {
        final SyntaxKind current = parser.current();
        final Operator[] candidates = table.glued(current.id());
        if (candidates != null) {
            for (final Operator candidate : candidates) {
                if (parser.atGlued(candidate.operator,
                        Objects.requireNonNull(candidate.gluedFirst, "gluedFirst"),
                        Objects.requireNonNull(candidate.gluedRest, "gluedRest"))) {
                    return candidate;
                }
            }
        }
        return table.led(current.id());
    }

    /**
     * Consumes an ordinary operator token or a prevalidated glued token group.
     *
     * @param parser the active parser
     * @param operator the matched operator
     */
    private static void consume(@NotNull final Parser parser, @NotNull final Operator operator) {
        if (operator.gluedCount == 0) {
            parser.bump();
        } else {
            parser.bumpGlued(operator.operator, operator.gluedCount);
        }
    }

    /**
     * Completes every pending tree frame after a missing operand.
     *
     * @param parser the active parser whose cancellation source is polled
     * @param frames the non-empty pending stack
     * @return the outermost completed partial node
     */
    @NotNull
    private static CompletedMarker reduceAll(@NotNull final Parser parser, @NotNull final List<Frame> frames) {
        CompletedMarker result = null;
        int reductions = 0;
        while (!frames.isEmpty()) {
            final Frame frame = frames.removeLast();
            result = frame.marker.complete(frame.operator.node);
            reductions++;
            checkReductionCancellation(parser, reductions);
        }
        return Objects.requireNonNull(result, "result");
    }

    /**
     * Reduces every pending value frame after a missing operand.
     *
     * @param <V> the evaluated value type
     * @param parser the active parser whose cancellation source is polled
     * @param frames the non-empty pending stack
     * @param values the reduction callbacks
     * @return the outermost non-null recovery value
     */
    @NotNull
    private static <V> V reduceAllValues(@NotNull final Parser parser,
                                         @NotNull final List<ValueFrame<V>> frames,
                                         @NotNull final PrattValues<V> values) {
        final ValueFrame<V> innermost = frames.removeLast();
        V result = reduceValue(innermost, null, values);
        if (innermost.marker != null) {
            innermost.marker.complete(innermost.operator.node);
        }
        int reductions = 1;
        checkReductionCancellation(parser, reductions);
        while (!frames.isEmpty()) {
            final ValueFrame<V> frame = frames.removeLast();
            result = reduceValue(frame, result, values);
            if (frame.marker != null) {
                frame.marker.complete(frame.operator.node);
            }
            reductions++;
            checkReductionCancellation(parser, reductions);
        }
        return result;
    }

    /**
     * Dispatches one pending prefix, infix or ternary value reduction.
     *
     * @param <V> the evaluated value type
     * @param frame the pending operator and saved operands
     * @param right the current right operand, possibly missing
     * @param values the reduction callbacks
     * @return the callback's required non-null result
     */
    @NotNull
    private static <V> V reduceValue(@NotNull final ValueFrame<V> frame, @Nullable final V right,
                                     @NotNull final PrattValues<V> values) {
        final V result = switch (frame.operator.role) {
            case PREFIX -> values.prefix(frame.operator.operator, right);
            case INFIX -> values.infix(frame.operator.operator, frame.left, right);
            case TERNARY -> values.ternary(frame.left, frame.middle, right);
            case POSTFIX, DELIMITED -> throw new AssertionError(
                    "immediate operator appeared in value frame: " + frame.operator.role);
        };
        return Objects.requireNonNull(result, "PrattValues callback returned null");
    }

    /**
     * Emits the one structured non-associative-chain diagnostic for a chain.
     *
     * @param parser the active parser receiving the fully built diagnostic
     * @param operator the second non-associative operator
     * @param firstSpan the first operator's first-token span
     * @param secondSpan the second operator's first-token span
     */
    private static void reportChain(@NotNull final Parser parser, @NotNull final Operator operator,
                                    @NotNull final Span firstSpan, @NotNull final Span secondSpan) {
        final String fixedText = operator.operator.fixedText();
        final String spelling = fixedText == null ? operator.operator.name() : fixedText;
        final Message message = ParseCodes.OPERATOR_NOT_CHAINABLE.template().bind(
                Arg.code("operator", spelling));
        final Diagnostic diagnostic = Diagnostic.builder(ParseCodes.OPERATOR_NOT_CHAINABLE, message)
                .label(Label.primary(secondSpan))
                .label(Label.secondary(firstSpan, "first operator of the chain"))
                .help("add parentheses to group the operands")
                .build();
        parser.report(diagnostic);
    }

    /**
     * Polls cancellation at the fixed interval for loops that perform no parser operation.
     *
     * @param parser the parser owning the cancellation source
     * @param reductions the one-based reduction count
     */
    private static void checkReductionCancellation(@NotNull final Parser parser, final int reductions) {
        if ((reductions & (REDUCTION_CANCELLATION_INTERVAL - 1)) == 0) {
            parser.options().cancellation().checkCancelled();
        }
    }

    /**
     * Validates the public minimum-level range.
     *
     * @param minLevel the candidate inclusive minimum
     * @throws IllegalArgumentException if the value is outside 0 through 1000
     */
    private static void requireMinimumLevel(final int minLevel) {
        if (minLevel < 0 || minLevel > 1000) {
            throw new IllegalArgumentException("minLevel must be in [0, 1000]: " + minLevel);
        }
    }

    /**
     * Parses one primary expression for tree mode.
     *
     * <p>An implementation returns {@code null} without consuming when no expression starts at the current position.
     * Consuming before returning {@code null} is accepted when the atom has already reported an error; the driver
     * treats
     * it as a missing operand and its follow-up expected-expression error is normally cascade-suppressed. Runtime
     * exceptions propagate unchanged.
     *
     * <h2>Thread safety</h2>
     * The callback runs on the parser's thread. A shared implementation must protect its own mutable captured state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #expression(Parser, OperatorTable, Atom)
     */
    @FunctionalInterface
    @ApiStatus.OverrideOnly
    public interface Atom {

        /**
         * Parses one primary expression at the current significant-token position.
         *
         * @param parser the same active parser passed to the expression driver
         * @return the completed primary node, or {@code null} when absent or already diagnosed
         * @throws RuntimeException if the implementation aborts; the exception propagates unchanged
         */
        @Nullable
        CompletedMarker parse(@NotNull final Parser parser);
    }

    /**
     * Parses and evaluates one primary expression for value mode.
     *
     * <p>An implementation returns {@code null} without consuming when no expression starts at the current position.
     * Consuming before returning {@code null} is accepted when the atom has already reported an error; the driver
     * treats
     * it as a missing operand and its follow-up expected-expression error is normally cascade-suppressed. Runtime
     * exceptions propagate unchanged.
     *
     * <h2>Thread safety</h2>
     * The callback runs on the parser's thread. A shared implementation must protect its own mutable captured state.
     *
     * @param <V> the non-null primary-value type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #evaluate(Parser, OperatorTable, ValueAtom, PrattValues)
     */
    @FunctionalInterface
    @ApiStatus.OverrideOnly
    public interface ValueAtom<V> {

        /**
         * Parses and evaluates one primary at the current significant-token position.
         *
         * @param parser the same active parser passed to the expression driver
         * @return the primary value, or {@code null} when absent or already diagnosed
         * @throws RuntimeException if the implementation aborts; the exception propagates unchanged
         */
        @Nullable
        V parse(@NotNull final Parser parser);
    }

    /**
     * Retains one pending marker reduction and non-associative-chain state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Open marker that already contains every parsed left-side child.
         */
        @NotNull
        private final Marker marker;

        /**
         * Pending prefix, infix or ternary operator.
         */
        @NotNull
        private final Operator operator;

        /**
         * Cached right binding power used by the hot comparison.
         */
        private final int rbp;

        /**
         * Whether the pending non-associative chain already emitted its one diagnostic.
         */
        private final boolean chainReported;

        /**
         * First-token span for a pending non-associative operator.
         */
        @Nullable
        private final Span operatorSpan;

        /**
         * Creates one pending tree frame.
         *
         * @param marker the open reduction marker
         * @param operator the pending operator
         * @param chainReported whether its chain was already diagnosed
         * @param operatorSpan the optional non-associative operator span
         */
        private Frame(@NotNull final Marker marker, @NotNull final Operator operator,
                      final boolean chainReported, @Nullable final Span operatorSpan) {
            this.marker = marker;
            this.operator = operator;
            this.rbp = operator.rbp;
            this.chainReported = chainReported;
            this.operatorSpan = operatorSpan;
        }
    }

    /**
     * Retains one pending value reduction and its already computed operands.
     *
     * @param <V> the evaluated value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueFrame<V> {

        /**
         * Saved left operand for infix and ternary reductions.
         */
        @Nullable
        private final V left;

        /**
         * Saved middle operand for ternary reductions.
         */
        @Nullable
        private final V middle;

        /**
         * Open operator marker when node recording is enabled.
         */
        @Nullable
        private final Marker marker;

        /**
         * Pending prefix, infix or ternary operator.
         */
        @NotNull
        private final Operator operator;

        /**
         * Cached right binding power used by the hot comparison.
         */
        private final int rbp;

        /**
         * Whether the pending non-associative chain already emitted its one diagnostic.
         */
        private final boolean chainReported;

        /**
         * First-token span for a pending non-associative operator.
         */
        @Nullable
        private final Span operatorSpan;

        /**
         * Creates one pending value frame.
         *
         * @param left the saved left operand, when applicable
         * @param middle the saved ternary middle operand, when applicable
         * @param marker the optional open operator marker
         * @param operator the pending operator
         * @param chainReported whether its chain was already diagnosed
         * @param operatorSpan the optional non-associative operator span
         */
        private ValueFrame(@Nullable final V left, @Nullable final V middle, @Nullable final Marker marker,
                           @NotNull final Operator operator, final boolean chainReported,
                           @Nullable final Span operatorSpan) {
            this.left = left;
            this.middle = middle;
            this.marker = marker;
            this.operator = operator;
            this.rbp = operator.rbp;
            this.chainReported = chainReported;
            this.operatorSpan = operatorSpan;
        }
    }

    /**
     * Holds one marker-mode expression: its arguments, its scopes and all parsing state between nested calls.
     *
     * <p>{@link #parseTree(TreeRun)} calls the atom and ternary middles and hands every other step to this object.
     * Each method that returns a step has parsed as far as it can without such a call; the step tells the driver what
     * is due. Because the pending stack, the left operand, its non-associative-chain state and the open scopes live
     * here, none of them occupies the thread stack while a nested expression is parsed. The value-mode counterpart is
     * {@link ValueRun}; the marker bookkeeping of the two must stay aligned.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TreeRun {

        /**
         * Active parser.
         */
        @NotNull
        private final Parser parser;

        /**
         * Registry-compatible operator table.
         */
        @NotNull
        private final OperatorTable table;

        /**
         * Primary-expression callback.
         */
        @NotNull
        private final Atom atom;

        /**
         * Smallest left binding power a top-level operator needs while no reduction is pending.
         */
        private final int floor;

        /**
         * Operand label that hides the atom's own probes, or {@code null} to record {@code expression}.
         */
        @Nullable
        private final String label;

        /**
         * Pending prefix, infix and ternary reductions, innermost last.
         */
        @NotNull
        private final List<Frame> frames = new ArrayList<>(4);

        /**
         * Expectation scope around the atom call that is due, when the table has an operand label.
         */
        @Nullable
        private ExpectationScope expectation;

        /**
         * Nesting scope of the delimited group that is being parsed.
         */
        @Nullable
        private NestingScope group;

        /**
         * Number of reductions performed, used to space cancellation polls.
         */
        private int reductions;

        /**
         * Current left operand and, once the run is done, the result.
         */
        @Nullable
        private CompletedMarker lhs;

        /**
         * Level of the non-associative operator that produced the left operand, or zero.
         */
        private int lhsNonAssociativeLevel;

        /**
         * Node kind id of the non-associative operator that produced the left operand, or {@code -1}.
         */
        private int lhsNodeId = -1;

        /**
         * Whether the left operand's non-associative chain already emitted its one diagnostic.
         */
        private boolean lhsChainReported;

        /**
         * First-token span of the non-associative operator that produced the left operand.
         */
        @Nullable
        private Span lhsOperatorSpan;

        /**
         * Delimited or ternary operator whose nested call is due.
         */
        @Nullable
        private Operator pending;

        /**
         * Open marker of the pending delimited or ternary operator.
         */
        @Nullable
        private Marker pendingMarker;

        /**
         * Creates the state of one expression before its nesting scope opens.
         *
         * @param parser the active parser
         * @param table the registry-compatible table
         * @param atom the primary-expression callback
         * @param floor the doubled minimum level admitted at the top level
         */
        private TreeRun(@NotNull final Parser parser, @NotNull final OperatorTable table, @NotNull final Atom atom,
                        final int floor) {
            this.parser = parser;
            this.table = table;
            this.atom = atom;
            this.floor = floor;
            this.label = table.operandLabel();
        }

        /**
         * Validates the arguments of a public entry and creates its expression state.
         *
         * @param parser the active parser
         * @param table the operator table
         * @param atom the primary-expression callback
         * @param minLevel the inclusive top-level minimum
         * @return the validated expression state
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if {@code minLevel} is outside 0 through 1000 or the table belongs to
         *         another registry
         */
        @NotNull
        @SuppressWarnings("ReferenceEquality")
        private static TreeRun create(@NotNull final Parser parser, @NotNull final OperatorTable table,
                                      @NotNull final Atom atom, final int minLevel) {
            Objects.requireNonNull(parser, "parser");
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(atom, "atom");
            requireMinimumLevel(minLevel);
            if (table.registry() != parser.vocabulary().registry()) {
                throw new IllegalArgumentException("operator table belongs to a different registry");
            }
            return new TreeRun(parser, table, atom, 2 * minLevel);
        }

        /**
         * Consumes the prefix operators before the next operand and prepares the atom call.
         *
         * @return {@link #STEP_ATOM}
         */
        private int awaitOperand() {
            while (true) {
                final Operator prefix = this.table.nud(this.parser.current().id());
                if (prefix == null) {
                    break;
                }
                final Marker marker = this.parser.open();
                this.parser.bump();
                this.frames.addLast(new Frame(marker, prefix, false, null));
            }
            if (this.label == null) {
                this.parser.expected("expression");
            } else {
                this.expectation = this.parser.expecting(this.label);
            }
            return STEP_ATOM;
        }

        /**
         * Accepts the atom's result and applies the operators that follow an operand.
         *
         * @param operand the node the atom completed, or {@code null} when it produced none
         * @return the next driver step
         */
        private int operand(@Nullable final CompletedMarker operand) {
            final ExpectationScope scope = this.expectation;
            if (scope != null) {
                this.expectation = null;
                scope.close();
            }
            if (operand == null) {
                if (this.frames.isEmpty()) {
                    this.lhs = null;
                } else {
                    this.parser.errorExpected();
                    this.lhs = reduceAll(this.parser, this.frames);
                }
                return this.done();
            }
            this.lhs = operand;
            this.clearChain();
            return this.operators();
        }

        /**
         * Parses the pending delimited group with its inner rule, closes it and applies the operators that follow it.
         *
         * <p>The inner rule is called from here and not from the driver, so that whatever the virtual machine inlines
         * from the rule lands in this frame, which only a nested group keeps on the thread stack.
         *
         * @return the next driver step
         */
        private int delimited() {
            final Operator operator = Objects.requireNonNull(this.pending, "pending");
            Objects.requireNonNull(operator.inner, "inner").parse(this.parser);
            this.parser.expect(Objects.requireNonNull(operator.close, "close"));
            final NestingScope scope = Objects.requireNonNull(this.group, "group");
            this.group = null;
            scope.close();
            this.lhs = Objects.requireNonNull(this.pendingMarker, "pendingMarker").complete(operator.node);
            this.clearChain();
            return this.operators();
        }

        /**
         * Reports a missing ternary middle, expects the separator, pushes the pending ternary reduction and prepares
         * the atom call for the right operand.
         *
         * @param middle the node of the middle operand, or {@code null} when it is absent
         * @return {@link #STEP_ATOM}
         */
        private int closeTernary(@Nullable final CompletedMarker middle) {
            if (middle == null) {
                this.parser.errorExpected();
            }
            final Operator operator = Objects.requireNonNull(this.pending, "pending");
            this.parser.expect(Objects.requireNonNull(operator.colon, "colon"));
            this.frames.addLast(new Frame(
                    Objects.requireNonNull(this.pendingMarker, "pendingMarker"), operator, false, null));
            return this.awaitOperand();
        }

        /**
         * Marks the completed expression, whose result {@link #lhs} now holds.
         *
         * @return {@link #STEP_DONE}
         */
        private int done() {
            return STEP_DONE;
        }

        /**
         * Closes every run-owned scope, innermost first, while a failure propagates.
         *
         * @param failure the propagating failure, which receives failures to close as suppressed
         */
        private void abort(@NotNull final Throwable failure) {
            closeAfterFailure(this.expectation, this.group, failure);
        }

        /**
         * Marks the left operand as not produced by a non-associative operator.
         */
        private void clearChain() {
            this.lhsNonAssociativeLevel = 0;
            this.lhsNodeId = -1;
            this.lhsChainReported = false;
            this.lhsOperatorSpan = null;
        }

        /**
         * Reduces and applies operators after the left operand until a nested call is due or the expression ends.
         *
         * @return {@link #STEP_DONE}, {@link #STEP_ATOM}, {@link #STEP_DELIMITED} or {@link #STEP_TERNARY}
         */
        private int operators() {
            while (true) {
                final Operator lookahead = lookAhead(this.parser, this.table);
                while (true) {
                    final int limit = this.frames.isEmpty() ? this.floor : this.frames.getLast().rbp;
                    if (lookahead != null && lookahead.lbp >= limit) {
                        break;
                    }
                    if (this.frames.isEmpty()) {
                        return this.done();
                    }
                    final Frame frame = this.frames.removeLast();
                    this.lhs = frame.marker.complete(frame.operator.node);
                    this.lhsNonAssociativeLevel = frame.operator.nonAssociative ? frame.operator.level : 0;
                    this.lhsNodeId = frame.operator.nonAssociative ? frame.operator.node.id() : -1;
                    this.lhsChainReported = frame.chainReported;
                    this.lhsOperatorSpan = frame.operatorSpan;
                    this.reductions++;
                    checkReductionCancellation(this.parser, this.reductions);
                }

                final Operator operator = Objects.requireNonNull(lookahead, "lookahead");
                final CompletedMarker left = Objects.requireNonNull(this.lhs, "lhs");
                switch (operator.role) {
                    case POSTFIX -> {
                        final Marker marker = left.precede();
                        consume(this.parser, operator);
                        this.lhs = marker.complete(operator.node);
                        this.clearChain();
                    }
                    case DELIMITED -> {
                        final Marker marker = left.precede();
                        final NestingScope scope = this.parser.nest();
                        if (scope.overflowed()) {
                            scope.close();
                            this.lhs = marker.complete(operator.node);
                            this.clearChain();
                        } else {
                            this.group = scope;
                            this.pending = operator;
                            this.pendingMarker = marker;
                            this.parser.bump();
                            return STEP_DELIMITED;
                        }
                    }
                    case TERNARY -> {
                        this.pendingMarker = left.precede();
                        this.pending = operator;
                        this.parser.bump();
                        return STEP_TERNARY;
                    }
                    case INFIX -> {
                        final boolean sameChain = operator.nonAssociative
                                && operator.level == this.lhsNonAssociativeLevel
                                && operator.node.id() == this.lhsNodeId;
                        final Span currentOperatorSpan = operator.nonAssociative ? this.parser.currentSpan() : null;
                        if (sameChain && !this.lhsChainReported) {
                            reportChain(this.parser, operator,
                                    Objects.requireNonNull(this.lhsOperatorSpan, "firstOperatorSpan"),
                                    Objects.requireNonNull(currentOperatorSpan, "secondOperatorSpan"));
                        }
                        final Marker marker = left.precede();
                        consume(this.parser, operator);
                        this.frames.addLast(new Frame(marker, operator, sameChain, currentOperatorSpan));
                        return this.awaitOperand();
                    }
                    case PREFIX -> throw new AssertionError("prefix operator appeared in left lookup");
                    default -> throw new AssertionError("unknown operator role " + operator.role);
                }
            }
        }
    }

    /**
     * Holds one value-mode expression: its arguments, its scopes and all evaluation state between nested calls.
     *
     * <p>{@link #evaluateRun(ValueRun)} calls the atom and ternary middles and hands every other step to this object,
     * for the reason given at {@link TreeRun}. The marker bookkeeping of the two must stay aligned.
     *
     * @param <V> the evaluated value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueRun<V> {

        /**
         * Active parser.
         */
        @NotNull
        private final Parser parser;

        /**
         * Registry-compatible operator table.
         */
        @NotNull
        private final OperatorTable table;

        /**
         * Primary-value callback.
         */
        @NotNull
        private final ValueAtom<V> atom;

        /**
         * Reduction callbacks.
         */
        @NotNull
        private final PrattValues<V> values;

        /**
         * Whether reductions record operator nodes.
         */
        private final boolean nodes;

        /**
         * Operand label that hides the atom's own probes, or {@code null} to record {@code expression}.
         */
        @Nullable
        private final String label;

        /**
         * Pending prefix, infix and ternary reductions, innermost last.
         */
        @NotNull
        private final List<ValueFrame<V>> frames = new ArrayList<>(4);

        /**
         * Expectation scope around the atom call that is due, when the table has an operand label.
         */
        @Nullable
        private ExpectationScope expectation;

        /**
         * Nesting scope of the delimited group that is being parsed.
         */
        @Nullable
        private NestingScope group;

        /**
         * Number of reductions performed, used to space cancellation polls.
         */
        private int reductions;

        /**
         * Current left operand and, once the run is done, the result.
         */
        @Nullable
        private V lhs;

        /**
         * Marker opened before a bare atom that no operator has wrapped yet.
         */
        @Nullable
        private Marker lhsPending;

        /**
         * Most recently completed operator node around the left operand.
         */
        @Nullable
        private CompletedMarker lhsNode;

        /**
         * Level of the non-associative operator that produced the left operand, or zero.
         */
        private int lhsNonAssociativeLevel;

        /**
         * Node kind id of the non-associative operator that produced the left operand, or {@code -1}.
         */
        private int lhsNodeId = -1;

        /**
         * Whether the left operand's non-associative chain already emitted its one diagnostic.
         */
        private boolean lhsChainReported;

        /**
         * First-token span of the non-associative operator that produced the left operand.
         */
        @Nullable
        private Span lhsOperatorSpan;

        /**
         * Delimited or ternary operator whose nested call is due.
         */
        @Nullable
        private Operator pending;

        /**
         * Open marker of the pending delimited or ternary operator when nodes are recorded.
         */
        @Nullable
        private Marker pendingMarker;

        /**
         * Creates the state of one expression before its nesting scope opens.
         *
         * @param parser the active parser
         * @param table the registry-compatible table
         * @param atom the primary-value callback
         * @param values the reduction callbacks
         * @param nodes whether reductions record operator nodes
         */
        private ValueRun(@NotNull final Parser parser, @NotNull final OperatorTable table,
                         @NotNull final ValueAtom<V> atom, @NotNull final PrattValues<V> values,
                         final boolean nodes) {
            this.parser = parser;
            this.table = table;
            this.atom = atom;
            this.values = values;
            this.nodes = nodes;
            this.label = table.operandLabel();
        }

        /**
         * Validates the arguments of a public entry and creates its expression state.
         *
         * @param <V> the evaluated value type
         * @param parser the active parser
         * @param table the operator table
         * @param atom the primary-value callback
         * @param values the reduction callbacks
         * @param nodes whether reductions record operator nodes when the parser records events
         * @return the validated expression state
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if the table belongs to another registry
         */
        @NotNull
        @SuppressWarnings("ReferenceEquality")
        private static <V> ValueRun<V> create(@NotNull final Parser parser, @NotNull final OperatorTable table,
                                              @NotNull final ValueAtom<V> atom,
                                              @NotNull final PrattValues<V> values, final boolean nodes) {
            Objects.requireNonNull(parser, "parser");
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(atom, "atom");
            Objects.requireNonNull(values, "values");
            if (table.registry() != parser.vocabulary().registry()) {
                throw new IllegalArgumentException("operator table belongs to a different registry");
            }
            return new ValueRun<>(parser, table, atom, values,
                    nodes && parser.options().treeMode() == TreeMode.EVENTS);
        }

        /**
         * Consumes the prefix operators before the next operand, opens the marker that a later operator uses to wrap
         * the operand and prepares the atom call.
         *
         * @return {@link #STEP_ATOM}
         */
        private int awaitOperand() {
            while (true) {
                final Operator prefix = this.table.nud(this.parser.current().id());
                if (prefix == null) {
                    break;
                }
                final Marker marker = this.nodes ? this.parser.open() : null;
                this.parser.bump();
                this.frames.addLast(new ValueFrame<>(null, null, marker, prefix, false, null));
            }
            this.lhsPending = this.nodes ? this.parser.open() : null;
            this.lhsNode = null;
            if (this.label == null) {
                this.parser.expected("expression");
            } else {
                this.expectation = this.parser.expecting(this.label);
            }
            return STEP_ATOM;
        }

        /**
         * Accepts the atom's result and applies the operators that follow an operand.
         *
         * @param operand the value the atom produced, or {@code null} when it produced none
         * @return the next driver step
         */
        private int operand(@Nullable final V operand) {
            final ExpectationScope scope = this.expectation;
            if (scope != null) {
                this.expectation = null;
                scope.close();
            }
            if (operand == null) {
                if (this.lhsPending != null) {
                    this.lhsPending.abandon();
                }
                if (this.frames.isEmpty()) {
                    this.lhs = null;
                } else {
                    this.parser.errorExpected();
                    this.lhs = reduceAllValues(this.parser, this.frames, this.values);
                }
                return this.done();
            }
            this.lhs = operand;
            this.clearChain();
            return this.operators();
        }

        /**
         * Parses the pending delimited group with its inner rule, closes it, applies its operator and then the
         * operators that follow it.
         *
         * <p>The inner rule is called from here and not from the driver, for the reason given at
         * {@link TreeRun#delimited()}.
         *
         * @return the next driver step
         */
        private int delimited() {
            final Operator operator = Objects.requireNonNull(this.pending, "pending");
            Objects.requireNonNull(operator.inner, "inner").parse(this.parser);
            this.parser.expect(Objects.requireNonNull(operator.close, "close"));
            final NestingScope scope = Objects.requireNonNull(this.group, "group");
            this.group = null;
            scope.close();
            this.applyDelimited(operator, this.pendingMarker);
            return this.operators();
        }

        /**
         * Reports a missing ternary middle, expects the separator, pushes the pending ternary reduction and prepares
         * the atom call for the right operand.
         *
         * @param middle the evaluated middle operand, or {@code null} when it is absent
         * @return {@link #STEP_ATOM}
         */
        private int closeTernary(@Nullable final V middle) {
            if (middle == null) {
                this.parser.errorExpected();
            }
            final Operator operator = Objects.requireNonNull(this.pending, "pending");
            this.parser.expect(Objects.requireNonNull(operator.colon, "colon"));
            this.frames.addLast(new ValueFrame<>(this.lhs, middle, this.pendingMarker, operator, false, null));
            return this.awaitOperand();
        }

        /**
         * Marks the completed expression, whose result {@link #lhs} now holds.
         *
         * @return {@link #STEP_DONE}
         */
        private int done() {
            return STEP_DONE;
        }

        /**
         * Closes every run-owned scope, innermost first, while a failure propagates.
         *
         * @param failure the propagating failure, which receives failures to close as suppressed
         */
        private void abort(@NotNull final Throwable failure) {
            closeAfterFailure(this.expectation, this.group, failure);
        }

        /**
         * Marks the left operand as not produced by a non-associative operator.
         */
        private void clearChain() {
            this.lhsNonAssociativeLevel = 0;
            this.lhsNodeId = -1;
            this.lhsChainReported = false;
            this.lhsOperatorSpan = null;
        }

        /**
         * Opens the marker of an operator that takes the current left operand and releases the operand's own marker.
         *
         * @return the open operator marker, or {@code null} when nodes are not recorded
         */
        @Nullable
        private Marker wrap() {
            final Marker marker = this.nodes ? wrapValueNode(this.lhsPending, this.lhsNode) : null;
            this.lhsPending = null;
            return marker;
        }

        /**
         * Applies a delimited operator to the left operand after its group was parsed or skipped.
         *
         * @param operator the delimited operator
         * @param marker the open operator marker, or {@code null} when nodes are not recorded
         */
        private void applyDelimited(@NotNull final Operator operator, @Nullable final Marker marker) {
            this.lhs = Objects.requireNonNull(this.values.delimited(operator.operator, this.lhs),
                    "PrattValues.delimited returned null");
            this.lhsNode = marker == null ? null : marker.complete(operator.node);
            this.clearChain();
        }

        /**
         * Reduces and applies operators after the left operand until a nested call is due or the expression ends.
         *
         * @return {@link #STEP_DONE}, {@link #STEP_ATOM}, {@link #STEP_DELIMITED} or {@link #STEP_TERNARY}
         */
        private int operators() {
            while (true) {
                final Operator lookahead = lookAhead(this.parser, this.table);
                while (true) {
                    final int limit = this.frames.isEmpty() ? 0 : this.frames.getLast().rbp;
                    if (lookahead != null && lookahead.lbp >= limit) {
                        break;
                    }
                    if (this.frames.isEmpty()) {
                        if (this.lhsPending != null) {
                            this.lhsPending.abandon();
                        }
                        return this.done();
                    }
                    if (this.lhsPending != null) {
                        this.lhsPending.abandon();
                        this.lhsPending = null;
                    }
                    final ValueFrame<V> frame = this.frames.removeLast();
                    this.lhs = reduceValue(frame, this.lhs, this.values);
                    this.lhsNode = frame.marker == null ? null : frame.marker.complete(frame.operator.node);
                    this.lhsNonAssociativeLevel = frame.operator.nonAssociative ? frame.operator.level : 0;
                    this.lhsNodeId = frame.operator.nonAssociative ? frame.operator.node.id() : -1;
                    this.lhsChainReported = frame.chainReported;
                    this.lhsOperatorSpan = frame.operatorSpan;
                    this.reductions++;
                    checkReductionCancellation(this.parser, this.reductions);
                }

                final Operator operator = Objects.requireNonNull(lookahead, "lookahead");
                switch (operator.role) {
                    case POSTFIX -> {
                        final Marker marker = this.wrap();
                        consume(this.parser, operator);
                        this.lhs = Objects.requireNonNull(this.values.postfix(operator.operator, this.lhs),
                                "PrattValues.postfix returned null");
                        this.lhsNode = marker == null ? null : marker.complete(operator.node);
                        this.clearChain();
                    }
                    case DELIMITED -> {
                        final Marker marker = this.wrap();
                        final NestingScope scope = this.parser.nest();
                        if (scope.overflowed()) {
                            scope.close();
                            this.applyDelimited(operator, marker);
                        } else {
                            this.group = scope;
                            this.pending = operator;
                            this.pendingMarker = marker;
                            this.parser.bump();
                            return STEP_DELIMITED;
                        }
                    }
                    case TERNARY -> {
                        this.pendingMarker = this.wrap();
                        this.pending = operator;
                        this.parser.bump();
                        return STEP_TERNARY;
                    }
                    case INFIX -> {
                        final boolean sameChain = operator.nonAssociative
                                && operator.level == this.lhsNonAssociativeLevel
                                && operator.node.id() == this.lhsNodeId;
                        final Span currentOperatorSpan = operator.nonAssociative ? this.parser.currentSpan() : null;
                        if (sameChain && !this.lhsChainReported) {
                            reportChain(this.parser, operator,
                                    Objects.requireNonNull(this.lhsOperatorSpan, "firstOperatorSpan"),
                                    Objects.requireNonNull(currentOperatorSpan, "secondOperatorSpan"));
                        }
                        final Marker marker = this.wrap();
                        consume(this.parser, operator);
                        this.frames.addLast(
                                new ValueFrame<>(this.lhs, null, marker, operator, sameChain, currentOperatorSpan));
                        return this.awaitOperand();
                    }
                    case PREFIX -> throw new AssertionError("prefix operator appeared in left lookup");
                    default -> throw new AssertionError("unknown operator role " + operator.role);
                }
            }
        }
    }
}

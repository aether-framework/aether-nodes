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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.Checkpoint;
import de.splatgames.aether.nodes.parse.ExpectationScope;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Executes one immutable program with an explicit growable frame stack.
 *
 * <p>Ordinary graph traversal uses no Java recursion. Expression atoms re-enter the same frame machine through the core
 * Pratt driver; each such entry owns one parser nesting level, so recursive expression depth is bounded by the parser's
 * nesting limit. A reference is entered only when its analyzed start predicate holds; left recursion is rejected during
 * compilation, and every successful consuming shape advances. The parser's checkpoint fuel accounting bounds
 * repeated rewound work beneath an outer speculative candidate while a top-level candidate's successful consumption
 * resets ordinary lookup fuel. The executor independently checks cancellation every 65,536 machine steps in addition
 * to parser-level polls.
 *
 * <p>The private absent sentinel is distinct from a present null. It propagates through composites without invoking
 * user mapping or combining functions and becomes {@code null} only at the grammar boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Executor {

    /**
     * Initial frame capacity before geometric growth.
     */
    private static final int INITIAL_CAPACITY = 32;

    /**
     * Number of machine steps between independent cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 65_536;

    /**
     * Sentinel representing a failed match rather than a present null value.
     */
    @NotNull
    private static final Object ABSENT = new Object();

    /**
     * Recovery message used when a loop skips one unexpected token.
     */
    @NotNull
    private static final String LIST_MESSAGE = "unexpected token in list";

    /**
     * Recovery message used when a group skips input before its closer.
     */
    @NotNull
    private static final String BETWEEN_MESSAGE = "unexpected tokens before closing delimiter";

    /**
     * Core parser receiving all cursor, event and diagnostic operations.
     */
    @NotNull
    private final Parser parser;

    /**
     * Immutable analyzed program.
     */
    @NotNull
    private final Program program;

    /**
     * Whether complete-input parsing makes EOF the known follow of the root.
     */
    private final boolean rootFollowIsEof;

    /**
     * Node index for each active frame.
     */
    @NotNull
    private int[] nodes = new int[INITIAL_CAPACITY];

    /**
     * Shape-specific state for each active frame.
     */
    @NotNull
    private int[] states = new int[INITIAL_CAPACITY];

    /**
     * Shape-specific integer slot for each active frame.
     */
    @NotNull
    private int[] auxiliary = new int[INITIAL_CAPACITY];

    /**
     * First shape-specific object slot for each active frame.
     */
    @NotNull
    private Object[] firstSlots = new Object[INITIAL_CAPACITY];

    /**
     * Second shape-specific object slot for each active frame.
     */
    @NotNull
    private Object[] secondSlots = new Object[INITIAL_CAPACITY];

    /**
     * Recovery scope owned by each active frame, or {@code null}.
     */
    @NotNull
    private RecoveryScope[] recoveryScopes = new RecoveryScope[INITIAL_CAPACITY];

    /**
     * Whether each frame-owned recovery scope establishes a closed follow.
     */
    @NotNull
    private boolean[] closedFollows = new boolean[INITIAL_CAPACITY];

    /**
     * Number of active frame scopes that establish a closed follow.
     */
    private int closedFollowDepth;

    /**
     * Number of active frames.
     */
    private int depth;

    /**
     * Child-result register, including present null values.
     */
    @Nullable
    private Object result;

    /**
     * Countdown to the next independent cancellation poll.
     */
    private int cancellationCountdown = CANCELLATION_INTERVAL;

    /**
     * Number of nested parser checkpoints owned by speculative candidates.
     */
    private int speculativeDepth;

    /**
     * Remaining parser-fuel-equivalent machine steps below an outer speculative candidate.
     */
    private int speculativeStepsRemaining;

    /**
     * Parser position where the current non-consuming error run began, or minus one.
     */
    private int recoveryErrorPosition = -1;

    /**
     * Syntax errors observed at {@link #recoveryErrorPosition} without parser progress.
     */
    private int recoveryErrorCount;

    /**
     * Creates a thread-confined executor.
     *
     * @param parser the active core parser
     * @param program the immutable analyzed program
     * @param rootFollowIsEof whether EOF is the known follow of the root
     * @throws NullPointerException if a reference argument is {@code null}
     */
    Executor(@NotNull final Parser parser, @NotNull final Program program,
             final boolean rootFollowIsEof) {
        this.parser = Objects.requireNonNull(parser, "parser");
        this.program = Objects.requireNonNull(program, "program");
        this.rootFollowIsEof = rootFollowIsEof;
    }

    /**
     * Runs the root node to completion at the parser's current position.
     *
     * @return the root value, including a present {@code null}, or {@code null} for an absent root
     * @throws de.splatgames.aether.nodes.parse.GrammarException if a grammar bug follows a throwing policy
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws RuntimeException if a stored user function throws; the same exception propagates unchanged
     */
    @Nullable
    Object run() {
        final Object value = this.runNested(0);
        return value == ABSENT ? null : value;
    }

    /**
     * Executes one frame-machine step, including shared bounds and error observation.
     */
    private void step() {
        this.pollCancellation();
        this.chargeNestedSpeculativeWork();
        final int errorsBefore = this.parser.errorCount();
        final int positionBefore = this.parser.position();
        final int frame = this.depth - 1;
        final int nodeIndex = this.nodes[frame];
        final Node node = this.program.node(nodeIndex);
        switch (node) {
            case Node.TokenNode token -> this.runToken(token);
            case Node.TextNode text -> this.runText(text);
            case Node.ContextualNode contextual -> this.runContextual(contextual);
            case Node.SucceedNode succeed -> this.complete(succeed.value);
            case Node.CustomNode custom -> this.runCustom(nodeIndex, custom);
            case Node.SequenceNode sequence -> this.runSequence(frame, sequence);
            case Node.MapNode map -> this.runMap(frame, map);
            case Node.MarkNode mark -> this.runMark(frame, mark);
            case Node.LabelNode label -> this.runLabel(frame, label);
            case Node.ChoiceNode choice -> this.runChoice(frame, nodeIndex, choice);
            case Node.RefNode ignored -> this.runReference(frame, nodeIndex);
            case Node.OptionNode option -> this.runOption(frame, option);
            case Node.RepeatNode repeat -> this.runRepeat(frame, repeat);
            case Node.SeparatedNode separated -> this.runSeparated(frame, separated);
            case Node.BetweenNode between -> this.runBetween(frame, between);
            case Node.ExpressionNode expression -> {
                final int atom = this.program.indexOf(expression.atom);
                final PrattBridge bridge = new PrattBridge(this, atom, expression.values);
                final int before = this.parser.position();
                final Object value;
                if (this.program.consultsRecovery(atom)) {
                    this.openFollow(frame, expression.table.operatorTokens(), false);
                }
                value = Pratt.evaluateWithNodes(this.parser, expression.table, bridge, bridge);
                this.closeFollow(frame);
                if (value == null && this.parser.position() == before) {
                    this.parser.errorExpected();
                    this.complete(ABSENT);
                } else if (value == null || value == PrattBridge.MISSING) {
                    this.complete(ABSENT);
                } else {
                    this.complete(PrattBridge.unbox(value));
                }
            }
        }
        this.observeErrors(positionBefore, errorsBefore);
    }

    /**
     * Runs one node and every frame it creates before returning to the caller's depth.
     *
     * @param nodeIndex the node to execute
     * @return the erased result register, including the absent sentinel and present null
     */
    @Nullable
    private Object runNested(final int nodeIndex) {
        final int base = this.depth;
        this.push(nodeIndex);
        while (this.depth > base) {
            this.step();
        }
        return this.result;
    }

    /**
     * Runs one expression atom only when its non-recording start predicate holds.
     *
     * @param atomIndex the atom's stable program index
     * @return a non-null boxed present value, or {@code null} when absent
     */
    @Nullable
    Object runOperand(final int atomIndex) {
        if (!this.starts(atomIndex)) {
            return null;
        }
        final int base = this.depth;
        this.push(atomIndex);
        while (this.depth > base) {
            this.step();
        }
        return this.result == ABSENT ? null : PrattBridge.box(this.result);
    }

    /**
     * Matches and returns one indexed token.
     *
     * @param token the token leaf
     */
    private void runToken(@NotNull final Node.TokenNode token) {
        final Token taken = this.parser.take(token.kind);
        this.complete(taken.isMissing() ? ABSENT : taken);
    }

    /**
     * Matches one token and returns its source spelling.
     *
     * @param text the text leaf
     */
    private void runText(@NotNull final Node.TextNode text) {
        final Token taken = this.parser.take(text.kind);
        this.complete(taken.isMissing() ? ABSENT : this.parser.tokens().text(taken.index()));
    }

    /**
     * Matches an identifier spelling, remaps the event kind and reconstructs the consumed token value.
     *
     * @param contextual the contextual-token leaf
     */
    private void runContextual(@NotNull final Node.ContextualNode contextual) {
        if (this.parser.atText(contextual.text) && this.parser.current().id() == contextual.identifier.id()) {
            final int index = this.parser.currentIndex();
            final int start = this.parser.tokens().start(index);
            final int end = this.parser.tokens().end(index);
            this.parser.bumpRemap(contextual.kind);
            this.complete(new Token(contextual.kind, index, start, end));
        } else {
            this.parser.errorExpected();
            this.complete(ABSENT);
        }
    }

    /**
     * Runs a custom function only behind its analyzed start predicate and enforces progress.
     *
     * @param nodeIndex the custom node index
     * @param custom the custom node
     */
    private void runCustom(final int nodeIndex, @NotNull final Node.CustomNode custom) {
        if (!this.starts(nodeIndex)) {
            this.complete(this.reportMissing(nodeIndex));
            return;
        }
        final int position = this.parser.position();
        final Object value = custom.function.apply(this.parser);
        this.parser.requireAdvanced(position);
        this.complete(value);
    }

    /**
     * Runs sequence children and applies the selected value mode only when neither is absent.
     *
     * @param frame the active frame index
     * @param sequence the sequence node
     */
    private void runSequence(final int frame, @NotNull final Node.SequenceNode sequence) {
        switch (this.states[frame]) {
            case 0 -> {
                final int left = this.program.indexOf(sequence.left);
                final int right = this.program.indexOf(sequence.right);
                if (this.program.consultsRecovery(left)) {
                    this.openFollow(frame, this.program.recoveryKinds(right), !this.program.nullable(right));
                }
                this.states[frame] = 1;
                this.push(left);
            }
            case 1 -> {
                this.closeFollow(frame);
                this.firstSlots[frame] = this.result;
                final int right = this.program.indexOf(sequence.right);
                if (this.result == ABSENT && this.hasRepeatedRecoveryErrors() && !this.starts(right)) {
                    this.complete(ABSENT);
                } else {
                    this.states[frame] = 2;
                    this.push(right);
                }
            }
            case 2 -> {
                final Object left = this.firstSlots[frame];
                final Object right = this.result;
                final Object value;
                if (left == ABSENT || right == ABSENT) {
                    value = ABSENT;
                } else {
                    value = switch (sequence.mode) {
                        case RIGHT -> right;
                        case LEFT -> left;
                        case COMBINE -> Objects.requireNonNull(sequence.combine, "sequence combiner")
                                .apply(left, right);
                    };
                }
                this.complete(value);
            }
            default -> throw this.invalidState(frame, sequence);
        }
    }

    /**
     * Applies a mapper only to a present child result.
     *
     * @param frame the active frame index
     * @param map the mapping node
     */
    private void runMap(final int frame, @NotNull final Node.MapNode map) {
        switch (this.states[frame]) {
            case 0 -> {
                this.states[frame] = 1;
                this.push(this.program.indexOf(map.inner));
            }
            case 1 -> this.complete(this.result == ABSENT ? ABSENT : map.mapper.apply(this.result));
            default -> throw this.invalidState(frame, map);
        }
    }

    /**
     * Balances an event marker around one child, abandoning only an absent zero-width match.
     *
     * @param frame the active frame index
     * @param mark the marker node
     */
    private void runMark(final int frame, @NotNull final Node.MarkNode mark) {
        switch (this.states[frame]) {
            case 0 -> {
                this.firstSlots[frame] = this.parser.open();
                this.auxiliary[frame] = this.parser.position();
                this.states[frame] = 1;
                this.push(this.program.indexOf(mark.inner));
            }
            case 1 -> {
                final Marker marker = (Marker) this.firstSlots[frame];
                if (this.result == ABSENT && this.parser.position() == this.auxiliary[frame]) {
                    marker.abandon();
                } else {
                    marker.complete(mark.kind);
                }
                this.complete(this.result);
            }
            default -> throw this.invalidState(frame, mark);
        }
    }

    /**
     * Balances an expectation scope around one child.
     *
     * @param frame the active frame index
     * @param label the labelled node
     */
    private void runLabel(final int frame, @NotNull final Node.LabelNode label) {
        switch (this.states[frame]) {
            case 0 -> {
                this.firstSlots[frame] = this.parser.expecting(label.label);
                this.states[frame] = 1;
                this.push(this.program.indexOf(label.inner));
            }
            case 1 -> {
                ((ExpectationScope) this.firstSlots[frame]).close();
                this.complete(this.result);
            }
            default -> throw this.invalidState(frame, label);
        }
    }

    /**
     * Dispatches a deterministic choice or drives checkpointed speculative candidates.
     *
     * @param frame the active frame index
     * @param nodeIndex the choice node index
     * @param choice the choice node
     */
    private void runChoice(final int frame, final int nodeIndex, @NotNull final Node.ChoiceNode choice) {
        if (!choice.speculative) {
            this.runDeterministicChoice(frame, nodeIndex, choice);
            return;
        }
        this.runSpeculativeChoice(frame, nodeIndex, choice);
    }

    /**
     * Selects a deterministic alternative with guarded precedence.
     *
     * @param frame the active frame index
     * @param nodeIndex the choice node index
     * @param choice the deterministic choice
     */
    private void runDeterministicChoice(final int frame, final int nodeIndex,
                                        @NotNull final Node.ChoiceNode choice) {
        switch (this.states[frame]) {
            case 0 -> {
                final int currentId = this.parser.current().id();
                final Program.ChoiceDispatch dispatch = Objects.requireNonNull(
                        this.program.dispatch(nodeIndex), "deterministic dispatch");
                int alternative = -1;
                for (int index = 0; index < dispatch.guards.length; index++) {
                    final Program.Guard guard = dispatch.guards[index];
                    if (guard.kindId == currentId && this.parser.currentTextEquals(guard.text)) {
                        alternative = dispatch.guardAlternatives[index];
                        break;
                    }
                }
                if (alternative < 0) {
                    alternative = dispatch.unguardedAlternative(currentId);
                }
                if (alternative < 0) {
                    this.complete(this.reportMissing(nodeIndex));
                } else {
                    this.states[frame] = 1;
                    this.push(this.program.indexOf(choice.alternatives[alternative]));
                }
            }
            case 1 -> this.complete(this.result);
            default -> throw this.invalidState(frame, choice);
        }
    }

    /**
     * Tries start-compatible alternatives with parser checkpoints.
     *
     * @param frame the active frame index
     * @param nodeIndex the choice node index
     * @param choice the speculative choice
     */
    private void runSpeculativeChoice(final int frame, final int nodeIndex,
                                      @NotNull final Node.ChoiceNode choice) {
        switch (this.states[frame]) {
            case 0 -> {
                final int[] candidates = this.candidates(choice);
                if (candidates.length == 0) {
                    this.complete(this.reportMissing(nodeIndex));
                } else if (candidates.length == 1) {
                    this.states[frame] = 4;
                    this.push(candidates[0]);
                } else {
                    this.firstSlots[frame] = candidates;
                    this.auxiliary[frame] = 0;
                    this.states[frame] = 1;
                }
            }
            case 1 -> {
                final int[] candidates = (int[]) this.firstSlots[frame];
                final int candidate = this.auxiliary[frame];
                if (candidate == candidates.length - 1) {
                    this.states[frame] = 4;
                    this.push(candidates[candidate]);
                } else {
                    final Checkpoint checkpoint = this.parser.checkpoint();
                    this.beginSpeculation();
                    this.secondSlots[frame] = new Attempt(checkpoint, this.parser.errorCount());
                    this.states[frame] = 2;
                    this.push(candidates[candidate]);
                }
            }
            case 2 -> {
                final Attempt attempt = (Attempt) this.secondSlots[frame];
                if (this.parser.errorCount() == attempt.errorCount) {
                    attempt.checkpoint.close();
                    this.endSpeculation();
                    this.complete(this.result);
                } else {
                    this.parser.rewind(attempt.checkpoint);
                    attempt.checkpoint.close();
                    this.endSpeculation();
                    this.secondSlots[frame] = null;
                    this.auxiliary[frame]++;
                    this.states[frame] = 1;
                }
            }
            case 4 -> this.complete(this.result);
            default -> throw this.invalidState(frame, choice);
        }
    }

    /**
     * Guards a recursive reference entry with its analyzed start predicate.
     *
     * @param frame the active frame index
     * @param nodeIndex the reference node index
     */
    private void runReference(final int frame, final int nodeIndex) {
        switch (this.states[frame]) {
            case 0 -> {
                if (!this.starts(nodeIndex)) {
                    this.complete(this.reportMissing(nodeIndex));
                } else {
                    this.states[frame] = 1;
                    this.push(this.program.referenceDefinition(nodeIndex));
                }
            }
            case 1 -> this.complete(this.result);
            default -> throw this.invalidState(frame, this.program.node(nodeIndex));
        }
    }

    /**
     * Produces an option fallback without entering a child that cannot start.
     *
     * @param frame the active frame index
     * @param option the option node
     */
    private void runOption(final int frame, @NotNull final Node.OptionNode option) {
        switch (this.states[frame]) {
            case 0 -> {
                final int child = this.program.indexOf(option.inner);
                if (!this.starts(child)) {
                    this.recordDescription(child);
                    this.complete(option.orElse ? option.fallback : null);
                } else {
                    this.states[frame] = 1;
                    this.push(child);
                }
            }
            case 1 -> this.complete(this.result);
            default -> throw this.invalidState(frame, option);
        }
    }

    /**
     * Drives zero-or-more or one-or-more repetition with progress checks.
     *
     * @param frame the active frame index
     * @param repeat the repetition node
     */
    private void runRepeat(final int frame, @NotNull final Node.RepeatNode repeat) {
        final int child = this.program.indexOf(repeat.element);
        switch (this.states[frame]) {
            case 0 -> {
                this.firstSlots[frame] = new ArrayList<>();
                if (repeat.atLeastOne) {
                    if (this.program.consultsRecovery(child)) {
                        this.openFollow(frame, this.program.recoveryKinds(child), false);
                    }
                    this.states[frame] = 1;
                    this.push(child);
                } else {
                    this.states[frame] = 3;
                }
            }
            case 1 -> {
                this.closeFollow(frame);
                this.collect(frame, this.result);
                this.states[frame] = 3;
            }
            case 2 -> {
                this.closeFollow(frame);
                this.parser.requireAdvanced(this.auxiliary[frame]);
                this.collect(frame, this.result);
                this.states[frame] = 3;
            }
            case 3 -> {
                if (this.starts(child)) {
                    this.auxiliary[frame] = this.parser.position();
                    if (this.program.consultsRecovery(child)) {
                        this.openFollow(frame, this.program.recoveryKinds(child), false);
                    }
                    this.states[frame] = 2;
                    this.push(child);
                } else if (this.atBoundary() || !this.followKnown()) {
                    this.recordDescription(child);
                    this.complete(this.finishList(frame));
                } else if (!this.skip(child)) {
                    this.complete(this.finishList(frame));
                }
            }
            default -> throw this.invalidState(frame, repeat);
        }
    }

    /**
     * Drives separated repetition with a committed element after every matched separator.
     *
     * @param frame the active frame index
     * @param separated the separated repetition node
     */
    private void runSeparated(final int frame, @NotNull final Node.SeparatedNode separated) {
        final int element = this.program.indexOf(separated.element);
        final int separator = this.program.indexOf(separated.separator);
        switch (this.states[frame]) {
            case 0 -> {
                this.firstSlots[frame] = new ArrayList<>();
                this.states[frame] = 5;
            }
            case 1 -> {
                this.closeFollow(frame);
                this.collect(frame, this.result);
                this.states[frame] = 2;
            }
            case 2 -> {
                if (this.starts(separator)) {
                    this.auxiliary[frame] = this.parser.position();
                    if (this.program.consultsRecovery(separator)) {
                        this.openFollow(frame, this.program.recoveryKinds(element), !separated.allowTrailing);
                    }
                    this.states[frame] = 3;
                    this.push(separator);
                } else if (this.atBoundary() || !this.followKnown()) {
                    this.recordDescription(separator);
                    this.complete(this.finishList(frame));
                } else if (this.starts(element)) {
                    this.recordDescription(separator);
                    this.parser.errorExpected();
                    this.secondSlots[frame] = ABSENT;
                    this.auxiliary[frame] = this.parser.position();
                    if (this.program.consultsRecovery(element)) {
                        this.openFollow(frame, this.program.recoveryKinds(separator), false);
                    }
                    this.states[frame] = 4;
                    this.push(element);
                } else if (!this.skip(separator)) {
                    this.complete(this.finishList(frame));
                }
            }
            case 3 -> {
                this.closeFollow(frame);
                if (this.result == ABSENT) {
                    this.secondSlots[frame] = ABSENT;
                }
                if (separated.allowTrailing) {
                    this.states[frame] = 6;
                } else {
                    if (this.program.consultsRecovery(element)) {
                        this.openFollow(frame, this.program.recoveryKinds(separator), false);
                    }
                    this.states[frame] = 4;
                    this.push(element);
                }
            }
            case 4 -> {
                this.closeFollow(frame);
                this.collect(frame, this.result);
                this.parser.requireAdvanced(this.auxiliary[frame]);
                this.states[frame] = 2;
            }
            case 5 -> {
                if (this.starts(element)) {
                    if (this.program.consultsRecovery(element)) {
                        this.openFollow(frame, this.program.recoveryKinds(separator), false);
                    }
                    this.states[frame] = 1;
                    this.push(element);
                } else if (this.atBoundary() || !this.followKnown()) {
                    this.recordDescription(element);
                    this.complete(List.of());
                } else if (!this.skip(element)) {
                    this.complete(List.of());
                }
            }
            case 6 -> {
                if (this.starts(element)) {
                    if (this.program.consultsRecovery(element)) {
                        this.openFollow(frame, this.program.recoveryKinds(separator), false);
                    }
                    this.states[frame] = 4;
                    this.push(element);
                } else if (this.atBoundary() || !this.followKnown()) {
                    this.recordDescription(element);
                    this.complete(this.finishList(frame));
                } else if (!this.skip(element)) {
                    this.complete(this.finishList(frame));
                }
            }
            default -> throw this.invalidState(frame, separated);
        }
    }

    /**
     * Runs a delimited group under one parser nesting level with closer-directed recovery.
     *
     * @param frame the active frame index
     * @param between the delimited-group node
     */
    private void runBetween(final int frame, @NotNull final Node.BetweenNode between) {
        final int open = this.program.indexOf(between.open);
        final int inner = this.program.indexOf(between.inner);
        final int close = this.program.indexOf(between.close);
        switch (this.states[frame]) {
            case 0 -> {
                final NestingScope nesting = this.parser.nest();
                if (nesting.overflowed()) {
                    nesting.close();
                    this.complete(ABSENT);
                    return;
                }
                this.firstSlots[frame] = nesting;
                this.auxiliary[frame] = 0;
                if (this.program.consultsRecovery(open)) {
                    KindSet follow = this.program.recoveryKinds(inner);
                    if (this.program.nullable(inner)) {
                        follow = follow.union(this.program.recoveryKinds(close));
                    }
                    this.openFollow(frame, follow, true);
                }
                this.states[frame] = 1;
                this.push(open);
            }
            case 1 -> {
                this.closeFollow(frame);
                if (this.result == ABSENT) {
                    this.auxiliary[frame] |= 1;
                }
                if (this.result == ABSENT && this.hasRepeatedRecoveryErrors()
                        && !this.starts(inner) && !this.starts(close)) {
                    ((NestingScope) this.firstSlots[frame]).close();
                    this.complete(ABSENT);
                    return;
                }
                this.openFollow(frame, this.program.recoveryKinds(close), true);
                this.states[frame] = 2;
                this.push(inner);
            }
            case 2 -> {
                this.secondSlots[frame] = this.result;
                if (!this.starts(close) && this.program.guards(close).length == 0
                        && !this.parser.atEof() && !this.parser.atRecovery()) {
                    this.recordDescription(close);
                    this.parser.errorExpected();
                    this.parser.skipToRecovery(BETWEEN_MESSAGE);
                }
                this.closeFollow(frame);
                this.states[frame] = 3;
                this.push(close);
            }
            case 3 -> {
                if (this.result == ABSENT) {
                    this.auxiliary[frame] |= 1;
                }
                ((NestingScope) this.firstSlots[frame]).close();
                final Object innerValue = this.secondSlots[frame];
                this.complete(this.auxiliary[frame] != 0 || innerValue == ABSENT ? ABSENT : innerValue);
            }
            default -> throw this.invalidState(frame, between);
        }
    }

    /**
     * Opens one frame-owned recovery scope when the supplied set is non-empty.
     *
     * @param frame the owning frame
     * @param kinds recovery-token kinds
     * @param closed whether the scope establishes a complete known follow
     * @throws IllegalStateException if the frame already owns an open scope
     */
    private void openFollow(final int frame, @NotNull final KindSet kinds, final boolean closed) {
        if (kinds.isEmpty()) {
            return;
        }
        if (this.recoveryScopes[frame] != null) {
            throw new IllegalStateException("executor frame already owns a recovery scope");
        }
        this.recoveryScopes[frame] = this.parser.recoverAt(kinds);
        this.closedFollows[frame] = closed;
        if (closed) {
            this.closedFollowDepth++;
        }
    }

    /**
     * Closes and clears one frame-owned recovery scope when present.
     *
     * @param frame the owning frame
     */
    private void closeFollow(final int frame) {
        final RecoveryScope scope = this.recoveryScopes[frame];
        if (scope == null) {
            return;
        }
        scope.close();
        if (this.closedFollows[frame]) {
            this.closedFollowDepth--;
        }
        this.recoveryScopes[frame] = null;
        this.closedFollows[frame] = false;
    }

    /**
     * Reports whether an enclosing construct or complete-input root supplies the loop's full follow.
     *
     * @return {@code true} when loop skipping cannot consume caller-owned trailing input
     */
    private boolean followKnown() {
        return this.closedFollowDepth > 0 || this.rootFollowIsEof;
    }

    /**
     * Reports whether the current token is a recovery boundary that a loop must not consume.
     *
     * @return {@code true} at EOF, an active recovery kind or any closing bracket
     */
    private boolean atBoundary() {
        return this.parser.atEof() || this.parser.atRecovery()
                || this.parser.vocabulary().isCloseBracket(this.parser.current().id());
    }

    /**
     * Reports an expected loop construct and attempts to wrap one unexpected token.
     *
     * @param probedNode the element or separator whose description was probed
     * @return {@code true} when one token was consumed, otherwise {@code false}
     */
    private boolean skip(final int probedNode) {
        this.recordDescription(probedNode);
        this.parser.errorExpected();
        return this.parser.recover(LIST_MESSAGE);
    }

    /**
     * Computes speculative candidates in caller order using non-recording start predicates.
     *
     * @param choice the speculative choice
     * @return candidate node indices in caller order
     */
    @NotNull
    private int[] candidates(@NotNull final Node.ChoiceNode choice) {
        final int[] scratch = new int[choice.alternatives.length];
        int count = 0;
        for (final Node alternative : choice.alternatives) {
            final int child = this.program.indexOf(alternative);
            if (this.starts(child)) {
                scratch[count++] = child;
            }
        }
        return Arrays.copyOf(scratch, count);
    }

    /**
     * Tests a node's analyzed unguarded kinds and contextual guards without recording expectations.
     *
     * @param nodeIndex the node index
     * @return {@code true} when the current token can start the node
     */
    private boolean starts(final int nodeIndex) {
        final int currentId = this.parser.current().id();
        if (this.program.firstKinds(nodeIndex).containsId(currentId)) {
            return true;
        }
        for (final Program.Guard guard : this.program.guards(nodeIndex)) {
            if (guard.kindId == currentId && this.parser.currentTextEquals(guard.text)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Records one node's precomputed expected kinds and labels.
     *
     * @param nodeIndex the node index
     */
    private void recordDescription(final int nodeIndex) {
        final Program.Expected expected = this.program.expected(nodeIndex);
        if (!expected.kinds.isEmpty()) {
            this.parser.atAny(expected.kinds);
        }
        for (final String label : expected.labels) {
            this.parser.expected(label);
        }
    }

    /**
     * Records a missing construct and returns the absent sentinel for expression use.
     *
     * @param nodeIndex the missing node index
     * @return the absent sentinel
     */
    @NotNull
    private Object reportMissing(final int nodeIndex) {
        this.recordDescription(nodeIndex);
        this.parser.errorExpected();
        return ABSENT;
    }

    /**
     * Adds a present list value or remembers that an element was absent.
     *
     * @param frame the active repetition frame
     * @param value the child result
     */
    @SuppressWarnings("unchecked")
    private void collect(final int frame, @Nullable final Object value) {
        if (value == ABSENT) {
            this.secondSlots[frame] = ABSENT;
        } else {
            ((List<Object>) this.firstSlots[frame]).add(value);
        }
    }

    /**
     * Freezes a repetition list or propagates an absent element.
     *
     * @param frame the active repetition frame
     * @return the absent sentinel or an unmodifiable list preserving null elements
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private Object finishList(final int frame) {
        if (this.secondSlots[frame] == ABSENT) {
            return ABSENT;
        }
        final List<Object> values = (List<Object>) this.firstSlots[frame];
        if (values.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    /**
     * Pushes a zero-state frame, growing all parallel arrays together when needed.
     *
     * @param nodeIndex the node index to execute
     */
    private void push(final int nodeIndex) {
        if (this.depth == this.nodes.length) {
            final int capacity = this.nodes.length * 2;
            this.nodes = Arrays.copyOf(this.nodes, capacity);
            this.states = Arrays.copyOf(this.states, capacity);
            this.auxiliary = Arrays.copyOf(this.auxiliary, capacity);
            this.firstSlots = Arrays.copyOf(this.firstSlots, capacity);
            this.secondSlots = Arrays.copyOf(this.secondSlots, capacity);
            this.recoveryScopes = Arrays.copyOf(this.recoveryScopes, capacity);
            this.closedFollows = Arrays.copyOf(this.closedFollows, capacity);
        }
        this.nodes[this.depth] = nodeIndex;
        this.states[this.depth] = 0;
        this.auxiliary[this.depth] = 0;
        this.firstSlots[this.depth] = null;
        this.secondSlots[this.depth] = null;
        this.recoveryScopes[this.depth] = null;
        this.closedFollows[this.depth] = false;
        this.depth++;
    }

    /**
     * Pops the active frame and writes its value to the result register.
     *
     * @param value the completed value, absent sentinel or present null
     */
    private void complete(@Nullable final Object value) {
        final int frame = this.depth - 1;
        this.closeFollow(frame);
        this.depth--;
        this.firstSlots[frame] = null;
        this.secondSlots[frame] = null;
        this.recoveryScopes[frame] = null;
        this.closedFollows[frame] = false;
        this.result = value;
    }

    /**
     * Tracks errors emitted without moving the parser cursor for bounded resilient sequence recovery.
     *
     * @param positionBefore the parser position before one machine step
     * @param errorsBefore the parser error count before one machine step
     */
    private void observeErrors(final int positionBefore, final int errorsBefore) {
        final int position = this.parser.position();
        final int errors = this.parser.errorCount();
        if (position != positionBefore || errors < errorsBefore) {
            this.recoveryErrorPosition = -1;
            this.recoveryErrorCount = 0;
            return;
        }
        if (errors == errorsBefore) {
            return;
        }
        if (this.recoveryErrorPosition != position) {
            this.recoveryErrorPosition = position;
            this.recoveryErrorCount = errors - errorsBefore;
        } else {
            this.recoveryErrorCount += errors - errorsBefore;
        }
    }

    /**
     * Reports whether a non-starting sequence child would exceed the parser's repeated-error bound.
     *
     * @return {@code true} when resilient recovery must propagate absence instead
     */
    private boolean hasRepeatedRecoveryErrors() {
        return this.recoveryErrorPosition == this.parser.position()
                && this.recoveryErrorCount >= this.parser.options().repeatedErrorThreshold();
    }

    /**
     * Starts a speculative candidate and enables fuel-equivalent charging after it opens a nested candidate.
     *
     * <p>A candidate that later commits is allowed to consume arbitrarily many tokens with the parser's ordinary fuel
     * reset. Work below a nested checkpoint can be replayed by an outer rewind, so every outer candidate shares one
     * budget for that work until its checkpoint closes.
     */
    private void beginSpeculation() {
        this.speculativeDepth++;
        if (this.speculativeDepth == 2 && this.speculativeStepsRemaining == 0) {
            this.speculativeStepsRemaining = this.parser.options().fuel();
        }
    }

    /**
     * Finishes one speculative candidate and clears its nested-work budget when the outer checkpoint closes.
     */
    private void endSpeculation() {
        this.speculativeDepth--;
        if (this.speculativeDepth == 0) {
            this.speculativeStepsRemaining = 0;
        }
    }

    /**
     * Charges work that can be replayed by a nested checkpoint against the parser's configured fuel limit.
     *
     * <p>Top-level candidates are deliberately excluded: their successful token consumption must retain the same fuel
     * behavior as hand-written parsing. A nested candidate remains inside an outer branch that can still be rewound.
     *
     * @throws IllegalStateException if the parser fails to exhaust after its configured fuel count of reads
     */
    private void chargeNestedSpeculativeWork() {
        if (this.speculativeDepth < 2 || --this.speculativeStepsRemaining != 0) {
            return;
        }
        final int fuel = this.parser.options().fuel();
        for (int index = 0; index < fuel; index++) {
            this.parser.current();
        }
        throw new IllegalStateException("parser fuel did not exhaust");
    }

    /**
     * Checks cancellation at a fixed machine-step interval.
     */
    private void pollCancellation() {
        this.cancellationCountdown--;
        if (this.cancellationCountdown == 0) {
            this.parser.options().cancellation().checkCancelled();
            this.cancellationCountdown = CANCELLATION_INTERVAL;
        }
    }

    /**
     * Creates an actionable exception for an impossible frame state.
     *
     * @param frame the frame index
     * @param node the active node
     * @return the internal invariant failure
     */
    @NotNull
    private IllegalStateException invalidState(final int frame, @NotNull final Node node) {
        return new IllegalStateException("invalid executor state " + this.states[frame] + " for " + node);
    }

    /**
     * Retains one speculative checkpoint and its pre-branch error count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Attempt {

        /**
         * Parser checkpoint wrapping the branch.
         */
        @NotNull
        private final Checkpoint checkpoint;

        /**
         * Syntax-error count before entering the branch.
         */
        private final int errorCount;

        /**
         * Creates speculative branch state.
         *
         * @param checkpoint the open checkpoint
         * @param errorCount the error count before the branch
         */
        private Attempt(@NotNull final Checkpoint checkpoint, final int errorCount) {
            this.checkpoint = checkpoint;
            this.errorCount = errorCount;
        }
    }
}

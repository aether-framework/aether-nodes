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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import de.splatgames.aether.nodes.preprocess.pattern.MatchResult;
import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import de.splatgames.aether.nodes.preprocess.pattern.RepeatKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Executes a compiled matcher with ordered NFA thread sets and shared immutable binding-event tails.
 *
 * <p>All walks are iterative. Fragment threads compete only when their fragment actually matches; a surviving literal
 * path competes as one option. The per-position state budget bounds ambiguous epsilon closure independently of input
 * length, while a separate counter polls cancellation after each 1,024 thread operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Matcher {

    /**
     * Marks a binding capture event.
     */
    static final int EVENT_BIND = 1;

    /**
     * Marks entry into one repetition.
     */
    static final int EVENT_SEQUENCE_START = 2;

    /**
     * Marks advancement to the next iteration.
     */
    static final int EVENT_SEQUENCE_NEXT = 3;

    /**
     * Marks exit from one repetition.
     */
    static final int EVENT_SEQUENCE_END = 4;

    /**
     * Prevents instantiation.
     */
    private Matcher() {
    }

    /**
     * Matches one compiled rule against an already indexed balanced range.
     *
     * @param compiled the compiled rule
     * @param rule the zero-based rule index
     * @param tree the indexed input range
     * @param limit the maximum thread states created at one input position
     * @param cancellation the cancellation token
     * @return a matched, failed, ambiguous, or state-limit result for this rule
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws IllegalStateException if a fragment returns an invalid index
     */
    @NotNull
    public static MatchResult match(@NotNull final CompiledRule compiled,
            final int rule,
            @NotNull final TreeIndex tree,
            final int limit,
            @NotNull final Cancellation cancellation) {
        cancellation.checkCancelled();
        final TokenInput tokens = tree.tokens();
        final OperationCounter operations = new OperationCounter(cancellation);
        List<ThreadState> current = List.of(new ThreadState(0, null, null));
        int position = tree.nextSignificant(tree.from());
        while (true) {
            final Closure closure = close(compiled, tree, current, position, limit, operations);
            if (closure.tooMany) {
                return new MatchResult.TooManyStates(rule, position, limit);
            }

            final List<FragmentMatch> fragmentMatches = new ArrayList<>();
            if (position != tree.to()) {
                for (final ThreadState waiting : closure.waiting) {
                    cancellation.checkCancelled();
                    final CompiledRule.Instruction instruction = compiled.instruction(waiting.location);
                    final MatcherNode.Bind bind = instruction.payload(MatcherNode.Bind.class);
                    final Fragment fragment = bind.fragment();
                    final int groupBoundary = tree.groupEnd(position);
                    final int boundary = waiting.closers == null
                            ? groupBoundary
                            : Math.min(groupBoundary, waiting.closers.position);
                    if (position >= boundary) {
                        continue;
                    }
                    final int matched = fragment.match(tokens, position, boundary, cancellation);
                    if (matched < Fragment.NO_MATCH
                            || matched > boundary
                            || matched > tree.to()
                            || matched > Fragment.NO_MATCH && matched < position) {
                        throw new IllegalStateException(
                                "fragment " + fragment.name() + " returned " + matched
                                        + " outside [" + position + ", " + boundary + "]");
                    }
                    if (matched != Fragment.NO_MATCH
                            && matched != position
                            && tree.isTreeBoundary(position, matched)) {
                        fragmentMatches.add(new FragmentMatch(waiting, instruction, matched));
                    }
                }
            }

            final int competing = fragmentMatches.size()
                    + (closure.next.isEmpty() ? 0 : 1)
                    + (closure.completed.isEmpty() ? 0 : 1);
            if (competing > 1) {
                final List<String> options = new ArrayList<>();
                for (final FragmentMatch match : fragmentMatches) {
                    final MatcherNode.Bind bind = match.instruction.payload(MatcherNode.Bind.class);
                    options.add("$" + bind.name() + ':' + bind.fragment().name());
                }
                if (!closure.next.isEmpty()) {
                    options.add("token `" + tokens.text(position) + "`");
                }
                if (!closure.completed.isEmpty()) {
                    options.add("end of macro input");
                }
                return new MatchResult.Ambiguous(rule, position, options);
            }

            if (fragmentMatches.size() == 1) {
                final FragmentMatch match = fragmentMatches.getFirst();
                final Event event = new Event(
                        EVENT_BIND,
                        match.instruction.first(),
                        position,
                        match.end,
                        match.thread.events);
                current = List.of(new ThreadState(match.thread.location + 1, event, match.thread.closers));
                position = tree.nextSignificant(match.end);
                continue;
            }

            if (position == tree.to()) {
                if (closure.completed.size() == 1) {
                    final ThreadState winner = closure.completed.getFirst();
                    return new MatchResult.Matched(
                            rule,
                            MatchBindings.from(compiled, winner.events, tokens));
                }
                if (closure.completed.size() > 1) {
                    return new MatchResult.Ambiguous(rule, position, List.of("end of macro input"));
                }
                return new MatchResult.NoMatch(List.of(
                        new MatchResult.RuleFailure(rule, position, closure.expected())));
            }
            if (closure.next.isEmpty()) {
                return new MatchResult.NoMatch(List.of(
                        new MatchResult.RuleFailure(rule, position, closure.expected())));
            }
            current = List.copyOf(closure.next);
            position = tree.nextSignificant(position + 1);
        }
    }

    /**
     * Computes epsilon closure and all one-token transitions at one raw input position.
     *
     * @param compiled the flat program
     * @param tree the indexed input
     * @param initial the ordered incoming thread set
     * @param position the current significant token or range end
     * @param limit the per-position state limit
     * @param operations the cancellation polling counter
     * @return closure outputs and expected-item descriptions
     */
    @NotNull
    private static Closure close(@NotNull final CompiledRule compiled,
            @NotNull final TreeIndex tree,
            @NotNull final List<ThreadState> initial,
            final int position,
            final int limit,
            @NotNull final OperationCounter operations) {
        final Closure result = new Closure();
        final ArrayDeque<ThreadState> pending = new ArrayDeque<>();
        final PositionBudget budget = new PositionBudget(limit, operations);
        for (int index = initial.size() - 1; index >= 0; index--) {
            if (!push(pending, initial.get(index), budget)) {
                result.tooMany = true;
                return result;
            }
        }
        final TokenInput tokens = tree.tokens();
        while (!pending.isEmpty()) {
            final ThreadState thread = pending.pop();
            final CompiledRule.Instruction instruction = compiled.instruction(thread.location);
            final int opcode = instruction.opcode();
            if (opcode == CompiledRule.TOKEN) {
                final MatcherNode.Exact exact = instruction.payload(MatcherNode.Exact.class);
                result.expect(thread.location, exactDescription(exact));
                final ThreadState advanced = new ThreadState(
                        thread.location + 1, thread.events, thread.closers);
                if (position != tree.to() && matches(exact, tokens, position)
                        && !add(result.next, advanced, budget)) {
                    result.tooMany = true;
                    return result;
                }
            } else if (opcode == CompiledRule.OPEN) {
                final BracketPair required = (BracketPair) instruction.rawPayload();
                result.expect(thread.location, required == null ? "a delimiter" : required.open().name());
                if (position != tree.to() && tokens.vocabulary().isOpenBracket(tokens.kindId(position))) {
                    final SyntaxKind opener = tokens.kind(position);
                    if (required == null || required.open() == opener) {
                        final int partner = tree.partner(position);
                        if (partner >= 0) {
                            final SyntaxKind closer = tokens.vocabulary().closerOf(opener);
                            final CloseFrame frame = new CloseFrame(partner, closer, thread.closers);
                            if (!add(result.next,
                                    new ThreadState(thread.location + 1, thread.events, frame), budget)) {
                                result.tooMany = true;
                                return result;
                            }
                        }
                    }
                }
            } else if (opcode == CompiledRule.CLOSE) {
                final String expected = thread.closers == null
                        ? "a closing delimiter"
                        : thread.closers.kind.name();
                result.expect(thread.location, expected);
                if (position != tree.to()
                        && thread.closers != null
                        && thread.closers.position == position
                        && tokens.kind(position) == thread.closers.kind
                        && !add(result.next,
                                new ThreadState(thread.location + 1, thread.events, thread.closers.previous), budget)) {
                    result.tooMany = true;
                    return result;
                }
            } else if (opcode == CompiledRule.BIND) {
                final MatcherNode.Bind bind = instruction.payload(MatcherNode.Bind.class);
                result.expect(thread.location, "$" + bind.name() + ':' + bind.fragment().name());
                result.waiting.add(thread);
            } else if (opcode == CompiledRule.SEQUENCE) {
                final RepeatKind kind = instruction.payload(RepeatKind.class);
                final Event start = new Event(
                        EVENT_SEQUENCE_START,
                        instruction.sequence(),
                        0,
                        0,
                        thread.events);
                if (kind != RepeatKind.ONE_OR_MORE
                        && !push(pending,
                                new ThreadState(instruction.second(), thread.events, thread.closers), budget)) {
                    result.tooMany = true;
                    return result;
                }
                if (!push(pending,
                        new ThreadState(thread.location + 1, start, thread.closers), budget)) {
                    result.tooMany = true;
                    return result;
                }
            } else if (opcode == CompiledRule.REPEAT_END) {
                final MatcherNode.Repeat repeat = instruction.payload(MatcherNode.Repeat.class);
                if (repeat.kind() != RepeatKind.ZERO_OR_ONE) {
                    final Event next = new Event(
                            EVENT_SEQUENCE_NEXT,
                            instruction.sequence(),
                            0,
                            0,
                            thread.events);
                    if (repeat.separator() == null) {
                        if (!push(pending,
                                new ThreadState(instruction.first(), next, thread.closers), budget)) {
                            result.tooMany = true;
                            return result;
                        }
                    } else {
                        result.expect(thread.location, exactDescription(repeat.separator()));
                        if (position != tree.to() && matches(repeat.separator(), tokens, position)
                                && !add(result.next,
                                        new ThreadState(instruction.first(), next, thread.closers), budget)) {
                            result.tooMany = true;
                            return result;
                        }
                    }
                }
                final Event end = new Event(
                        EVENT_SEQUENCE_END,
                        instruction.sequence(),
                        0,
                        0,
                        thread.events);
                if (!push(pending,
                        new ThreadState(instruction.second(), end, thread.closers), budget)) {
                    result.tooMany = true;
                    return result;
                }
            } else {
                result.expect(thread.location, "end of macro input");
                if (position == tree.to()) {
                    result.completed.add(thread);
                }
            }
        }
        return result;
    }

    /**
     * Tests an exact matcher against one significant input token.
     *
     * @param exact the exact matcher
     * @param tokens the input
     * @param position the significant token index
     * @return {@code true} when kind identity and optional spelling match
     */
    private static boolean matches(@NotNull final MatcherNode.Exact exact,
            @NotNull final TokenInput tokens,
            final int position) {
        return tokens.kind(position) == exact.kind()
                && (exact.text() == null || tokens.text(position).equals(exact.text()));
    }

    /**
     * Returns deterministic expectation text for an exact matcher.
     *
     * @param exact the exact matcher
     * @return a quoted spelling or kind name
     */
    @NotNull
    private static String exactDescription(@NotNull final MatcherNode.Exact exact) {
        return exact.text() == null ? exact.kind().name() : '`' + exact.text() + '`';
    }

    /**
     * Pushes a newly created epsilon thread while charging state and cancellation budgets.
     *
     * @param pending the epsilon work stack
     * @param thread the new thread
     * @param budget the per-position budget
     * @return {@code true} when the state fits
     */
    private static boolean push(@NotNull final ArrayDeque<ThreadState> pending,
            @NotNull final ThreadState thread,
            @NotNull final PositionBudget budget) {
        if (!budget.charge()) {
            return false;
        }
        pending.push(thread);
        return true;
    }

    /**
     * Appends a newly created consuming thread while charging state and cancellation budgets.
     *
     * @param target the ordered next-position set
     * @param thread the new thread
     * @param budget the per-position budget
     * @return {@code true} when the state fits
     */
    private static boolean add(@NotNull final List<ThreadState> target,
            @NotNull final ThreadState thread,
            @NotNull final PositionBudget budget) {
        if (!budget.charge()) {
            return false;
        }
        target.add(thread);
        return true;
    }

    /**
     * Stores all ordered outputs from one position's closure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Closure {

        /**
         * Stores token-consuming survivor threads.
         */
        @NotNull
        private final List<ThreadState> next = new ArrayList<>();

        /**
         * Stores fragment-waiting threads.
         */
        @NotNull
        private final List<ThreadState> waiting = new ArrayList<>();

        /**
         * Stores accepting threads.
         */
        @NotNull
        private final List<ThreadState> completed = new ArrayList<>();

        /**
         * Stores expectation descriptions by instruction location and creation order.
         */
        @NotNull
        private final Map<Integer, LinkedHashSet<String>> expectations = new TreeMap<>();

        /**
         * Records whether the per-position state bound was exceeded.
         */
        private boolean tooMany;

        /**
         * Adds one distinct expectation at an instruction location.
         *
         * @param location the instruction location
         * @param description the expected item
         */
        private void expect(final int location, @NotNull final String description) {
            this.expectations.computeIfAbsent(location, _ -> new LinkedHashSet<>()).add(description);
        }

        /**
         * Formats at most five distinct expectations in instruction order.
         *
         * @return a non-empty deterministic expectation string
         */
        @NotNull
        private String expected() {
            final LinkedHashSet<String> distinct = new LinkedHashSet<>();
            boolean truncated = false;
            for (final LinkedHashSet<String> atLocation : this.expectations.values()) {
                for (final String description : atLocation) {
                    if (distinct.contains(description)) {
                        continue;
                    }
                    if (distinct.size() == 5) {
                        truncated = true;
                        break;
                    }
                    distinct.add(description);
                }
                if (truncated) {
                    break;
                }
            }
            if (distinct.isEmpty()) {
                return "end of macro input";
            }
            final String joined = String.join(", ", distinct);
            return truncated ? joined + ", ..." : joined;
        }
    }

    /**
     * Stores one immutable NFA thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThreadState {

        /**
         * Stores the next instruction location.
         */
        private final int location;

        /**
         * Stores the reverse chronological binding-event tail.
         */
        @Nullable
        private final Event events;

        /**
         * Stores the immutable expected-closer stack.
         */
        @Nullable
        private final CloseFrame closers;

        /**
         * Creates one thread.
         *
         * @param location the next instruction location
         * @param events the binding-event tail
         * @param closers the expected-closer stack
         */
        private ThreadState(final int location,
                @Nullable final Event events,
                @Nullable final CloseFrame closers) {
            this.location = location;
            this.events = events;
            this.closers = closers;
        }
    }

    /**
     * Stores one immutable expected closing delimiter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CloseFrame {

        /**
         * Stores the exact partner input index.
         */
        private final int position;

        /**
         * Stores the expected closing kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Stores the previous expected closer.
         */
        @Nullable
        private final CloseFrame previous;

        /**
         * Pushes one expected closer.
         *
         * @param position the matching closer input index
         * @param kind the matching closer kind
         * @param previous the previous stack frame
         */
        private CloseFrame(final int position,
                @NotNull final SyntaxKind kind,
                @Nullable final CloseFrame previous) {
            this.position = position;
            this.kind = kind;
            this.previous = previous;
        }
    }

    /**
     * Stores one immutable capture or repetition event shared between forked threads.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Event {

        /**
         * Stores the event kind.
         */
        private final int kind;

        /**
         * Stores a binder id or sequence id.
         */
        private final int id;

        /**
         * Stores a captured raw start index.
         */
        private final int start;

        /**
         * Stores a captured raw exclusive end index.
         */
        private final int end;

        /**
         * Stores the preceding event.
         */
        @Nullable
        private final Event previous;

        /**
         * Appends one immutable event.
         *
         * @param kind the event kind
         * @param id the binder or sequence id
         * @param start the capture start
         * @param end the capture end
         * @param previous the prior event tail
         */
        private Event(final int kind,
                final int id,
                final int start,
                final int end,
                @Nullable final Event previous) {
            this.kind = kind;
            this.id = id;
            this.start = start;
            this.end = end;
            this.previous = previous;
        }

        /**
         * Returns the event kind.
         *
         * @return one of the enclosing event constants
         */
        int kind() {
            return this.kind;
        }

        /**
         * Returns the binder or sequence id.
         *
         * @return the id
         */
        int id() {
            return this.id;
        }

        /**
         * Returns the capture start.
         *
         * @return the raw inclusive input index
         */
        int start() {
            return this.start;
        }

        /**
         * Returns the capture end.
         *
         * @return the raw exclusive input index
         */
        int end() {
            return this.end;
        }

        /**
         * Returns the preceding event.
         *
         * @return the previous event, or {@code null}
         */
        @Nullable
        Event previous() {
            return this.previous;
        }
    }

    /**
     * Couples one waiting thread, binding instruction, and successful fragment end.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FragmentMatch {

        /**
         * Stores the matching waiting thread.
         */
        @NotNull
        private final ThreadState thread;

        /**
         * Stores the binding instruction.
         */
        @NotNull
        private final CompiledRule.Instruction instruction;

        /**
         * Stores the raw exclusive fragment end.
         */
        private final int end;

        /**
         * Creates one successful fragment candidate.
         *
         * @param thread the waiting thread
         * @param instruction the binding instruction
         * @param end the raw exclusive fragment end
         */
        private FragmentMatch(@NotNull final ThreadState thread,
                @NotNull final CompiledRule.Instruction instruction,
                final int end) {
            this.thread = thread;
            this.instruction = instruction;
            this.end = end;
        }
    }

    /**
     * Counts created states at one input position and polls cancellation globally.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PositionBudget {

        /**
         * Stores the inclusive configured state limit.
         */
        private final int limit;

        /**
         * Stores the cross-position operation counter.
         */
        @NotNull
        private final OperationCounter operations;

        /**
         * Stores states created at this position.
         */
        private int states;

        /**
         * Starts one position budget.
         *
         * @param limit the inclusive state limit
         * @param operations the global cancellation counter
         */
        private PositionBudget(final int limit, @NotNull final OperationCounter operations) {
            this.limit = limit;
            this.operations = operations;
        }

        /**
         * Charges one created thread.
         *
         * @return {@code true} while the inclusive limit is not exceeded
         * @throws de.splatgames.aether.nodes.control.CancelledException
         *         if cancellation is requested at a polling boundary
         */
        private boolean charge() {
            this.operations.charge();
            this.states++;
            return this.states <= this.limit;
        }
    }

    /**
     * Polls cancellation after each 1,024 matcher thread operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OperationCounter {

        /**
         * Stores the cancellation token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Stores operations modulo the polling interval.
         */
        private int operations;

        /**
         * Creates a counter for one rule match.
         *
         * @param cancellation the cancellation token
         */
        private OperationCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Charges one thread operation and polls at the interval boundary.
         *
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
         */
        private void charge() {
            this.operations++;
            if ((this.operations & 1_023) == 0) {
                this.cancellation.checkCancelled();
            }
        }
    }
}

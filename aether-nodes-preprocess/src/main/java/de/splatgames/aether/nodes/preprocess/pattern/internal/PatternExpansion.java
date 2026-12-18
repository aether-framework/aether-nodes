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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.pattern.Bindings;
import de.splatgames.aether.nodes.preprocess.pattern.MacroRule;
import de.splatgames.aether.nodes.preprocess.pattern.MatchResult;
import de.splatgames.aether.nodes.preprocess.pattern.PatternMacro;
import de.splatgames.aether.nodes.preprocess.pattern.TranscriberNode;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.MacroInvocation;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenEmitter;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.preprocess.token.internal.CallbackEmitter;
import de.splatgames.aether.nodes.preprocess.token.internal.EngineMacro;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Adapts one immutable pattern macro to procedural token-engine callbacks and engine-only expansion semantics.
 *
 * <p>Repetition driver names are precomputed per output repetition. Each callback allocates independent iterative
 * transcription frames and uses the engine's callback emitter for provenance, cancellation, and output limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PatternExpansion implements ProceduralMacro, EngineMacro {

    /**
     * Marks a sequence task.
     */
    private static final int TASK_SEQUENCE = 1;

    /**
     * Marks one generated definition-copy task.
     */
    private static final int TASK_COPY = 2;

    /**
     * Marks a lazy output-repetition controller.
     */
    private static final int TASK_REPEAT = 3;

    /**
     * Stores the immutable macro.
     */
    @NotNull
    private final PatternMacro macro;

    /**
     * Stores variable names in pre-order for each repetition node.
     */
    @NotNull
    private final IdentityHashMap<TranscriberNode.RepeatOut, List<String>> repetitionVariables =
            new IdentityHashMap<>();

    /**
     * Creates one stable adapter and precomputes repetition driver walks.
     *
     * @param macro the immutable pattern macro
     * @throws NullPointerException if {@code macro} is {@code null}
     */
    public PatternExpansion(@NotNull final PatternMacro macro) {
        this.macro = Objects.requireNonNull(macro, "macro");
        for (final MacroRule rule : macro.rules()) {
            this.indexRepetitions(rule.transcriber());
        }
    }

    /**
     * Returns the macro's lookup name.
     *
     * @return the exact non-empty name
     */
    @NotNull
    @Override
    public String name() {
        return this.macro.name();
    }

    /**
     * Returns the macro's supported invocation shape.
     *
     * @return object-like or delimited
     */
    @NotNull
    @Override
    public InvocationShape shape() {
        return this.macro.shape();
    }

    /**
     * Returns the macro's optional invocation introducer.
     *
     * @return the introducer kind, or {@code null}
     */
    @Nullable
    @Override
    public SyntaxKind introducer() {
        return this.macro.introducer();
    }

    /**
     * Returns optional definition provenance.
     *
     * @return the definition span, or {@code null}
     */
    @Nullable
    @Override
    public Span definition() {
        return this.macro.definition();
    }

    /**
     * Returns requested expansion hygiene.
     *
     * @return the macro's configured mode
     */
    @NotNull
    @Override
    public HygieneMode hygiene() {
        return this.macro.hygiene();
    }

    /**
     * Selects pattern-macro provenance for full and reduced detail.
     *
     * @return {@link ExpansionKind#PATTERN_MACRO}
     */
    @NotNull
    @Override
    public ExpansionKind expansionKind() {
        return ExpansionKind.PATTERN_MACRO;
    }

    /**
     * Permits emitted recursive calls to be rescanned.
     *
     * @return {@code false}
     */
    @Override
    public boolean hidesOwnName() {
        return false;
    }

    /**
     * Matches and transcribes one callback-scoped invocation.
     *
     * @param invocation the collected invocation
     * @param out the engine callback emitter
     * @return expanded or already-reported failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code out} is not the token engine's callback emitter
     */
    @NotNull
    @Override
    public MacroResult expand(@NotNull final MacroInvocation invocation,
            @NotNull final TokenEmitter out) {
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(out, "out");
        if (!(out instanceof CallbackEmitter emitter)) {
            throw new IllegalArgumentException("pattern macro requires the token engine callback emitter");
        }
        final TokenInput input;
        final int from;
        final int to;
        if (this.macro.shape() == InvocationShape.OBJECT_LIKE) {
            input = new WindowInput(invocation.context().vocabulary(), invocation.nameSpan());
            from = 0;
            to = 0;
        } else {
            final TokenSlice argument = invocation.argument(0);
            input = argument.tokens();
            from = argument.from();
            to = argument.to();
        }
        final MatchResult matched = this.macro.match(
                input, from, to, invocation.context().cancellation());
        if (matched instanceof MatchResult.NoMatch noMatch) {
            return new MacroResult.Failed(this.reportNoMatch(invocation, input, noMatch));
        }
        if (matched instanceof MatchResult.Ambiguous ambiguous) {
            return new MacroResult.Failed(this.reportAmbiguity(invocation, input, ambiguous));
        }
        if (matched instanceof MatchResult.TooManyStates tooMany) {
            final ErrorReported proof = invocation.context().diagnostics().error(
                    PreprocessCodes.PATTERN_STATE_LIMIT,
                    invocation.callSite(),
                    Arg.code("name", invocation.name()),
                    Arg.number("limit", tooMany.limit()));
            return new MacroResult.Failed(proof);
        }
        final MatchResult.Matched success = (MatchResult.Matched) matched;
        final MacroRule rule = this.macro.rules().get(success.rule());
        final ErrorReported failure = this.transcribe(
                invocation, emitter, rule, success.bindings());
        return failure == null ? MacroResult.expanded() : new MacroResult.Failed(failure);
    }

    /**
     * Reports an invocation rejected by every rule and attaches up to three furthest expectations.
     *
     * @param invocation the callback invocation
     * @param input the matched token input
     * @param noMatch the matcher result
     * @return the emitted error proof
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private ErrorReported reportNoMatch(@NotNull final MacroInvocation invocation,
            @NotNull final TokenInput input,
            @NotNull final MatchResult.NoMatch noMatch) {
        final Diagnostics diagnostics = invocation.context().diagnostics();
        final DiagnosticBuilder builder = diagnostics.build(
                PreprocessCodes.PATTERN_NO_MATCH,
                invocation.callSite(),
                PreprocessCodes.PATTERN_NO_MATCH.template().bind(
                        Arg.code("name", invocation.name())));
        final List<MatchResult.RuleFailure> failures = new ArrayList<>(noMatch.failures());
        failures.sort(Comparator.comparingInt(MatchResult.RuleFailure::position).reversed()
                .thenComparingInt(MatchResult.RuleFailure::rule));
        final int notes = Math.min(3, failures.size());
        for (int index = 0; index < notes; index++) {
            final MatchResult.RuleFailure failure = failures.get(index);
            builder.note(
                    tokenSpan(input, failure.position()),
                    "rule " + (failure.rule() + 1) + " expected " + failure.expected() + " here");
        }
        return builder.emitError();
    }

    /**
     * Reports a local or completion ambiguity at the matcher position.
     *
     * @param invocation the callback invocation
     * @param input the matched token input
     * @param ambiguous the matcher result
     * @return the emitted error proof
     */
    @NotNull
    private ErrorReported reportAmbiguity(@NotNull final MacroInvocation invocation,
            @NotNull final TokenInput input,
            @NotNull final MatchResult.Ambiguous ambiguous) {
        final String detail = ambiguous.options().equals(List.of("end of macro input"))
                ? "the input matches the rule in more than one way"
                : "multiple parsing options: " + String.join(" or ", ambiguous.options());
        return invocation.context().diagnostics().error(
                PreprocessCodes.PATTERN_AMBIGUITY,
                tokenSpan(input, ambiguous.position()),
                Arg.code("name", invocation.name()),
                Arg.text("detail", detail));
    }

    /**
     * Transcribes one winning rule with lazy explicit stack frames.
     *
     * @param invocation the callback invocation
     * @param out the callback emitter
     * @param rule the winning rule
     * @param bindings the winning captures
     * @return a count-mismatch proof, or {@code null} after successful output
     */
    @Nullable
    private ErrorReported transcribe(@NotNull final MacroInvocation invocation,
            @NotNull final CallbackEmitter out,
            @NotNull final MacroRule rule,
            @NotNull final Bindings bindings) {
        final ArrayDeque<OutputTask> pending = new ArrayDeque<>();
        pending.push(OutputTask.sequence(rule.transcriber(), new int[0], 0));
        int visited = 0;
        while (!pending.isEmpty()) {
            final OutputTask task = pending.pop();
            if (task.kind == TASK_COPY) {
                this.copyDefinition(out, rule, task.copy);
            } else if (task.kind == TASK_REPEAT) {
                if (task.iteration >= task.count) {
                    continue;
                }
                if (task.iteration > 0 && task.repeat.separator() != null) {
                    this.copyDefinition(out, rule, task.repeat.separator());
                }
                final int[] coordinates = Arrays.copyOf(task.coordinates, task.depth + 1);
                coordinates[task.depth] = task.iteration;
                pending.push(task.nextIteration());
                pending.push(OutputTask.sequence(task.repeat.body(), coordinates, task.depth + 1));
            } else if (task.index < task.nodes.size()) {
                final TranscriberNode node = task.nodes.get(task.index++);
                pending.push(task);
                visited++;
                if ((visited & 1_023) == 0) {
                    out.checkpoint();
                }
                if (node instanceof TranscriberNode.Copy copy) {
                    this.copyDefinition(out, rule, copy);
                } else if (node instanceof TranscriberNode.Var variable) {
                    final int depth = bindings.depth(variable.name());
                    final int[] coordinates = Arrays.copyOf(task.coordinates, depth);
                    final TokenSlice capture = bindings.get(variable.name(), coordinates);
                    if (capture != null) {
                        out.copy(capture, SegmentRole.ARGUMENT);
                    }
                } else if (node instanceof TranscriberNode.DelimitedOut delimited) {
                    this.copyDefinition(out, rule, new TranscriberNode.Copy(delimited.open(), delimited.open() + 1));
                    pending.push(OutputTask.copy(new TranscriberNode.Copy(delimited.close(), delimited.close() + 1)));
                    pending.push(OutputTask.sequence(delimited.body(), task.coordinates, task.depth));
                } else {
                    final TranscriberNode.RepeatOut repeat = (TranscriberNode.RepeatOut) node;
                    final Count count = this.repetitionCount(repeat, task.depth, task.coordinates, bindings);
                    if (count.other != null) {
                        return invocation.context().diagnostics().error(
                                PreprocessCodes.METAVARIABLE_COUNT_MISMATCH,
                                invocation.callSite(),
                                Arg.code("name", count.name),
                                Arg.number("left", count.value),
                                Arg.code("other", count.other),
                                Arg.number("right", count.otherValue));
                    }
                    if (count.value > 0) {
                        pending.push(OutputTask.repeat(
                                repeat, count.value, task.coordinates, task.depth));
                    }
                }
            }
        }
        return null;
    }

    /**
     * Computes and compares all driving variable counts before a repetition emits output.
     *
     * @param repeat the output repetition
     * @param depth the containing output depth
     * @param coordinates current outer coordinates
     * @param bindings match bindings
     * @return the common count or first mismatch
     * @throws IllegalStateException if a validated repetition has no driving metavariable
     */
    @NotNull
    private Count repetitionCount(@NotNull final TranscriberNode.RepeatOut repeat,
            final int depth,
            @NotNull final int @NotNull [] coordinates,
            @NotNull final Bindings bindings) {
        String first = null;
        int count = 0;
        for (final String name : this.repetitionVariables.get(repeat)) {
            if (bindings.depth(name) <= depth) {
                continue;
            }
            final int current = bindings.count(name, coordinates);
            if (first == null) {
                first = name;
                count = current;
            } else if (current != count) {
                return new Count(first, count, name, current);
            }
        }
        if (first == null) {
            throw new IllegalStateException("validated output repetition has no driving variable");
        }
        return new Count(first, count, null, 0);
    }

    /**
     * Copies a significant definition range through the materializing engine hook.
     *
     * @param out the callback emitter
     * @param rule the winning rule
     * @param copy the definition-token range
     */
    private void copyDefinition(@NotNull final CallbackEmitter out,
            @NotNull final MacroRule rule,
            @NotNull final TranscriberNode.Copy copy) {
        final TokenSlice slice = TokenSlice.of(rule.definitionTokens(), copy.from(), copy.to());
        if (!slice.isEmpty()) {
            out.copyDefinition(slice);
        }
    }

    /**
     * Precomputes every variable name reachable in each output repetition body.
     *
     * @param roots one rule's top-level transcriber sequence
     */
    private void indexRepetitions(@NotNull final List<TranscriberNode> roots) {
        final ArrayDeque<TranscriberNode> pending = new ArrayDeque<>();
        pushReverse(roots, pending);
        while (!pending.isEmpty()) {
            final TranscriberNode node = pending.pop();
            if (node instanceof TranscriberNode.RepeatOut repeat) {
                this.repetitionVariables.put(repeat, variables(repeat.body()));
                pushReverse(repeat.body(), pending);
            } else if (node instanceof TranscriberNode.DelimitedOut delimited) {
                pushReverse(delimited.body(), pending);
            }
        }
    }

    /**
     * Collects variable names in recursive body pre-order.
     *
     * @param roots the body roots
     * @return an immutable pre-order name list
     */
    @NotNull
    private static List<String> variables(@NotNull final List<TranscriberNode> roots) {
        final List<String> names = new ArrayList<>();
        final ArrayDeque<TranscriberNode> pending = new ArrayDeque<>();
        pushReverse(roots, pending);
        while (!pending.isEmpty()) {
            final TranscriberNode node = pending.pop();
            if (node instanceof TranscriberNode.Var variable) {
                names.add(variable.name());
            } else if (node instanceof TranscriberNode.RepeatOut repeat) {
                pushReverse(repeat.body(), pending);
            } else if (node instanceof TranscriberNode.DelimitedOut delimited) {
                pushReverse(delimited.body(), pending);
            }
        }
        return List.copyOf(names);
    }

    /**
     * Pushes transcriber nodes in reverse order for pre-order processing.
     *
     * @param nodes the nodes to push
     * @param pending the traversal stack
     */
    private static void pushReverse(@NotNull final List<TranscriberNode> nodes,
            @NotNull final ArrayDeque<TranscriberNode> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(nodes.get(index));
        }
    }

    /**
     * Returns a precise token span at a raw position, including the synthetic EOF index.
     *
     * @param input the matched token input
     * @param position the raw token index
     * @return the token's source span
     */
    @NotNull
    private static Span tokenSpan(@NotNull final TokenInput input, final int position) {
        return Span.of(input.unitId(position), input.start(position), input.end(position));
    }

    /**
     * Returns a bounded adapter summary.
     *
     * @return the pattern macro name
     */
    @NotNull
    @Override
    public String toString() {
        final String name = this.macro.name();
        if (name.length() <= 64) {
            return "PatternMacro[" + name + ']';
        }
        final int end = Character.isHighSurrogate(name.charAt(63)) ? 63 : 64;
        return "PatternMacro[" + name.substring(0, end) + "...]";
    }

    /**
     * Stores one mutable iterative transcription task.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OutputTask {

        /**
         * Stores the task kind.
         */
        private final int kind;

        /**
         * Stores sequence nodes.
         */
        @NotNull
        private final List<TranscriberNode> nodes;

        /**
         * Stores the next sequence-node index.
         */
        private int index;

        /**
         * Stores current repetition coordinates.
         */
        private final int @NotNull [] coordinates;

        /**
         * Stores current output repetition depth.
         */
        private final int depth;

        /**
         * Stores a generated definition copy.
         */
        @Nullable
        private final TranscriberNode.Copy copy;

        /**
         * Stores a repeated output node.
         */
        @Nullable
        private final TranscriberNode.RepeatOut repeat;

        /**
         * Stores total iterations.
         */
        private final int count;

        /**
         * Stores the next iteration index.
         */
        private final int iteration;

        /**
         * Creates one task.
         *
         * @param kind the task kind
         * @param nodes sequence nodes
         * @param coordinates current repetition coordinates
         * @param depth current output depth
         * @param copy generated definition copy
         * @param repeat output repetition
         * @param count total iterations
         * @param iteration current iteration
         */
        private OutputTask(final int kind,
                @NotNull final List<TranscriberNode> nodes,
                @NotNull final int @NotNull [] coordinates,
                final int depth,
                @Nullable final TranscriberNode.Copy copy,
                @Nullable final TranscriberNode.RepeatOut repeat,
                final int count,
                final int iteration) {
            this.kind = kind;
            this.nodes = nodes;
            this.coordinates = coordinates;
            this.depth = depth;
            this.copy = copy;
            this.repeat = repeat;
            this.count = count;
            this.iteration = iteration;
        }

        /**
         * Creates a sequence task.
         *
         * @param nodes sequence nodes
         * @param coordinates current repetition coordinates
         * @param depth current output depth
         * @return the task
         */
        @NotNull
        private static OutputTask sequence(@NotNull final List<TranscriberNode> nodes,
                @NotNull final int @NotNull [] coordinates,
                final int depth) {
            return new OutputTask(TASK_SEQUENCE, nodes, coordinates, depth, null, null, 0, 0);
        }

        /**
         * Creates a generated definition-copy task.
         *
         * @param copy the copy range
         * @return the task
         */
        @NotNull
        private static OutputTask copy(@NotNull final TranscriberNode.Copy copy) {
            return new OutputTask(TASK_COPY, List.of(), new int[0], 0, copy, null, 0, 0);
        }

        /**
         * Creates a lazy output-repetition controller.
         *
         * @param repeat output repetition
         * @param count total iterations
         * @param coordinates outer coordinates
         * @param depth output depth
         * @return the task
         */
        @NotNull
        private static OutputTask repeat(@NotNull final TranscriberNode.RepeatOut repeat,
                final int count,
                @NotNull final int @NotNull [] coordinates,
                final int depth) {
            return new OutputTask(TASK_REPEAT, List.of(), coordinates, depth, null, repeat, count, 0);
        }

        /**
         * Advances a repetition controller without mutating the current task.
         *
         * @return the next-iteration task
         */
        @NotNull
        private OutputTask nextIteration() {
            return new OutputTask(
                    TASK_REPEAT,
                    List.of(),
                    this.coordinates,
                    this.depth,
                    null,
                    this.repeat,
                    this.count,
                    this.iteration + 1);
        }
    }

    /**
     * Carries a common repetition count or the first count mismatch.
     *
     * @param name the first driving variable
     * @param value its count
     * @param other the first disagreeing variable, or {@code null}
     * @param otherValue the disagreeing count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Count(@NotNull String name, int value, @Nullable String other, int otherValue) {

        /**
         * Validates the first name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Count {
            Objects.requireNonNull(name, "name");
        }
    }
}

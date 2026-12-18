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
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.pattern.FollowSet;
import de.splatgames.aether.nodes.preprocess.pattern.MacroRule;
import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import de.splatgames.aether.nodes.preprocess.pattern.RepeatKind;
import de.splatgames.aether.nodes.preprocess.pattern.TranscriberNode;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs deterministic definition-time semantic checks over pattern rules.
 *
 * <p>Every traversal uses an explicit stack. The checker reports every independent problem in rule order and matcher or
 * transcriber pre-order; no check stops after its first error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Checks {

    /**
     * Prevents instantiation.
     */
    private Checks() {
    }

    /**
     * Validates all semantic rule contracts and emits every discovered error.
     *
     * @param rules the rules in selection order
     * @param followSets configured follow sets in deterministic builder order
     * @param diagnostics the destination collector
     * @return {@code true} when at least one error was emitted
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean validate(@NotNull final List<MacroRule> rules,
            @NotNull final List<FollowSet> followSets,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final Map<String, FollowSet> follows = new LinkedHashMap<>();
        for (final FollowSet follow : followSets) {
            follows.put(follow.fragment(), follow);
        }
        for (final MacroRule rule : rules) {
            final IdentityHashMap<MatcherNode, Boolean> nullable = computeNullable(rule.matcher());
            final Map<String, Integer> binderDepths = new LinkedHashMap<>();
            errors |= collectBinders(rule, binderDepths, diagnostics);
            errors |= checkEmptyRepetitions(rule, nullable, diagnostics);
            errors |= checkUnknownVariables(rule, binderDepths, diagnostics);
            errors |= checkMetavariableDepths(rule, binderDepths, diagnostics);
            errors |= checkOutputRepetitions(rule, binderDepths, diagnostics);
            errors |= checkFollowSets(rule, nullable, follows, diagnostics);
        }
        return errors;
    }

    /**
     * Computes matcher nullability bottom-up without recursion.
     *
     * @param roots the top-level matcher sequence
     * @return identity-keyed nullability for every reachable node
     */
    @NotNull
    private static IdentityHashMap<MatcherNode, Boolean> computeNullable(@NotNull final List<MatcherNode> roots) {
        final IdentityHashMap<MatcherNode, Boolean> nullable = new IdentityHashMap<>();
        final ArrayDeque<MatcherNode> nodes = new ArrayDeque<>();
        final ArrayDeque<Boolean> expanded = new ArrayDeque<>();
        for (final MatcherNode root : roots) {
            nodes.push(root);
            expanded.push(Boolean.FALSE);
        }
        while (!nodes.isEmpty()) {
            final MatcherNode node = nodes.pop();
            final boolean isExpanded = expanded.pop();
            if (node instanceof MatcherNode.Exact || node instanceof MatcherNode.Bind) {
                nullable.put(node, Boolean.FALSE);
            } else {
                final List<MatcherNode> children = node instanceof MatcherNode.Delimited delimited
                        ? delimited.body()
                        : ((MatcherNode.Repeat) node).body();
                if (!isExpanded) {
                    nodes.push(node);
                    expanded.push(Boolean.TRUE);
                    for (final MatcherNode child : children) {
                        nodes.push(child);
                        expanded.push(Boolean.FALSE);
                    }
                } else if (node instanceof MatcherNode.Delimited) {
                    nullable.put(node, Boolean.FALSE);
                } else {
                    final MatcherNode.Repeat repeat = (MatcherNode.Repeat) node;
                    nullable.put(node,
                            repeat.kind() != RepeatKind.ONE_OR_MORE
                                    || sequenceNullable(repeat.body(), nullable));
                }
            }
        }
        return nullable;
    }

    /**
     * Collects first-declaration depths and reports later binders with the same name in matcher pre-order.
     *
     * @param rule the current rule
     * @param binderDepths output first-declaration depths by name
     * @param diagnostics the destination collector
     * @return {@code true} when a duplicate binder was reported
     */
    private static boolean collectBinders(@NotNull final MacroRule rule,
            @NotNull final Map<String, Integer> binderDepths,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final ArrayDeque<MatcherVisit> pending = new ArrayDeque<>();
        final SequenceContext root = new SequenceContext(rule.matcher(), null, null, -1);
        pushMatcherVisits(root, 0, pending);
        while (!pending.isEmpty()) {
            final MatcherVisit visit = pending.pop();
            final MatcherNode node = visit.context.nodes.get(visit.index);
            if (node instanceof MatcherNode.Bind bind) {
                if (binderDepths.putIfAbsent(bind.name(), visit.depth) != null) {
                    report(
                            diagnostics,
                            PreprocessCodes.DUPLICATE_METAVARIABLE,
                            anchor(bind.site(), rule.definition()),
                            PreprocessCodes.DUPLICATE_METAVARIABLE.template().bind(
                                    Arg.code("name", bind.name())));
                    errors = true;
                }
            } else {
                pushMatcherChildren(visit, node, pending);
            }
        }
        return errors;
    }

    /**
     * Reports matcher repetitions whose body can consume no input, in matcher pre-order.
     *
     * @param rule the current rule
     * @param nullable node nullability
     * @param diagnostics the destination collector
     * @return {@code true} when an empty repetition was reported
     */
    private static boolean checkEmptyRepetitions(@NotNull final MacroRule rule,
            @NotNull final IdentityHashMap<MatcherNode, Boolean> nullable,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final ArrayDeque<MatcherVisit> pending = new ArrayDeque<>();
        final SequenceContext root = new SequenceContext(rule.matcher(), null, null, -1);
        pushMatcherVisits(root, 0, pending);
        while (!pending.isEmpty()) {
            final MatcherVisit visit = pending.pop();
            final MatcherNode node = visit.context.nodes.get(visit.index);
            if (node instanceof MatcherNode.Repeat repeat
                    && sequenceNullable(repeat.body(), nullable)) {
                report(
                        diagnostics,
                        PreprocessCodes.EMPTY_REPETITION,
                        anchor(repeat.site(), rule.definition()),
                        PreprocessCodes.EMPTY_REPETITION.template().bind());
                errors = true;
            }
            pushMatcherChildren(visit, node, pending);
        }
        return errors;
    }

    /**
     * Reports configured fragment followers that violate their follow sets, in matcher pre-order.
     *
     * @param rule the current rule
     * @param nullable node nullability
     * @param followSets configured follow sets by fragment name
     * @param diagnostics the destination collector
     * @return {@code true} when a follow-set violation was reported
     */
    private static boolean checkFollowSets(@NotNull final MacroRule rule,
            @NotNull final IdentityHashMap<MatcherNode, Boolean> nullable,
            @NotNull final Map<String, FollowSet> followSets,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final ArrayDeque<MatcherVisit> pending = new ArrayDeque<>();
        final SequenceContext root = new SequenceContext(rule.matcher(), null, null, -1);
        pushMatcherVisits(root, 0, pending);
        while (!pending.isEmpty()) {
            final MatcherVisit visit = pending.pop();
            final MatcherNode node = visit.context.nodes.get(visit.index);
            if (node instanceof MatcherNode.Bind bind) {
                final FollowSet follow = followSets.get(bind.fragment().name());
                if (follow != null) {
                    final List<MatcherNode> candidates = followers(visit.context, visit.index, nullable);
                    for (final MatcherNode follower : candidates) {
                        final String rejected = rejectedFollower(follower, follow, rule);
                        if (rejected != null) {
                            report(
                                    diagnostics,
                                    PreprocessCodes.FRAGMENT_FOLLOW_RESTRICTION,
                                    anchor(site(follower), rule.definition()),
                                    PreprocessCodes.FRAGMENT_FOLLOW_RESTRICTION.template().bind(
                                            Arg.code("name", "$" + bind.name() + ':' + bind.fragment().name()),
                                            Arg.code("token", rejected)));
                            errors = true;
                        }
                    }
                }
            } else {
                pushMatcherChildren(visit, node, pending);
            }
        }
        return errors;
    }

    /**
     * Pushes one recursive matcher's body while retaining its structural context and repetition depth.
     *
     * @param visit the parent visit
     * @param node the visited matcher node
     * @param pending the matcher work stack
     */
    private static void pushMatcherChildren(@NotNull final MatcherVisit visit,
            @NotNull final MatcherNode node,
            @NotNull final ArrayDeque<MatcherVisit> pending) {
        if (node instanceof MatcherNode.Delimited delimited) {
            final SequenceContext nested = new SequenceContext(
                    delimited.body(), visit.context, delimited, visit.index);
            pushMatcherVisits(nested, visit.depth, pending);
        } else if (node instanceof MatcherNode.Repeat repeat) {
            final SequenceContext nested = new SequenceContext(
                    repeat.body(), visit.context, repeat, visit.index);
            pushMatcherVisits(nested, visit.depth + 1, pending);
        }
    }

    /**
     * Pushes matcher visits in reverse order to preserve pre-order processing.
     *
     * @param context the owning sequence context
     * @param depth the containing repetition depth
     * @param pending the traversal stack
     */
    private static void pushMatcherVisits(@NotNull final SequenceContext context,
            final int depth,
            @NotNull final ArrayDeque<MatcherVisit> pending) {
        for (int index = context.nodes.size() - 1; index >= 0; index--) {
            pending.push(new MatcherVisit(context, index, depth));
        }
    }

    /**
     * Reports transcriber variables for which the matcher declares no binder, in transcriber pre-order.
     *
     * @param rule the current rule
     * @param binderDepths first-declaration depths by name
     * @param diagnostics the destination collector
     * @return {@code true} when an unknown variable was reported
     */
    private static boolean checkUnknownVariables(@NotNull final MacroRule rule,
            @NotNull final Map<String, Integer> binderDepths,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final ArrayDeque<TranscriberVisit> pending = new ArrayDeque<>();
        pushTranscriberVisits(rule.transcriber(), 0, pending);
        while (!pending.isEmpty()) {
            final TranscriberVisit visit = pending.pop();
            if (visit.node instanceof TranscriberNode.Var variable
                    && !binderDepths.containsKey(variable.name())) {
                report(
                        diagnostics,
                        PreprocessCodes.UNKNOWN_METAVARIABLE,
                        anchor(variable.site(), rule.definition()),
                        PreprocessCodes.UNKNOWN_METAVARIABLE.template().bind(
                                Arg.code("name", variable.name())));
                errors = true;
            }
            pushTranscriberChildren(visit, pending);
        }
        return errors;
    }

    /**
     * Reports known variables used at a shallower output repetition depth than their binder.
     *
     * @param rule the current rule
     * @param binderDepths first-declaration depths by name
     * @param diagnostics the destination collector
     * @return {@code true} when a depth violation was reported
     */
    private static boolean checkMetavariableDepths(@NotNull final MacroRule rule,
            @NotNull final Map<String, Integer> binderDepths,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final ArrayDeque<TranscriberVisit> pending = new ArrayDeque<>();
        pushTranscriberVisits(rule.transcriber(), 0, pending);
        while (!pending.isEmpty()) {
            final TranscriberVisit visit = pending.pop();
            if (visit.node instanceof TranscriberNode.Var variable) {
                final Integer bound = binderDepths.get(variable.name());
                if (bound != null && visit.depth < bound) {
                    report(
                            diagnostics,
                            PreprocessCodes.METAVARIABLE_DEPTH,
                            anchor(variable.site(), rule.definition()),
                            PreprocessCodes.METAVARIABLE_DEPTH.template().bind(
                                    Arg.code("name", variable.name()),
                                    Arg.number("used", visit.depth),
                                    Arg.number("bound", bound)));
                    errors = true;
                }
            }
            pushTranscriberChildren(visit, pending);
        }
        return errors;
    }

    /**
     * Reports output repetitions that contain no variable bound at their body depth or deeper.
     *
     * @param rule the current rule
     * @param binderDepths first-declaration depths by name
     * @param diagnostics the destination collector
     * @return {@code true} when an undriven output repetition was reported
     */
    private static boolean checkOutputRepetitions(@NotNull final MacroRule rule,
            @NotNull final Map<String, Integer> binderDepths,
            @NotNull final Diagnostics diagnostics) {
        boolean errors = false;
        final ArrayDeque<TranscriberVisit> pending = new ArrayDeque<>();
        pushTranscriberVisits(rule.transcriber(), 0, pending);
        while (!pending.isEmpty()) {
            final TranscriberVisit visit = pending.pop();
            if (visit.node instanceof TranscriberNode.RepeatOut repeat
                    && !hasDrivingVariable(repeat.body(), visit.depth + 1, binderDepths)) {
                report(
                        diagnostics,
                        PreprocessCodes.REPETITION_WITHOUT_METAVARIABLE,
                        anchor(repeat.site(), rule.definition()),
                        PreprocessCodes.REPETITION_WITHOUT_METAVARIABLE.template().bind());
                errors = true;
            }
            pushTranscriberChildren(visit, pending);
        }
        return errors;
    }

    /**
     * Pushes one recursive transcriber body at its effective output repetition depth.
     *
     * @param visit the parent visit
     * @param pending the transcriber work stack
     */
    private static void pushTranscriberChildren(@NotNull final TranscriberVisit visit,
            @NotNull final ArrayDeque<TranscriberVisit> pending) {
        if (visit.node instanceof TranscriberNode.RepeatOut repeat) {
            pushTranscriberVisits(repeat.body(), visit.depth + 1, pending);
        } else if (visit.node instanceof TranscriberNode.DelimitedOut delimited) {
            pushTranscriberVisits(delimited.body(), visit.depth, pending);
        }
    }

    /**
     * Tests whether a repeated output body contains a variable bound at the required depth or deeper.
     *
     * @param body the repeated body
     * @param requiredDepth the body depth
     * @param binderDepths binder depths by name
     * @return {@code true} when at least one variable drives the repetition count
     */
    private static boolean hasDrivingVariable(@NotNull final List<TranscriberNode> body,
            final int requiredDepth,
            @NotNull final Map<String, Integer> binderDepths) {
        final ArrayDeque<TranscriberNode> pending = new ArrayDeque<>();
        for (int index = body.size() - 1; index >= 0; index--) {
            pending.push(body.get(index));
        }
        while (!pending.isEmpty()) {
            final TranscriberNode node = pending.pop();
            if (node instanceof TranscriberNode.Var variable) {
                final Integer depth = binderDepths.get(variable.name());
                if (depth != null && depth >= requiredDepth) {
                    return true;
                }
            } else if (node instanceof TranscriberNode.RepeatOut repeat) {
                pushTranscriberNodes(repeat.body(), pending);
            } else if (node instanceof TranscriberNode.DelimitedOut delimited) {
                pushTranscriberNodes(delimited.body(), pending);
            }
        }
        return false;
    }

    /**
     * Pushes transcriber visits in reverse order.
     *
     * @param nodes the nodes to visit
     * @param depth the current transcriber repetition depth
     * @param pending the traversal stack
     */
    private static void pushTranscriberVisits(@NotNull final List<TranscriberNode> nodes,
            final int depth,
            @NotNull final ArrayDeque<TranscriberVisit> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(new TranscriberVisit(nodes.get(index), depth));
        }
    }

    /**
     * Pushes transcriber nodes in reverse order.
     *
     * @param nodes the nodes to push
     * @param pending the node stack
     */
    private static void pushTranscriberNodes(@NotNull final List<TranscriberNode> nodes,
            @NotNull final ArrayDeque<TranscriberNode> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(nodes.get(index));
        }
    }

    /**
     * Computes all immediate matcher followers of one binder across repetition exits and loop edges.
     *
     * @param context the binder's sequence context
     * @param index the binder index in that sequence
     * @param nullable node nullability
     * @return follower nodes in deterministic control-flow order without identity duplicates
     */
    @NotNull
    private static List<MatcherNode> followers(@NotNull final SequenceContext context,
            final int index,
            @NotNull final IdentityHashMap<MatcherNode, Boolean> nullable) {
        final List<MatcherNode> result = new ArrayList<>();
        SequenceContext current = context;
        int next = index + 1;
        while (true) {
            final boolean reachesEnd = addFirst(current.nodes, next, nullable, result);
            if (!reachesEnd || current.owner == null || current.owner instanceof MatcherNode.Delimited) {
                return result;
            }
            final MatcherNode.Repeat repeat = (MatcherNode.Repeat) current.owner;
            if (repeat.kind() != RepeatKind.ZERO_OR_ONE) {
                if (repeat.separator() != null) {
                    addIdentity(result, repeat.separator());
                } else {
                    addFirst(repeat.body(), 0, nullable, result);
                }
            }
            next = current.ownerIndex + 1;
            current = current.parent;
        }
    }

    /**
     * Adds first consuming nodes of a sequence suffix and reports whether the suffix can be empty.
     *
     * @param nodes the matcher sequence
     * @param start the suffix start index
     * @param nullable node nullability
     * @param output identity-deduplicated output list
     * @return {@code true} when the complete suffix is nullable
     */
    private static boolean addFirst(@NotNull final List<MatcherNode> nodes,
            final int start,
            @NotNull final IdentityHashMap<MatcherNode, Boolean> nullable,
            @NotNull final List<MatcherNode> output) {
        final ArrayDeque<FirstTask> pending = new ArrayDeque<>();
        pending.push(new FirstTask(nodes, start));
        boolean reachesEnd = false;
        while (!pending.isEmpty()) {
            final FirstTask task = pending.pop();
            boolean taskNullable = true;
            for (int index = task.start; index < task.nodes.size(); index++) {
                final MatcherNode node = task.nodes.get(index);
                if (node instanceof MatcherNode.Repeat repeat) {
                    if (Boolean.TRUE.equals(nullable.get(node))) {
                        pending.push(new FirstTask(task.nodes, index + 1));
                    }
                    pending.push(new FirstTask(repeat.body(), 0));
                    taskNullable = false;
                    break;
                }
                addIdentity(output, node);
                taskNullable = false;
                break;
            }
            if (taskNullable) {
                reachesEnd = true;
            }
        }
        return reachesEnd;
    }

    /**
     * Adds a matcher node only when the same occurrence object is absent.
     *
     * @param output the follower list
     * @param candidate the candidate node
     */
    private static void addIdentity(@NotNull final List<MatcherNode> output,
            @NotNull final MatcherNode candidate) {
        for (final MatcherNode previous : output) {
            if (previous == candidate) {
                return;
            }
        }
        output.add(candidate);
    }

    /**
     * Returns a disallowed follower description, or {@code null} when the follow set accepts it.
     *
     * @param follower the possible immediate follower
     * @param follow the fragment's follow set
     * @param rule the current rule supplying the vocabulary
     * @return the rejected token description, or {@code null}
     * @throws IllegalStateException if a repetition escapes first-set expansion
     */
    @Nullable
    private static String rejectedFollower(@NotNull final MatcherNode follower,
            @NotNull final FollowSet follow,
            @NotNull final MacroRule rule) {
        if (follower instanceof MatcherNode.Exact exact) {
            if (follow.allowedKinds().contains(exact.kind())
                    || exact.text() != null && follow.allowedTexts().contains(exact.text())) {
                return null;
            }
            return exact.text() == null ? exact.kind().name() : exact.text();
        }
        if (follower instanceof MatcherNode.Delimited delimited) {
            if (delimited.pair() != null) {
                return follow.allowedKinds().contains(delimited.pair().open())
                        ? null
                        : delimited.pair().open().name();
            }
            for (final BracketPair pair : rule.definitionTokens().vocabulary().brackets()) {
                if (!follow.allowedKinds().contains(pair.open())) {
                    return pair.open().name();
                }
            }
            return null;
        }
        if (follower instanceof MatcherNode.Bind bind) {
            return "$" + bind.name() + ':' + bind.fragment().name();
        }
        throw new IllegalStateException("repetition node escaped first-set expansion");
    }

    /**
     * Reports whether every node in a matcher sequence is nullable.
     *
     * @param nodes the sequence
     * @param nullable node nullability
     * @return {@code true} for an empty sequence or when every node is nullable
     */
    private static boolean sequenceNullable(@NotNull final List<MatcherNode> nodes,
            @NotNull final IdentityHashMap<MatcherNode, Boolean> nullable) {
        for (final MatcherNode node : nodes) {
            if (!Boolean.TRUE.equals(nullable.get(node))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a matcher's optional definition site.
     *
     * @param node the matcher node
     * @return the node site, or {@code null} for site-less node kinds
     */
    @Nullable
    private static Span site(@NotNull final MatcherNode node) {
        return switch (node) {
            case MatcherNode.Exact exact -> exact.site();
            case MatcherNode.Bind bind -> bind.site();
            case MatcherNode.Delimited delimited -> delimited.site();
            case MatcherNode.Repeat repeat -> repeat.site();
        };
    }

    /**
     * Selects a node site before the rule-level definition fallback.
     *
     * @param site the optional node site
     * @param definition the optional rule definition site
     * @return the selected anchor, or {@code null}
     */
    @Nullable
    private static Span anchor(@Nullable final Span site, @Nullable final Span definition) {
        return site == null ? definition : site;
    }

    /**
     * Emits one already-bound error message.
     *
     * @param diagnostics the destination collector
     * @param code the error code
     * @param anchor the optional anchor
     * @param message the bound message
     */
    @SuppressWarnings("CheckReturnValue")
    private static void report(@NotNull final Diagnostics diagnostics,
            @NotNull final PreprocessCodes code,
            @Nullable final Span anchor,
            @NotNull final Message message) {
        diagnostics.build(code, anchor, message).emitError();
    }

    /**
     * Describes one sequence and its structural parent for follow-set walks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SequenceContext {

        /**
         * Stores nodes in source order.
         */
        @NotNull
        private final List<MatcherNode> nodes;

        /**
         * Stores the parent sequence, or {@code null} for the rule root.
         */
        @Nullable
        private final SequenceContext parent;

        /**
         * Stores the delimited or repeat node owning the sequence.
         */
        @Nullable
        private final MatcherNode owner;

        /**
         * Stores the owner index in the parent sequence.
         */
        private final int ownerIndex;

        /**
         * Creates one structural sequence context.
         *
         * @param nodes the sequence nodes
         * @param parent the parent context
         * @param owner the owning recursive node
         * @param ownerIndex the owner index in the parent
         */
        private SequenceContext(@NotNull final List<MatcherNode> nodes,
                @Nullable final SequenceContext parent,
                @Nullable final MatcherNode owner,
                final int ownerIndex) {
            this.nodes = nodes;
            this.parent = parent;
            this.owner = owner;
            this.ownerIndex = ownerIndex;
        }
    }

    /**
     * Couples one matcher occurrence with traversal depth.
     *
     * @param context the owning sequence context
     * @param index the node index
     * @param depth the containing repetition depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MatcherVisit(@NotNull SequenceContext context, int index, int depth) {

        /**
         * Validates the context.
         *
         * @throws NullPointerException if {@code context} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MatcherVisit {
            java.util.Objects.requireNonNull(context, "context");
        }
    }

    /**
     * Couples one transcriber node with its current repetition depth.
     *
     * @param node the transcriber node
     * @param depth the containing output repetition depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TranscriberVisit(@NotNull TranscriberNode node, int depth) {

        /**
         * Validates the node.
         *
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private TranscriberVisit {
            java.util.Objects.requireNonNull(node, "node");
        }
    }

    /**
     * Describes one pending sequence suffix for iterative first-set expansion.
     *
     * @param nodes the matcher sequence
     * @param start the suffix start
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FirstTask(@NotNull List<MatcherNode> nodes, int start) {

        /**
         * Validates the node list.
         *
         * @throws NullPointerException if {@code nodes} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private FirstTask {
            java.util.Objects.requireNonNull(nodes, "nodes");
        }
    }
}

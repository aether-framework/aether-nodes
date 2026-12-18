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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.ValueDef;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import de.splatgames.aether.nodes.ir.graph.StronglyConnectedComponents;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Removes redundant cycles of CFG block parameters.
 *
 * <p>A parameter set is redundant when every argument is either another member of the set or one shared outside
 * value. Every member is replaced by that outside value. One-member sets are included, so the utility also removes a
 * hand-built parameter whose incoming calls all pass the same value.
 *
 * <h2>Usage</h2>
 * Minimization is an explicit operation and is not part of {@link SsaBuilder#finish()}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ssaMinimize :
 * final int removed = SsaMinimizer.minimize(cfg);
 * return removed + ":" + cfg.hasAliases();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Entry-block parameters are function parameters and are never candidates. A parameter is also skipped when one of
 * its incoming calls has no argument at that position, when an argument has no live CFG definition, or when it
 * transitively depends on such a parameter. Structurally inconsistent IR is left for
 * {@link de.splatgames.aether.nodes.ir.cfg.CfgVerifier}; it does not make minimization fail.
 *
 * <p>Aliases are recorded before parameters are removed. Parameters are removed in descending position order within
 * each block, then {@link Cfg#compactAliases()} rewrites all uses and clears the alias table. A successful call is
 * idempotent: calling it again without another CFG mutation returns zero.
 *
 * <h2>Thread safety</h2>
 * The utility has no shared state. Each call uses the same single thread to which its mutable CFG is confined.
 *
 * <h2>Performance</h2>
 * Candidate collection takes {@code O(B + E + V + N + A)} for {@code B} allocated block slots, {@code E} incoming
 * edges, {@code V = valueCapacity()}, {@code N} parameters and {@code A} incoming arguments. Each
 * strongly-connected-component level then takes {@code O(N + A)}. Removing each result additionally pays
 * {@link Cfg#removeParameter(BlockId, int)}'s predecessor and position-shift cost. Nested redundant subcomponents are
 * processed iteratively; their strict size decrease bounds the pathological case by {@code O(N^2)}. The operation
 * walks only the caller-owned in-memory CFG and therefore has no cancellation overload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SsaBuilder
 */
public final class SsaMinimizer {

    /**
     * Prevents construction of the static utility.
     */
    private SsaMinimizer() {
    }

    /**
     * Removes every consistently described redundant parameter component.
     *
     * @param <I> the language-defined immutable instruction type
     * @param cfg the mutable CFG to minimize
     * @return the number of block parameters removed
     * @throws NullPointerException if {@code cfg} or an instruction-adapter result is {@code null}
     * @throws IllegalArgumentException if a CFG mutation or instruction adapter rejects a replacement
     * @throws IllegalStateException if a CFG mutation or instruction adapter cannot preserve structural shape
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public static <I> int minimize(@NotNull final Cfg<I> cfg) {
        Objects.requireNonNull(cfg, "cfg");
        final Collection collection = collectCandidates(cfg);
        final List<Candidate> candidates = collection.activeCandidates();
        if (candidates.isEmpty()) {
            cfg.compactAliases();
            return 0;
        }

        final int[] nodeByValue = new int[cfg.valueCapacity()];
        Arrays.fill(nodeByValue, -1);
        for (int node = 0; node < candidates.size(); node++) {
            nodeByValue[candidates.get(node).value.index()] = node;
        }
        final int[] all = new int[candidates.size()];
        for (int node = 0; node < all.length; node++) {
            all[node] = node;
        }
        final ArrayDeque<int[]> problems = new ArrayDeque<>();
        pushComponents(candidates, nodeByValue, all, problems);
        final int[] memberStamp = new int[candidates.size()];
        final int[] outsideStamp = new int[cfg.valueCapacity()];
        final boolean[] removeValue = new boolean[cfg.valueCapacity()];
        int stamp = 0;
        int removed = 0;

        while (!problems.isEmpty()) {
            final int[] members = problems.removeLast();
            stamp++;
            for (final int member : members) {
                memberStamp[member] = stamp;
            }
            final ArrayList<Integer> inner = new ArrayList<>();
            ValueId outsideValue = null;
            int outsideCount = 0;
            for (final int member : members) {
                final Candidate candidate = candidates.get(member);
                boolean allInside = true;
                for (final ValueId recorded : candidate.arguments) {
                    final ValueId argument = cfg.resolve(recorded);
                    final int operandNode = nodeByValue[argument.index()];
                    if (operandNode >= 0 && memberStamp[operandNode] == stamp) {
                        continue;
                    }
                    allInside = false;
                    if (outsideStamp[argument.index()] != stamp) {
                        outsideStamp[argument.index()] = stamp;
                        outsideCount++;
                        if (outsideValue == null) {
                            outsideValue = argument;
                        }
                    }
                }
                if (allInside) {
                    inner.add(member);
                }
            }

            if (outsideCount == 0) {
                continue;
            }
            if (outsideCount == 1) {
                final ValueId replacement = Objects.requireNonNull(outsideValue, "outsideValue");
                for (final int member : members) {
                    final ValueId parameter = candidates.get(member).value;
                    final ValueId current = cfg.resolve(parameter);
                    if (!current.equals(parameter) || current.equals(replacement)) {
                        continue;
                    }
                    cfg.alias(parameter, replacement);
                    removeValue[parameter.index()] = true;
                    removed++;
                }
                continue;
            }
            if (!inner.isEmpty()) {
                final int[] nested = new int[inner.size()];
                for (int index = 0; index < inner.size(); index++) {
                    nested[index] = inner.get(index);
                }
                pushComponents(candidates, nodeByValue, nested, problems);
            }
        }

        for (final BlockId block : cfg.blocks()) {
            if (block.equals(cfg.entry())) {
                continue;
            }
            final List<ValueId> parameters = cfg.parameters(block);
            for (int position = parameters.size() - 1; position >= 0; position--) {
                if (removeValue[parameters.get(position).index()]) {
                    cfg.removeParameter(block, position);
                }
            }
        }
        cfg.compactAliases();
        return removed;
    }

    /**
     * Collects valid parameter candidates and excludes transitive dependencies on malformed candidates.
     *
     * @param <I> the instruction type
     * @param cfg the CFG to inspect
     * @return the complete candidate collection
     */
    @NotNull
    private static <I> Collection collectCandidates(@NotNull final Cfg<I> cfg) {
        final ArrayList<Candidate> candidates = new ArrayList<>();
        final boolean[] invalidValue = new boolean[cfg.valueCapacity()];
        final int[] initialNodeByValue = new int[cfg.valueCapacity()];
        Arrays.fill(initialNodeByValue, -1);

        for (final BlockId block : cfg.blocks()) {
            if (block.equals(cfg.entry())) {
                continue;
            }
            final List<Edge> predecessors = cfg.predecessors(block);
            final List<ValueId> parameters = cfg.parameters(block);
            if (predecessors.isEmpty()) {
                for (final ValueId parameter : parameters) {
                    invalidValue[parameter.index()] = true;
                }
                continue;
            }
            for (int position = 0; position < parameters.size(); position++) {
                final ValueId parameter = parameters.get(position);
                if (!cfg.resolve(parameter).equals(parameter)) {
                    invalidValue[parameter.index()] = true;
                    continue;
                }
                final ArrayList<ValueId> arguments = new ArrayList<>(predecessors.size());
                boolean valid = true;
                for (final Edge edge : predecessors) {
                    final List<BlockCall> calls = cfg.successors(edge.from());
                    if (edge.successorIndex() >= calls.size()) {
                        valid = false;
                        break;
                    }
                    final BlockCall call = calls.get(edge.successorIndex());
                    if (call.arguments().size() <= position) {
                        valid = false;
                        break;
                    }
                    final ValueId argument = call.arguments().get(position);
                    if (argument.index() >= cfg.valueCapacity()) {
                        valid = false;
                        break;
                    }
                    final ValueId resolved = cfg.resolve(argument);
                    if (!cfg.isDefined(resolved)) {
                        valid = false;
                        break;
                    }
                    arguments.add(resolved);
                }
                if (!valid) {
                    invalidValue[parameter.index()] = true;
                    continue;
                }
                final Candidate candidate = new Candidate(parameter, arguments);
                initialNodeByValue[parameter.index()] = candidates.size();
                candidates.add(candidate);
            }
        }

        final ArrayList<ArrayList<Integer>> dependents = new ArrayList<>(candidates.size());
        for (int node = 0; node < candidates.size(); node++) {
            dependents.add(new ArrayList<>());
        }
        final ArrayDeque<Integer> excluded = new ArrayDeque<>();
        for (int node = 0; node < candidates.size(); node++) {
            final Candidate candidate = candidates.get(node);
            for (final ValueId argument : candidate.arguments) {
                final int operandNode = initialNodeByValue[argument.index()];
                if (operandNode >= 0) {
                    dependents.get(operandNode).add(node);
                    continue;
                }
                final ValueDef definition = cfg.definition(argument);
                if (definition instanceof ValueDef.Parameter parameter
                        && !parameter.block().equals(cfg.entry())) {
                    candidate.excluded = true;
                }
            }
            if (candidate.excluded) {
                excluded.addLast(node);
                invalidValue[candidate.value.index()] = true;
            }
        }
        while (!excluded.isEmpty()) {
            final int invalidNode = excluded.removeFirst();
            for (final int dependent : dependents.get(invalidNode)) {
                final Candidate candidate = candidates.get(dependent);
                if (!candidate.excluded) {
                    candidate.excluded = true;
                    invalidValue[candidate.value.index()] = true;
                    excluded.addLast(dependent);
                }
            }
        }
        return new Collection(candidates, invalidValue);
    }

    /**
     * Computes induced strongly connected components and pushes them in reverse stack order.
     *
     * @param candidates all active candidates
     * @param nodeByValue active node indices by value id
     * @param subset global candidate nodes in ascending order
     * @param destination the explicit problem stack
     */
    private static void pushComponents(@NotNull final List<Candidate> candidates,
            @NotNull final int[] nodeByValue,
            @NotNull final int[] subset,
            @NotNull final ArrayDeque<int[]> destination) {
        final int[] localByGlobal = new int[candidates.size()];
        Arrays.fill(localByGlobal, -1);
        for (int local = 0; local < subset.length; local++) {
            localByGlobal[subset[local]] = local;
        }
        final int[][] rows = new int[subset.length][];
        for (int local = 0; local < subset.length; local++) {
            final Candidate candidate = candidates.get(subset[local]);
            final ArrayList<Integer> successors = new ArrayList<>();
            for (final ValueId argument : candidate.arguments) {
                final int globalOperand = nodeByValue[argument.index()];
                if (globalOperand >= 0 && localByGlobal[globalOperand] >= 0) {
                    successors.add(localByGlobal[globalOperand]);
                }
            }
            rows[local] = new int[successors.size()];
            for (int index = 0; index < successors.size(); index++) {
                rows[local][index] = successors.get(index);
            }
        }
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(
                DirectedGraph.of(subset.length, 0, rows));
        for (int component = components.componentCount() - 1; component >= 0; component--) {
            final int[] localMembers = components.members(component);
            final int[] globalMembers = new int[localMembers.length];
            for (int index = 0; index < localMembers.length; index++) {
                globalMembers[index] = subset[localMembers[index]];
            }
            destination.addLast(globalMembers);
        }
    }

    /**
     * Stores one parameter's stable identity and incoming argument snapshot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Candidate {

        /**
         * Parameter value represented by the graph node.
         */
        @NotNull
        private final ValueId value;

        /**
         * Resolved incoming arguments in predecessor order.
         */
        @NotNull
        private final List<ValueId> arguments;

        /**
         * Whether a malformed dependency excludes the candidate.
         */
        private boolean excluded;

        /**
         * Creates one initially active candidate.
         *
         * @param value the parameter value
         * @param arguments the resolved incoming arguments
         */
        private Candidate(@NotNull final ValueId value,
                @NotNull final List<ValueId> arguments) {
            this.value = value;
            this.arguments = List.copyOf(arguments);
            this.excluded = false;
        }
    }

    /**
     * Retains initial candidates until malformed dependencies have been excluded.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Collection {

        /**
         * Candidates in ascending block and parameter position order.
         */
        @NotNull
        private final List<Candidate> candidates;

        /**
         * Values excluded because their parameter description is inconsistent.
         */
        @NotNull
        private final boolean[] invalidValue;

        /**
         * Stores the complete collection result.
         *
         * @param candidates the initial ordered candidates
         * @param invalidValue invalid-value markers retained for validation
         */
        private Collection(@NotNull final List<Candidate> candidates,
                @NotNull final boolean[] invalidValue) {
            this.candidates = List.copyOf(candidates);
            this.invalidValue = invalidValue;
        }

        /**
         * Returns candidates that survived malformed-dependency propagation.
         *
         * @return a new immutable ordered list
         */
        @NotNull
        private List<Candidate> activeCandidates() {
            final ArrayList<Candidate> active = new ArrayList<>();
            for (final Candidate candidate : this.candidates) {
                if (!candidate.excluded && !this.invalidValue[candidate.value.index()]) {
                    active.add(candidate);
                }
            }
            return List.copyOf(active);
        }
    }
}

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

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Discovers, validates and analyzes a combinator graph without invoking user functions or using the Java call stack.
 *
 * <p>Every observable order follows pre-order identity discovery. The compiler validates references and kind registries
 * before computing structural nullability, FIRST sets, left recursion and deterministic-choice conflicts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GrammarCompiler {

    /**
     * Empty contextual-guard array shared by analysis seeds.
     */
    private static final Program.Guard[] NO_GUARDS = new Program.Guard[0];

    /**
     * Empty expected label array shared by analysis seeds.
     */
    private static final String[] NO_LABELS = new String[0];

    /**
     * Maximum labels that the core parser retains at one position.
     */
    private static final int EXPECTED_LABEL_CAPACITY = 8;

    /**
     * Prevents utility-class construction.
     */
    private GrammarCompiler() {
        throw new AssertionError("no instances");
    }

    /**
     * Compiles one graph into an immutable execution program.
     *
     * @param vocabulary the grammar vocabulary
     * @param root the root graph node
     * @return the analyzed immutable program
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarDefinitionException if the graph has one or more definition problems
     * @throws IllegalStateException if an internal analysis invariant is violated
     */
    @NotNull
    static Program compile(@NotNull final Vocabulary vocabulary, @NotNull final Node root) {
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(root, "root");
        final Discovery discovery = discover(root);
        validateRegistry(vocabulary.registry(), discovery);
        if (!discovery.problems.isEmpty()) {
            throw new GrammarDefinitionException(discovery.problems);
        }

        final Node[] nodes = discovery.nodes.toArray(Node[]::new);
        final boolean[] nullable = computeNullable(nodes, discovery.indices);
        final List<String> recursionProblems = findLeftRecursion(nodes, discovery.indices, nullable,
                discovery.referenceDefinitions, discovery.referenceNames);
        if (!recursionProblems.isEmpty()) {
            throw new GrammarDefinitionException(recursionProblems);
        }
        final FirstAnalysis first = computeFirst(vocabulary.registry(), nodes, discovery.indices, nullable,
                discovery.referenceDefinitions);
        final List<String> analysisProblems = new ArrayList<>();
        analysisProblems.addAll(findChoiceConflicts(nodes, discovery.indices, first, discovery.owners));
        if (!analysisProblems.isEmpty()) {
            throw new GrammarDefinitionException(analysisProblems);
        }

        final int[] referenceDefinitions = new int[nodes.length];
        Arrays.fill(referenceDefinitions, -1);
        final String[] referenceNames = new String[nodes.length];
        for (int index = 0; index < nodes.length; index++) {
            final Node node = nodes[index];
            if (node instanceof Node.RefNode refNode) {
                final Node definition = discovery.referenceDefinitions.get(refNode);
                if (definition == null) {
                    throw new IllegalStateException("validated reference has no definition");
                }
                referenceDefinitions[index] = requiredIndex(discovery.indices, definition);
                referenceNames[index] = Objects.requireNonNull(discovery.referenceNames.get(refNode));
            }
        }
        final Program.ChoiceDispatch[] dispatch = buildDispatch(nodes, discovery.indices, first);
        final KindSet[] recoveryKinds = buildRecoveryKinds(vocabulary.registry(), first);
        final boolean[] consultsRecovery = computeConsultsRecovery(nodes, discovery.indices,
                discovery.referenceDefinitions);
        return new Program(nodes, discovery.indices, nullable, first.kinds, first.guards, first.expected,
                recoveryKinds, consultsRecovery, dispatch, referenceDefinitions, referenceNames,
                discovery.referenceCount, vocabulary.registry());
    }

    /**
     * Discovers graph identities iteratively and snapshots reference definitions once.
     *
     * @param root the root node
     * @return discovery-order nodes and reference metadata
     */
    @NotNull
    private static Discovery discover(@NotNull final Node root) {
        final Discovery result = new Discovery();
        final ArrayDeque<PendingNode> pending = new ArrayDeque<>();
        pending.push(new PendingNode(root, "root"));
        while (!pending.isEmpty()) {
            final PendingNode item = pending.pop();
            if (result.indices.containsKey(item.node)) {
                continue;
            }
            final int index = result.nodes.size();
            result.indices.put(item.node, index);
            result.nodes.add(item.node);
            result.owners.add(item.owner);

            if (item.node instanceof Node.RefNode refNode) {
                result.referenceCount++;
                final SyntaxRef<?> ref = refNode.ref();
                final String requested = ref.name() == null ? "ref" + result.referenceCount : ref.name();
                final int occurrence = result.nameOccurrences.merge(requested, 1, Integer::sum);
                final String actual = occurrence == 1 ? requested : requested + '#' + occurrence;
                result.referenceNames.put(refNode, actual);
                final Syntax<?> definition = ref.definition();
                if (definition == null) {
                    result.problems.add("reference " + actual + " is never set");
                } else {
                    result.referenceDefinitions.put(refNode, definition.node);
                    pending.push(new PendingNode(definition.node, actual));
                }
                continue;
            }

            final Node[] children = children(item.node);
            for (int child = children.length - 1; child >= 0; child--) {
                pending.push(new PendingNode(children[child], item.owner));
            }
        }
        return result;
    }

    /**
     * Validates every kind identity against the grammar registry, reporting each foreign kind once.
     *
     * @param registry the grammar registry
     * @param discovery the discovered graph
     */
    private static void validateRegistry(@NotNull final KindRegistry registry,
                                         @NotNull final Discovery discovery) {
        final IdentityHashMap<SyntaxKind, Boolean> reported = new IdentityHashMap<>();
        final IdentityHashMap<OperatorTable, Boolean> reportedTables = new IdentityHashMap<>();
        for (final Node node : discovery.nodes) {
            if (node instanceof Node.ExpressionNode expression
                    && expression.table.prefixOperators().registry() != registry
                    && reportedTables.put(expression.table, Boolean.TRUE) == null) {
                discovery.problems.add(
                        "operator table belongs to another kind registry than the grammar's vocabulary");
            }
            for (final SyntaxKind kind : directKinds(node)) {
                if (kind.registry() != registry && reported.put(kind, Boolean.TRUE) == null) {
                    discovery.problems.add("kind " + kind.qualifiedName()
                            + " belongs to another kind registry than the grammar's vocabulary");
                }
            }
        }
    }

    /**
     * Computes structural nullability in iterative dependency post-order.
     *
     * <p>Discovery order is not topological when a later branch reuses a node reached through an earlier branch. Exit
     * actions therefore compute each node only after the children on which its nullability depends.
     *
     * @param nodes discovered nodes
     * @param indices identity indices
     * @return one nullability flag per node
     */
    @NotNull
    private static boolean[] computeNullable(@NotNull final Node[] nodes,
                                             @NotNull final IdentityHashMap<Node, Integer> indices) {
        final boolean[] nullable = new boolean[nodes.length];
        final boolean[] computed = new boolean[nodes.length];
        final ArrayDeque<Integer> pending = new ArrayDeque<>();
        for (int start = 0; start < nodes.length; start++) {
            if (computed[start]) {
                continue;
            }
            pending.push(start);
            while (!pending.isEmpty()) {
                final int encoded = pending.pop();
                if (encoded >= 0) {
                    if (computed[encoded]) {
                        continue;
                    }
                    pending.push(~encoded);
                    switch (nodes[encoded]) {
                        case Node.SequenceNode sequence -> {
                            pending.push(requiredIndex(indices, sequence.right));
                            pending.push(requiredIndex(indices, sequence.left));
                        }
                        case Node.MapNode map -> pending.push(requiredIndex(indices, map.inner));
                        case Node.MarkNode mark -> pending.push(requiredIndex(indices, mark.inner));
                        case Node.LabelNode label -> pending.push(requiredIndex(indices, label.inner));
                        case Node.ExpressionNode ignored -> {
                            // Every expression consumes through its atom or an operator-led operand.
                        }
                        case Node.BetweenNode ignored -> {
                            // Every delimited group consumes through its opening syntax.
                        }
                        default -> {
                            // The remaining shapes have constant structural nullability.
                        }
                    }
                    continue;
                }
                final int index = ~encoded;
                if (computed[index]) {
                    continue;
                }
                nullable[index] = switch (nodes[index]) {
                    case Node.SucceedNode ignored -> true;
                    case Node.OptionNode ignored -> true;
                    case Node.SeparatedNode ignored -> true;
                    case Node.ExpressionNode ignored -> false;
                    case Node.BetweenNode ignored -> false;
                    case Node.RepeatNode repeat -> !repeat.atLeastOne;
                    case Node.SequenceNode sequence -> nullable[requiredIndex(indices, sequence.left)]
                            && nullable[requiredIndex(indices, sequence.right)];
                    case Node.MapNode map -> nullable[requiredIndex(indices, map.inner)];
                    case Node.MarkNode mark -> nullable[requiredIndex(indices, mark.inner)];
                    case Node.LabelNode label -> nullable[requiredIndex(indices, label.inner)];
                    default -> false;
                };
                computed[index] = true;
            }
        }
        return nullable;
    }

    /**
     * Computes FIRST and expected descriptions in one dependency post-order walk.
     *
     * <p>FIRST dependencies are precisely the left edges used for recursion validation. Once left recursion has been
     * rejected, those edges form a directed acyclic graph, so every child analysis is available when its parent runs.
     * This avoids revisiting an entire reference chain once per reference.
     *
     * @param registry the grammar registry
     * @param nodes discovered nodes
     * @param indices identity indices
     * @param nullable structural nullability
     * @param definitions snapshotted reference definitions
     * @return immutable FIRST and expected arrays
     * @throws IllegalStateException if recursion validation missed a FIRST dependency cycle
     */
    @NotNull
    private static FirstAnalysis computeFirst(@NotNull final KindRegistry registry, @NotNull final Node[] nodes,
                                               @NotNull final IdentityHashMap<Node, Integer> indices,
                                               @NotNull final boolean[] nullable,
                                               @NotNull final IdentityHashMap<Node.RefNode, Node> definitions) {
        final KindSet[] kinds = new KindSet[nodes.length];
        final Program.Guard[][] guards = new Program.Guard[nodes.length][];
        final Program.Expected[] expected = new Program.Expected[nodes.length];
        final KindSet empty = KindSet.empty(registry);
        for (int index = 0; index < nodes.length; index++) {
            kinds[index] = empty;
            guards[index] = NO_GUARDS;
            expected[index] = new Program.Expected(empty, NO_LABELS);
        }

        for (final int index : firstPostOrder(nodes, indices, nullable, definitions)) {
            updateAnalysis(index, nodes, registry, indices, nullable, definitions, kinds, guards, expected);
        }
        return new FirstAnalysis(kinds, guards, expected);
    }

    /**
     * Reanalyzes one node and stores changed metadata in the shared arrays.
     *
     * @param index the node index
     * @param nodes discovered nodes
     * @param registry the grammar registry
     * @param indices identity indices
     * @param nullable structural nullability
     * @param definitions reference definitions
     * @param kinds current unguarded FIRST sets
     * @param guards current contextual guards
     * @param expected current expected descriptions
     * @return {@code true} when any stored analysis value changed
     * @throws IllegalStateException if a validated reference has no definition
     */
    private static boolean updateAnalysis(final int index, @NotNull final Node[] nodes,
                                          @NotNull final KindRegistry registry,
                                          @NotNull final IdentityHashMap<Node, Integer> indices,
                                          @NotNull final boolean[] nullable,
                                          @NotNull final IdentityHashMap<Node.RefNode, Node> definitions,
                                          @NotNull final KindSet[] kinds,
                                          @NotNull final Program.Guard[][] guards,
                                          @NotNull final Program.Expected[] expected) {
        final NodeAnalysis update = analyzeNode(nodes[index], registry, indices, nullable,
                definitions, kinds, guards, expected);
        if (kinds[index].equals(update.kinds)
                && Arrays.equals(guards[index], update.guards)
                && expected[index].equals(update.expected)) {
            return false;
        }
        kinds[index] = update.kinds;
        guards[index] = update.guards;
        expected[index] = update.expected;
        return true;
    }

    /**
     * Derives one node's current FIRST and expected description from child arrays.
     *
     * @param node the node to analyze
     * @param registry the grammar registry
     * @param indices identity indices
     * @param nullable structural nullability
     * @param definitions reference definitions
     * @param kinds current unguarded FIRST sets
     * @param guards current contextual guards
     * @param expected current expected descriptions
     * @return the newly derived analysis value
     * @throws IllegalStateException if a validated reference has no definition
     */
    @NotNull
    private static NodeAnalysis analyzeNode(@NotNull final Node node, @NotNull final KindRegistry registry,
                                            @NotNull final IdentityHashMap<Node, Integer> indices,
                                            @NotNull final boolean[] nullable,
                                            @NotNull final IdentityHashMap<Node.RefNode, Node> definitions,
                                            @NotNull final KindSet[] kinds,
                                            @NotNull final Program.Guard[][] guards,
                                            @NotNull final Program.Expected[] expected) {
        final AnalysisAccumulator first = new AnalysisAccumulator(registry);
        final ExpectedAccumulator description = new ExpectedAccumulator(registry);
        switch (node) {
            case Node.TokenNode token -> {
                first.addKind(token.kind);
                description.addKind(token.kind);
            }
            case Node.TextNode text -> {
                first.addKind(text.kind);
                description.addKind(text.kind);
            }
            case Node.ContextualNode contextual -> {
                first.addGuard(new Program.Guard(contextual.identifier.id(), contextual.text));
                description.addLabel('`' + contextual.text + '`');
            }
            case Node.CustomNode custom -> {
                first.addKinds(custom.first);
                description.addKinds(custom.first);
            }
            case Node.SequenceNode sequence -> {
                final int left = requiredIndex(indices, sequence.left);
                addChild(first, description, left, kinds, guards, expected);
                if (nullable[left]) {
                    final int right = requiredIndex(indices, sequence.right);
                    addChild(first, description, right, kinds, guards, expected);
                }
            }
            case Node.ChoiceNode choice -> {
                for (final Node alternative : choice.alternatives) {
                    final int child = requiredIndex(indices, alternative);
                    addChild(first, description, child, kinds, guards, expected);
                }
            }
            case Node.RefNode ref -> {
                final Node definition = definitions.get(ref);
                if (definition == null) {
                    throw new IllegalStateException("validated reference has no definition");
                }
                final int child = requiredIndex(indices, definition);
                addChild(first, description, child, kinds, guards, expected);
            }
            case Node.MapNode map -> addChild(first, description, requiredIndex(indices, map.inner),
                    kinds, guards, expected);
            case Node.MarkNode mark -> addChild(first, description, requiredIndex(indices, mark.inner),
                    kinds, guards, expected);
            case Node.LabelNode label -> {
                final int child = requiredIndex(indices, label.inner);
                first.addKinds(kinds[child]);
                first.addGuards(guards[child]);
                description.addLabel(label.label);
            }
            case Node.OptionNode option -> addChild(first, description, requiredIndex(indices, option.inner),
                    kinds, guards, expected);
            case Node.RepeatNode repeat -> addChild(first, description, requiredIndex(indices, repeat.element),
                    kinds, guards, expected);
            case Node.ExpressionNode expression -> {
                final int atom = requiredIndex(indices, expression.atom);
                first.addKinds(kinds[atom]);
                first.addGuards(guards[atom]);
                first.addKinds(expression.table.prefixOperators());
                final String label = expression.table.operandLabel();
                description.addLabel(label == null ? "expression" : label);
            }
            case Node.BetweenNode between -> addChild(first, description,
                    requiredIndex(indices, between.open), kinds, guards, expected);
            case Node.SeparatedNode separated -> addChild(first, description,
                    requiredIndex(indices, separated.element), kinds, guards, expected);
            case Node.SucceedNode ignored -> {
                // Empty success contributes no FIRST or expected entry.
            }
        }
        return new NodeAnalysis(first.kinds, first.guards(), description.value());
    }

    /**
     * Adds one child's current analysis to both accumulators.
     *
     * @param first FIRST accumulator
     * @param description expected-description accumulator
     * @param child child index
     * @param kinds current FIRST sets
     * @param guards current guards
     * @param expected current expected descriptions
     */
    private static void addChild(@NotNull final AnalysisAccumulator first,
                                 @NotNull final ExpectedAccumulator description, final int child,
                                 @NotNull final KindSet[] kinds, @NotNull final Program.Guard[][] guards,
                                 @NotNull final Program.Expected[] expected) {
        first.addKinds(kinds[child]);
        first.addGuards(guards[child]);
        description.add(expected[child]);
    }

    /**
     * Finds cycles composed only of left edges using iterative depth-first colours.
     *
     * <p>Left-edge arrays are built once per node before traversal. Rebuilding a wide choice's array each time its DFS
     * frame resumes would make an otherwise iterative walk quadratic in the number of alternatives.
     *
     * @param nodes discovered nodes
     * @param indices identity indices
     * @param nullable structural nullability
     * @param definitions reference definitions
     * @param referenceNames deterministic reference names
     * @return left-recursion problems in discovery order
     */
    @NotNull
    private static List<String> findLeftRecursion(@NotNull final Node[] nodes,
            @NotNull final IdentityHashMap<Node, Integer> indices,
            @NotNull final boolean[] nullable,
            @NotNull final IdentityHashMap<Node.RefNode, Node> definitions,
            @NotNull final IdentityHashMap<Node.RefNode, String> referenceNames) {
        final int[][] edgesByNode = new int[nodes.length][];
        for (int index = 0; index < nodes.length; index++) {
            edgesByNode[index] = leftEdges(nodes[index], indices, nullable, definitions);
        }
        final byte[] colours = new byte[nodes.length];
        final int[] stack = new int[nodes.length];
        final int[] nextEdges = new int[nodes.length];
        final LinkedHashSet<String> problems = new LinkedHashSet<>();
        for (int start = 0; start < nodes.length; start++) {
            if (colours[start] != 0) {
                continue;
            }
            int depth = 1;
            stack[0] = start;
            nextEdges[0] = 0;
            colours[start] = 1;
            while (depth > 0) {
                final int current = stack[depth - 1];
                final int[] edges = edgesByNode[current];
                if (nextEdges[depth - 1] >= edges.length) {
                    colours[current] = 2;
                    depth--;
                    continue;
                }
                final int target = edges[nextEdges[depth - 1]++];
                if (colours[target] == 0) {
                    colours[target] = 1;
                    stack[depth] = target;
                    nextEdges[depth] = 0;
                    depth++;
                } else if (colours[target] == 1) {
                    final String problem = cycleProblem(target, stack, depth, nodes, referenceNames);
                    if (problem != null) {
                        problems.add(problem);
                    }
                }
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Formats a grey-edge cycle using only reference names on the active path.
     *
     * @param target the grey target index
     * @param stack active DFS node indices
     * @param depth active stack depth
     * @param nodes discovered nodes
     * @param names reference display names
     * @return a left-recursion problem, or {@code null} for an impossible reference-free cycle
     */
    @Nullable
    private static String cycleProblem(final int target, @NotNull final int[] stack, final int depth,
                                       @NotNull final Node[] nodes,
                                       @NotNull final IdentityHashMap<Node.RefNode, String> names) {
        int start = 0;
        while (start < depth && stack[start] != target) {
            start++;
        }
        final List<String> path = new ArrayList<>();
        for (int index = start; index < depth; index++) {
            if (nodes[stack[index]] instanceof Node.RefNode ref) {
                path.add(Objects.requireNonNull(names.get(ref)));
            }
        }
        if (path.isEmpty()) {
            return null;
        }
        path.add(path.getFirst());
        return "left recursion: " + String.join(" -> ", path);
    }

    /**
     * Returns the left-edge indices for one node.
     *
     * @param node the node to inspect
     * @param indices identity indices
     * @param nullable structural nullability
     * @param definitions reference definitions
     * @return child indices in deterministic order
     */
    @NotNull
    private static int[] leftEdges(@NotNull final Node node,
                                   @NotNull final IdentityHashMap<Node, Integer> indices,
                                   @NotNull final boolean[] nullable,
                                   @NotNull final IdentityHashMap<Node.RefNode, Node> definitions) {
        return switch (node) {
            case Node.SequenceNode sequence -> {
                final int left = requiredIndex(indices, sequence.left);
                yield nullable[left]
                        ? new int[]{left, requiredIndex(indices, sequence.right)} : new int[]{left};
            }
            case Node.ChoiceNode choice -> indicesOf(indices, choice.alternatives);
            case Node.RefNode ref -> new int[]{requiredIndex(indices,
                    Objects.requireNonNull(definitions.get(ref), "reference definition"))};
            case Node.MapNode map -> new int[]{requiredIndex(indices, map.inner)};
            case Node.MarkNode mark -> new int[]{requiredIndex(indices, mark.inner)};
            case Node.LabelNode label -> new int[]{requiredIndex(indices, label.inner)};
            case Node.OptionNode option -> new int[]{requiredIndex(indices, option.inner)};
            case Node.RepeatNode repeat -> new int[]{requiredIndex(indices, repeat.element)};
            case Node.ExpressionNode expression -> new int[]{requiredIndex(indices, expression.atom)};
            case Node.BetweenNode between -> new int[]{requiredIndex(indices, between.open)};
            case Node.SeparatedNode separated -> new int[]{requiredIndex(indices, separated.element)};
            default -> new int[0];
        };
    }

    /**
     * Finds shared deterministic-choice starts after FIRST analysis.
     *
     * @param nodes discovered nodes
     * @param indices identity indices
     * @param first computed FIRST metadata
     * @param owners nearest enclosing reference names or {@code root}
     * @return conflict problems in discovery and pair order
     */
    @NotNull
    private static List<String> findChoiceConflicts(@NotNull final Node[] nodes,
            @NotNull final IdentityHashMap<Node, Integer> indices,
            @NotNull final FirstAnalysis first,
            @NotNull final List<String> owners) {
        final List<String> problems = new ArrayList<>();
        for (int nodeIndex = 0; nodeIndex < nodes.length; nodeIndex++) {
            if (!(nodes[nodeIndex] instanceof Node.ChoiceNode choice) || choice.speculative) {
                continue;
            }
            for (int leftAlternative = 0; leftAlternative < choice.alternatives.length; leftAlternative++) {
                final int left = requiredIndex(indices, choice.alternatives[leftAlternative]);
                for (int rightAlternative = leftAlternative + 1;
                     rightAlternative < choice.alternatives.length; rightAlternative++) {
                    final int right = requiredIndex(indices, choice.alternatives[rightAlternative]);
                    final List<String> shared = sharedStarts(first.kinds[left], first.guards[left],
                            first.kinds[right], first.guards[right]);
                    if (!shared.isEmpty()) {
                        problems.add("in " + owners.get(nodeIndex) + ": anyOf alternatives "
                                + (leftAlternative + 1) + " and " + (rightAlternative + 1)
                                + " can both start with " + boundedItems(shared)
                                + "; use attemptAnyOf or factor out the common prefix");
                    }
                }
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Computes deterministic shared-start display items with kinds before contextual guards.
     *
     * @param leftKinds left unguarded kinds
     * @param leftGuards left contextual guards
     * @param rightKinds right unguarded kinds
     * @param rightGuards right contextual guards
     * @return shared kind displays then shared guard labels
     */
    @NotNull
    private static List<String> sharedStarts(@NotNull final KindSet leftKinds,
                                              @NotNull final Program.Guard[] leftGuards,
                                              @NotNull final KindSet rightKinds,
                                              @NotNull final Program.Guard[] rightGuards) {
        final List<String> shared = new ArrayList<>();
        for (final SyntaxKind kind : leftKinds.toList()) {
            if (rightKinds.containsId(kind.id())) {
                shared.add(kind.display());
            }
        }
        int left = 0;
        int right = 0;
        while (left < leftGuards.length && right < rightGuards.length) {
            final int comparison = leftGuards[left].compareTo(rightGuards[right]);
            if (comparison == 0) {
                shared.add('`' + leftGuards[left].text + '`');
                left++;
                right++;
            } else if (comparison < 0) {
                left++;
            } else {
                right++;
            }
        }
        return shared;
    }

    /**
     * Joins at most eight conflict items and marks a truncated remainder.
     *
     * @param items the ordered shared starts
     * @return the bounded display text
     */
    @NotNull
    private static String boundedItems(@NotNull final List<String> items) {
        final int shown = Math.min(8, items.size());
        final String joined = String.join(", ", items.subList(0, shown));
        return shown == items.size() ? joined : joined + ", ...";
    }

    /**
     * Builds recovery-kind sets from FIRST kinds and contextual source-kind guards.
     *
     * <p>A contextual spelling cannot be represented in a kind set, so its identifier kind is a safe
     * over-approximation for recovery boundaries.
     *
     * @param registry the grammar registry
     * @param first the completed FIRST analysis
     * @return one immutable recovery set per node
     */
    @NotNull
    private static KindSet[] buildRecoveryKinds(@NotNull final KindRegistry registry,
                                                @NotNull final FirstAnalysis first) {
        final KindSet[] result = first.kinds.clone();
        for (int index = 0; index < result.length; index++) {
            if (first.guards[index].length == 0) {
                continue;
            }
            KindSet kinds = result[index];
            for (final Program.Guard guard : first.guards[index]) {
                kinds = kinds.with(registry.kind(guard.kindId));
            }
            result[index] = kinds;
        }
        return result;
    }

    /**
     * Marks nodes whose descendants may consult the parser's active recovery set.
     *
     * <p>The reverse graph includes ordinary child edges and reference-definition edges. An iterative breadth-first
     * walk propagates seed marks to every parent, allowing execution to avoid scopes around subgraphs that cannot
     * observe them.
     *
     * @param nodes discovered nodes
     * @param indices identity indices
     * @param definitions snapshotted reference definitions
     * @return one reachability flag per node
     * @throws IllegalStateException if a validated child is absent from the discovery index
     */
    @NotNull
    private static boolean[] computeConsultsRecovery(@NotNull final Node[] nodes,
            @NotNull final IdentityHashMap<Node, Integer> indices,
            @NotNull final IdentityHashMap<Node.RefNode, Node> definitions) {
        final int[] parentCounts = new int[nodes.length];
        for (final Node node : nodes) {
            for (final Node child : children(node)) {
                parentCounts[requiredIndex(indices, child)]++;
            }
            if (node instanceof Node.RefNode ref) {
                parentCounts[requiredIndex(indices,
                        Objects.requireNonNull(definitions.get(ref), "reference definition"))]++;
            }
        }
        final int[][] parents = new int[nodes.length][];
        for (int index = 0; index < nodes.length; index++) {
            parents[index] = new int[parentCounts[index]];
        }
        final int[] positions = new int[nodes.length];
        for (int parent = 0; parent < nodes.length; parent++) {
            for (final Node child : children(nodes[parent])) {
                final int childIndex = requiredIndex(indices, child);
                parents[childIndex][positions[childIndex]++] = parent;
            }
            if (nodes[parent] instanceof Node.RefNode ref) {
                final int childIndex = requiredIndex(indices,
                        Objects.requireNonNull(definitions.get(ref), "reference definition"));
                parents[childIndex][positions[childIndex]++] = parent;
            }
        }

        final boolean[] result = new boolean[nodes.length];
        final ArrayDeque<Integer> pending = new ArrayDeque<>();
        for (int index = 0; index < nodes.length; index++) {
            if (consultsRecoveryDirectly(nodes[index])) {
                result[index] = true;
                pending.addLast(index);
            }
        }
        while (!pending.isEmpty()) {
            final int child = pending.removeFirst();
            for (final int parent : parents[child]) {
                if (!result[parent]) {
                    result[parent] = true;
                    pending.addLast(parent);
                }
            }
        }
        return result;
    }

    /**
     * Reports whether one node shape directly consults recovery state while executing.
     *
     * @param node the node to classify
     * @return {@code true} for loops, groups, expressions and custom parser functions
     */
    private static boolean consultsRecoveryDirectly(@NotNull final Node node) {
        return node instanceof Node.RepeatNode
                || node instanceof Node.SeparatedNode
                || node instanceof Node.BetweenNode
                || node instanceof Node.ExpressionNode
                || node instanceof Node.CustomNode;
    }

    /**
     * Builds sorted dispatch tables for deterministic choices.
     *
     * @param nodes discovered nodes
     * @param indices identity indices
     * @param first computed FIRST metadata
     * @return one nullable dispatch slot per node
     */
    @NotNull
    private static Program.ChoiceDispatch[] buildDispatch(@NotNull final Node[] nodes,
                                                           @NotNull final IdentityHashMap<Node, Integer> indices,
                                                           @NotNull final FirstAnalysis first) {
        final Program.ChoiceDispatch[] result = new Program.ChoiceDispatch[nodes.length];
        for (int nodeIndex = 0; nodeIndex < nodes.length; nodeIndex++) {
            if (!(nodes[nodeIndex] instanceof Node.ChoiceNode choice) || choice.speculative) {
                continue;
            }
            final List<GuardAlternative> guardEntries = new ArrayList<>();
            final List<KindAlternative> kindEntries = new ArrayList<>();
            for (int alternative = 0; alternative < choice.alternatives.length; alternative++) {
                final int child = requiredIndex(indices, choice.alternatives[alternative]);
                for (final Program.Guard guard : first.guards[child]) {
                    guardEntries.add(new GuardAlternative(guard, alternative));
                }
                for (final SyntaxKind kind : first.kinds[child].toList()) {
                    kindEntries.add(new KindAlternative(kind.id(), alternative));
                }
            }
            guardEntries.sort(Comparator.comparing((GuardAlternative entry) -> entry.guard));
            kindEntries.sort(Comparator.comparingInt((KindAlternative entry) -> entry.kindId));
            final Program.Guard[] guards = new Program.Guard[guardEntries.size()];
            final int[] guardAlternatives = new int[guardEntries.size()];
            for (int index = 0; index < guardEntries.size(); index++) {
                guards[index] = guardEntries.get(index).guard;
                guardAlternatives[index] = guardEntries.get(index).alternative;
            }
            final int[] kindIds = new int[kindEntries.size()];
            final int[] kindAlternatives = new int[kindEntries.size()];
            for (int index = 0; index < kindEntries.size(); index++) {
                kindIds[index] = kindEntries.get(index).kindId;
                kindAlternatives[index] = kindEntries.get(index).alternative;
            }
            result[nodeIndex] = new Program.ChoiceDispatch(guards, guardAlternatives, kindIds, kindAlternatives);
        }
        return result;
    }

    /**
     * Orders FIRST dependencies before their parents after left-recursion validation.
     *
     * <p>The left-edge graph is acyclic at this point. An explicit depth-first stack preserves discovery order while
     * making a missed cycle an internal invariant failure rather than an unbounded compiler traversal.
     *
     * @param nodes discovered nodes
     * @param indices identity indices
     * @param nullable structural nullability
     * @param definitions snapshotted reference definitions
     * @return every node index exactly once in FIRST dependency post-order
     * @throws IllegalStateException if a child was not discovered or a FIRST dependency cycle remains
     */
    @NotNull
    private static int[] firstPostOrder(@NotNull final Node[] nodes,
                                        @NotNull final IdentityHashMap<Node, Integer> indices,
                                        @NotNull final boolean[] nullable,
                                        @NotNull final IdentityHashMap<Node.RefNode, Node> definitions) {
        final int[][] dependencies = new int[nodes.length][];
        for (int index = 0; index < nodes.length; index++) {
            dependencies[index] = leftEdges(nodes[index], indices, nullable, definitions);
        }
        final int[] order = new int[nodes.length];
        final byte[] colours = new byte[nodes.length];
        final int[] stack = new int[nodes.length];
        final int[] nextEdges = new int[nodes.length];
        int count = 0;
        for (int start = 0; start < nodes.length; start++) {
            if (colours[start] != 0) {
                continue;
            }
            int depth = 1;
            stack[0] = start;
            nextEdges[0] = 0;
            colours[start] = 1;
            while (depth > 0) {
                final int node = stack[depth - 1];
                final int[] edges = dependencies[node];
                if (nextEdges[depth - 1] == edges.length) {
                    colours[node] = 2;
                    order[count++] = node;
                    depth--;
                    continue;
                }
                final int child = edges[nextEdges[depth - 1]++];
                if (colours[child] == 0) {
                    colours[child] = 1;
                    stack[depth] = child;
                    nextEdges[depth] = 0;
                    depth++;
                } else if (colours[child] == 1) {
                    throw new IllegalStateException("left-recursion validation missed a FIRST dependency cycle");
                }
            }
        }
        if (count != nodes.length) {
            throw new IllegalStateException("FIRST dependency order omitted grammar nodes");
        }
        return order;
    }

    /**
     * Returns direct child nodes in execution order, excluding reference definitions handled by discovery.
     *
     * @param node the node to inspect
     * @return direct children in left-to-right order
     */
    @NotNull
    private static Node[] children(@NotNull final Node node) {
        return switch (node) {
            case Node.SequenceNode sequence -> new Node[]{sequence.left, sequence.right};
            case Node.MapNode map -> new Node[]{map.inner};
            case Node.MarkNode mark -> new Node[]{mark.inner};
            case Node.LabelNode label -> new Node[]{label.inner};
            case Node.ChoiceNode choice -> choice.alternatives.clone();
            case Node.RepeatNode repeat -> new Node[]{repeat.element};
            case Node.ExpressionNode expression -> new Node[]{expression.atom};
            case Node.BetweenNode between -> new Node[]{between.open, between.inner, between.close};
            case Node.SeparatedNode separated -> new Node[]{separated.element, separated.separator};
            case Node.OptionNode option -> new Node[]{option.inner};
            default -> new Node[0];
        };
    }

    /**
     * Returns kinds retained directly by one node, including all members of a custom FIRST set.
     *
     * @param node the node to inspect
     * @return direct kinds in deterministic order
     */
    @NotNull
    private static List<SyntaxKind> directKinds(@NotNull final Node node) {
        return switch (node) {
            case Node.TokenNode token -> List.of(token.kind);
            case Node.TextNode text -> List.of(text.kind);
            case Node.ContextualNode contextual -> List.of(contextual.identifier, contextual.kind);
            case Node.MarkNode mark -> List.of(mark.kind);
            case Node.CustomNode custom -> custom.first.toList();
            default -> List.of();
        };
    }

    /**
     * Translates a node array to stable discovery indices.
     *
     * @param indices identity indices
     * @param nodes the nodes to translate
     * @return corresponding indices
     */
    @NotNull
    private static int[] indicesOf(@NotNull final IdentityHashMap<Node, Integer> indices,
                                   @NotNull final Node[] nodes) {
        final int[] result = new int[nodes.length];
        for (int index = 0; index < nodes.length; index++) {
            result[index] = requiredIndex(indices, nodes[index]);
        }
        return result;
    }

    /**
     * Looks up one node identity in the discovery index.
     *
     * @param indices identity indices
     * @param node the node identity
     * @return its stable index
     * @throws IllegalStateException if the node was not discovered
     */
    private static int requiredIndex(@NotNull final IdentityHashMap<Node, Integer> indices,
                                     @NotNull final Node node) {
        final Integer index = indices.get(node);
        if (index == null) {
            throw new IllegalStateException("grammar child was not discovered");
        }
        return index;
    }

    /**
     * Holds mutable discovery state confined to one compiler call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Discovery {

        /**
         * Nodes in deterministic discovery order.
         */
        @NotNull
        private final List<Node> nodes = new ArrayList<>();

        /**
         * Identity lookup for discovered nodes.
         */
        @NotNull
        private final IdentityHashMap<Node, Integer> indices = new IdentityHashMap<>();

        /**
         * Nearest enclosing reference name for every node.
         */
        @NotNull
        private final List<String> owners = new ArrayList<>();

        /**
         * Definitions captured once for reference nodes.
         */
        @NotNull
        private final IdentityHashMap<Node.RefNode, Node> referenceDefinitions = new IdentityHashMap<>();

        /**
         * Deterministic display names for reference nodes.
         */
        @NotNull
        private final IdentityHashMap<Node.RefNode, String> referenceNames = new IdentityHashMap<>();

        /**
         * Occurrence counts used to disambiguate caller names.
         */
        @NotNull
        private final Map<String, Integer> nameOccurrences = new LinkedHashMap<>();

        /**
         * Problems found before FIRST analysis.
         */
        @NotNull
        private final List<String> problems = new ArrayList<>();

        /**
         * Total number of discovered references.
         */
        private int referenceCount;

        /**
         * Creates empty compiler-confined discovery state.
         */
        private Discovery() {
        }
    }

    /**
     * Carries one pending discovery edge and its nearest reference owner.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PendingNode {

        /**
         * Child node awaiting discovery.
         */
        @NotNull
        private final Node node;

        /**
         * Nearest enclosing reference name or {@code root}.
         */
        @NotNull
        private final String owner;

        /**
         * Creates a pending discovery item.
         *
         * @param node the child node
         * @param owner the nearest owner
         */
        private PendingNode(@NotNull final Node node, @NotNull final String owner) {
            this.node = node;
            this.owner = owner;
        }
    }

    /**
     * Accumulates FIRST kinds and sorted unique guards without exposing mutation outside one node analysis.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AnalysisAccumulator {

        /**
         * Accumulated immutable kind set.
         */
        @NotNull
        private KindSet kinds;

        /**
         * Sorted contextual guard predicates.
         */
        @NotNull
        private final Set<Program.Guard> guardSet = new TreeSet<>();

        /**
         * Creates an empty accumulator for one registry.
         *
         * @param registry the grammar registry
         */
        private AnalysisAccumulator(@NotNull final KindRegistry registry) {
            this.kinds = KindSet.empty(registry);
        }

        /**
         * Adds one unguarded kind.
         *
         * @param kind the kind to add
         */
        private void addKind(@NotNull final SyntaxKind kind) {
            this.kinds = this.kinds.with(kind);
        }

        /**
         * Adds an immutable kind set.
         *
         * @param additions the kinds to add
         */
        private void addKinds(@NotNull final KindSet additions) {
            this.kinds = this.kinds.union(additions);
        }

        /**
         * Adds one contextual guard.
         *
         * @param guard the guard to add
         */
        private void addGuard(@NotNull final Program.Guard guard) {
            this.guardSet.add(guard);
        }

        /**
         * Adds contextual guards.
         *
         * @param additions the guards to add
         */
        private void addGuards(@NotNull final Program.Guard[] additions) {
            Collections.addAll(this.guardSet, additions);
        }

        /**
         * Returns sorted unique guards.
         *
         * @return a fresh deterministic array
         */
        @NotNull
        private Program.Guard[] guards() {
            return this.guardSet.toArray(Program.Guard[]::new);
        }
    }

    /**
     * Accumulates expected kinds and first-occurrence labels for one node analysis.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExpectedAccumulator {

        /**
         * Accumulated expected kinds.
         */
        @NotNull
        private KindSet kinds;

        /**
         * Ordered unique labels.
         */
        @NotNull
        private final Set<String> labels = new LinkedHashSet<>();

        /**
         * Creates an empty expected-description accumulator.
         *
         * @param registry the grammar registry
         */
        private ExpectedAccumulator(@NotNull final KindRegistry registry) {
            this.kinds = KindSet.empty(registry);
        }

        /**
         * Adds one expected kind.
         *
         * @param kind the kind to add
         */
        private void addKind(@NotNull final SyntaxKind kind) {
            this.kinds = this.kinds.with(kind);
        }

        /**
         * Adds expected kinds.
         *
         * @param additions the kind set to add
         */
        private void addKinds(@NotNull final KindSet additions) {
            this.kinds = this.kinds.union(additions);
        }

        /**
         * Adds one label if it has not occurred already.
         *
         * @param label the label to add
         */
        private void addLabel(@NotNull final String label) {
            if (this.labels.size() < EXPECTED_LABEL_CAPACITY) {
                this.labels.add(label);
            }
        }

        /**
         * Adds a child description in its stable label order up to the parser's retained capacity.
         *
         * @param addition the child description
         */
        private void add(@NotNull final Program.Expected addition) {
            this.addKinds(addition.kinds);
            for (final String label : addition.labels) {
                this.addLabel(label);
            }
        }

        /**
         * Freezes the accumulated expected description.
         *
         * @return an immutable description value
         */
        @NotNull
        private Program.Expected value() {
            return new Program.Expected(this.kinds, this.labels.toArray(String[]::new));
        }
    }

    /**
     * Holds one node's newly derived FIRST and expected metadata.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeAnalysis {

        /**
         * Unguarded FIRST kinds.
         */
        @NotNull
        private final KindSet kinds;

        /**
         * Sorted contextual guards.
         */
        @NotNull
        private final Program.Guard[] guards;

        /**
         * Expected-input description.
         */
        @NotNull
        private final Program.Expected expected;

        /**
         * Creates one derived analysis value.
         *
         * @param kinds unguarded FIRST kinds
         * @param guards sorted contextual guards
         * @param expected expected-input description
         */
        private NodeAnalysis(@NotNull final KindSet kinds, @NotNull final Program.Guard[] guards,
                             @NotNull final Program.Expected expected) {
            this.kinds = kinds;
            this.guards = guards;
            this.expected = expected;
        }
    }

    /**
     * Holds the complete converged FIRST and expected arrays.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FirstAnalysis {

        /**
         * Unguarded FIRST sets.
         */
        @NotNull
        private final KindSet[] kinds;

        /**
         * Contextual FIRST guards.
         */
        @NotNull
        private final Program.Guard[][] guards;

        /**
         * Expected-input descriptions.
         */
        @NotNull
        private final Program.Expected[] expected;

        /**
         * Creates a converged analysis holder.
         *
         * @param kinds unguarded FIRST sets
         * @param guards contextual guards
         * @param expected expected-input descriptions
         */
        private FirstAnalysis(@NotNull final KindSet[] kinds, @NotNull final Program.Guard[][] guards,
                              @NotNull final Program.Expected[] expected) {
            this.kinds = kinds;
            this.guards = guards;
            this.expected = expected;
        }
    }

    /**
     * Pairs one sorted contextual guard with its choice alternative.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GuardAlternative {

        /**
         * Contextual guard key.
         */
        @NotNull
        private final Program.Guard guard;

        /**
         * Zero-based alternative index.
         */
        private final int alternative;

        /**
         * Creates a guarded dispatch entry.
         *
         * @param guard the contextual key
         * @param alternative the alternative index
         */
        private GuardAlternative(@NotNull final Program.Guard guard, final int alternative) {
            this.guard = guard;
            this.alternative = alternative;
        }
    }

    /**
     * Pairs one sorted unguarded kind id with its choice alternative.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class KindAlternative {

        /**
         * Registry-local kind id.
         */
        private final int kindId;

        /**
         * Zero-based alternative index.
         */
        private final int alternative;

        /**
         * Creates an unguarded dispatch entry.
         *
         * @param kindId the registry-local kind id
         * @param alternative the alternative index
         */
        private KindAlternative(final int kindId, final int alternative) {
            this.kindId = kindId;
            this.alternative = alternative;
        }
    }
}

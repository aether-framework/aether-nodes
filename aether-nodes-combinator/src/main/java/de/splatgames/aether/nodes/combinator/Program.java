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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Objects;

/**
 * Stores the immutable analyzed form shared by every execution of one grammar.
 *
 * <p>Node order is deterministic pre-order discovery order. Identity lookup is used only to translate retained child
 * references to those stable indices; the identity map is never iterated into observable output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Program {

    /**
     * Grammar nodes in deterministic discovery order.
     */
    @NotNull
    private final Node[] nodes;

    /**
     * Stable identity-to-index lookup populated before publication.
     */
    @NotNull
    private final IdentityHashMap<Node, Integer> indices;

    /**
     * Structural nullability for every node.
     */
    @NotNull
    private final boolean[] nullable;

    /**
     * Unguarded FIRST kinds for every node.
     */
    @NotNull
    private final KindSet[] firstKinds;

    /**
     * Contextual FIRST guards for every node.
     */
    @NotNull
    private final Guard[][] guards;

    /**
     * Expected-input descriptions for every node.
     */
    @NotNull
    private final Expected[] expected;

    /**
     * Recovery-safe over-approximations of FIRST for every node.
     */
    @NotNull
    private final KindSet[] recoveryKinds;

    /**
     * Whether each node can reach an operation that consults active recovery scopes.
     */
    @NotNull
    private final boolean[] consultsRecovery;

    /**
     * Deterministic-choice dispatch tables, null for other nodes and speculative choices.
     */
    @NotNull
    private final ChoiceDispatch[] dispatch;

    /**
     * Compiled definition index for each reference node, or {@code -1}.
     */
    @NotNull
    private final int[] referenceDefinitions;

    /**
     * Display name for each reference node, null for non-reference nodes.
     */
    @NotNull
    private final String[] referenceNames;

    /**
     * Number of references discovered in the graph.
     */
    private final int referenceCount;

    /**
     * Registry against which every set and kind was validated.
     */
    @NotNull
    private final KindRegistry registry;

    /**
     * Creates an immutable analyzed program from compiler-owned arrays.
     *
     * @param nodes grammar nodes in discovery order
     * @param indices identity lookup for {@code nodes}
     * @param nullable structural nullability
     * @param firstKinds unguarded FIRST sets
     * @param guards contextual FIRST guards
     * @param expected expected-input descriptions
     * @param recoveryKinds recovery-safe FIRST over-approximations
     * @param consultsRecovery recovery-state reachability flags
     * @param dispatch deterministic choice tables
     * @param referenceDefinitions reference definition indices
     * @param referenceNames reference display names
     * @param referenceCount total reference count
     * @param registry the grammar registry
     * @throws NullPointerException if a reference argument is {@code null}
     */
    Program(@NotNull final Node[] nodes, @NotNull final IdentityHashMap<Node, Integer> indices,
            @NotNull final boolean[] nullable, @NotNull final KindSet[] firstKinds,
            @NotNull final Guard[][] guards, @NotNull final Expected[] expected,
            @NotNull final KindSet[] recoveryKinds, @NotNull final boolean[] consultsRecovery,
            @NotNull final ChoiceDispatch[] dispatch, @NotNull final int[] referenceDefinitions,
            @NotNull final String[] referenceNames, final int referenceCount,
            @NotNull final KindRegistry registry) {
        this.nodes = Objects.requireNonNull(nodes, "nodes").clone();
        this.indices = new IdentityHashMap<>(Objects.requireNonNull(indices, "indices"));
        this.nullable = Objects.requireNonNull(nullable, "nullable").clone();
        this.firstKinds = Objects.requireNonNull(firstKinds, "firstKinds").clone();
        this.guards = cloneGuards(Objects.requireNonNull(guards, "guards"));
        this.expected = Objects.requireNonNull(expected, "expected").clone();
        this.recoveryKinds = Objects.requireNonNull(recoveryKinds, "recoveryKinds").clone();
        this.consultsRecovery = Objects.requireNonNull(consultsRecovery, "consultsRecovery").clone();
        this.dispatch = Objects.requireNonNull(dispatch, "dispatch").clone();
        this.referenceDefinitions = Objects.requireNonNull(referenceDefinitions, "referenceDefinitions").clone();
        this.referenceNames = Objects.requireNonNull(referenceNames, "referenceNames").clone();
        this.referenceCount = referenceCount;
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Returns the number of discovered nodes.
     *
     * @return the positive node count
     */
    int size() {
        return this.nodes.length;
    }

    /**
     * Returns a node by stable discovery index.
     *
     * @param index the index from zero through {@link #size()} minus one
     * @return the retained graph node
     * @throws IndexOutOfBoundsException if {@code index} is outside the program
     */
    @NotNull
    Node node(final int index) {
        return this.nodes[index];
    }

    /**
     * Returns the stable discovery index of a retained node.
     *
     * @param node the node identity to translate
     * @return its discovery index
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalStateException if the node is not in this program
     */
    int indexOf(@NotNull final Node node) {
        Objects.requireNonNull(node, "node");
        final Integer index = this.indices.get(node);
        if (index == null) {
            throw new IllegalStateException("grammar node was not discovered");
        }
        return index;
    }

    /**
     * Reports whether a node may succeed without consuming input.
     *
     * @param index the node index
     * @return the structural nullability
     */
    boolean nullable(final int index) {
        return this.nullable[index];
    }

    /**
     * Returns the immutable unguarded FIRST set of a node.
     *
     * @param index the node index
     * @return the unguarded FIRST set
     */
    @NotNull
    KindSet firstKinds(final int index) {
        return this.firstKinds[index];
    }

    /**
     * Returns contextual FIRST guards in deterministic kind-id and text order.
     *
     * @param index the node index
     * @return a compiler-owned array that callers must not mutate
     */
    @NotNull
    Guard[] guards(final int index) {
        return this.guards[index];
    }

    /**
     * Returns the expected-input description of a node.
     *
     * @param index the node index
     * @return the immutable description
     */
    @NotNull
    Expected expected(final int index) {
        return this.expected[index];
    }

    /**
     * Returns a node's recovery-safe FIRST over-approximation.
     *
     * <p>Contextual starts contribute their source identifier kind because a recovery scope cannot encode spelling.
     *
     * @param index the node index
     * @return the immutable registry-bound recovery set
     */
    @NotNull
    KindSet recoveryKinds(final int index) {
        return this.recoveryKinds[index];
    }

    /**
     * Reports whether a node can reach code that consults active recovery scopes.
     *
     * <p>Callers use this analysis to avoid opening semantically invisible parser scopes around unrelated subgraphs.
     *
     * @param index the node index
     * @return {@code true} when recovery state may be observed below the node
     */
    boolean consultsRecovery(final int index) {
        return this.consultsRecovery[index];
    }

    /**
     * Returns a deterministic choice's precomputed dispatch table.
     *
     * @param index the choice node index
     * @return the table, or {@code null} for a speculative choice or non-choice node
     */
    @Nullable
    ChoiceDispatch dispatch(final int index) {
        return this.dispatch[index];
    }

    /**
     * Returns a compiled reference's definition index.
     *
     * @param index the reference node index
     * @return the non-negative definition index
     * @throws IllegalStateException if {@code index} has no compiled definition
     */
    int referenceDefinition(final int index) {
        final int definition = this.referenceDefinitions[index];
        if (definition < 0) {
            throw new IllegalStateException("node " + index + " has no reference definition");
        }
        return definition;
    }

    /**
     * Returns a compiled reference's deterministic display name.
     *
     * @param index the reference node index
     * @return the reference name
     * @throws IllegalStateException if {@code index} is not a reference
     */
    @NotNull
    String referenceName(final int index) {
        final String name = this.referenceNames[index];
        if (name == null) {
            throw new IllegalStateException("node " + index + " is not a reference");
        }
        return name;
    }

    /**
     * Returns the number of references in the graph.
     *
     * @return the non-negative reference count
     */
    int referenceCount() {
        return this.referenceCount;
    }

    /**
     * Returns the grammar's kind registry.
     *
     * @return the validated registry
     */
    @NotNull
    KindRegistry registry() {
        return this.registry;
    }

    /**
     * Clones the outer and inner guard arrays before program publication.
     *
     * @param source the compiler-owned guard matrix
     * @return an independent matrix
     */
    @NotNull
    private static Guard[][] cloneGuards(@NotNull final Guard[][] source) {
        final Guard[][] copy = source.clone();
        for (int index = 0; index < copy.length; index++) {
            copy[index] = copy[index].clone();
        }
        return copy;
    }

    /**
     * Represents one contextual FIRST predicate.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Guard implements Comparable<Guard> {

        /**
         * Registry-local source kind id.
         */
        final int kindId;

        /**
         * Required exact token spelling.
         */
        @NotNull
        final String text;

        /**
         * Creates a contextual guard.
         *
         * @param kindId the registry-local source kind id
         * @param text the exact token spelling
         * @throws NullPointerException if {@code text} is {@code null}
         */
        Guard(final int kindId, @NotNull final String text) {
            this.kindId = kindId;
            this.text = Objects.requireNonNull(text, "text");
        }

        /**
         * Orders guards by kind id and then spelling for deterministic dispatch.
         *
         * @param other the other guard
         * @return the comparison result
         * @throws NullPointerException if {@code other} is {@code null}
         */
        @Override
        public int compareTo(@NotNull final Guard other) {
            Objects.requireNonNull(other, "other");
            final int idOrder = Integer.compare(this.kindId, other.kindId);
            return idOrder != 0 ? idOrder : this.text.compareTo(other.text);
        }

        /**
         * Compares the registry-local predicate values.
         *
         * @param other the candidate object
         * @return {@code true} for the same kind id and spelling
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Guard guard
                    && this.kindId == guard.kindId && this.text.equals(guard.text);
        }

        /**
         * Hashes the predicate without object identity.
         *
         * @return the value hash
         */
        @Override
        public int hashCode() {
            return 31 * this.kindId + this.text.hashCode();
        }

        /**
         * Returns a bounded debug form.
         *
         * @return the kind id and bounded spelling
         */
        @NotNull
        @Override
        public String toString() {
            return "Guard[kindId=" + this.kindId + ", text=" + Node.quote(this.text) + ']';
        }
    }

    /**
     * Stores the expectation kinds and labels recorded when a node is missing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Expected {

        /**
         * Kinds recorded through the core parser's set probe.
         */
        @NotNull
        final KindSet kinds;

        /**
         * Labels recorded in first-occurrence order.
         */
        @NotNull
        final String[] labels;

        /**
         * Creates an immutable expected-input description.
         *
         * @param kinds the expected kind set
         * @param labels the labels in first-occurrence order
         * @throws NullPointerException if an argument is {@code null}
         */
        Expected(@NotNull final KindSet kinds, @NotNull final String[] labels) {
            this.kinds = Objects.requireNonNull(kinds, "kinds");
            this.labels = Objects.requireNonNull(labels, "labels").clone();
        }

        /**
         * Compares deterministic expectation contents.
         *
         * @param other the candidate object
         * @return {@code true} for equal kinds and ordered labels
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Expected expected
                    && this.kinds.equals(expected.kinds) && Arrays.equals(this.labels, expected.labels);
        }

        /**
         * Hashes deterministic expectation contents.
         *
         * @return the value hash
         */
        @Override
        public int hashCode() {
            return 31 * this.kinds.hashCode() + Arrays.hashCode(this.labels);
        }

        /**
         * Returns a bounded count summary.
         *
         * @return the number of kinds and labels
         */
        @NotNull
        @Override
        public String toString() {
            return "Expected[kinds=" + this.kinds.size() + ", labels=" + this.labels.length + ']';
        }
    }

    /**
     * Stores sorted contextual guards and unguarded kind-to-alternative mappings for one deterministic choice.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class ChoiceDispatch {

        /**
         * Guard predicates in kind-id and text order.
         */
        @NotNull
        final Guard[] guards;

        /**
         * Alternative index corresponding to each guard.
         */
        @NotNull
        final int[] guardAlternatives;

        /**
         * Sorted unguarded kind ids.
         */
        @NotNull
        final int[] kindIds;

        /**
         * Alternative index corresponding to each unguarded kind.
         */
        @NotNull
        final int[] kindAlternatives;

        /**
         * Creates an immutable dispatch table.
         *
         * @param guards sorted contextual guards
         * @param guardAlternatives alternatives corresponding to guards
         * @param kindIds sorted unguarded kind ids
         * @param kindAlternatives alternatives corresponding to kind ids
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if corresponding array lengths differ
         */
        ChoiceDispatch(@NotNull final Guard[] guards, @NotNull final int[] guardAlternatives,
                       @NotNull final int[] kindIds, @NotNull final int[] kindAlternatives) {
            Objects.requireNonNull(guards, "guards");
            Objects.requireNonNull(guardAlternatives, "guardAlternatives");
            Objects.requireNonNull(kindIds, "kindIds");
            Objects.requireNonNull(kindAlternatives, "kindAlternatives");
            if (guards.length != guardAlternatives.length || kindIds.length != kindAlternatives.length) {
                throw new IllegalArgumentException("dispatch key and alternative lengths differ");
            }
            this.guards = guards.clone();
            this.guardAlternatives = guardAlternatives.clone();
            this.kindIds = kindIds.clone();
            this.kindAlternatives = kindAlternatives.clone();
        }

        /**
         * Finds the unguarded alternative for a current kind id.
         *
         * @param kindId the current kind id
         * @return the alternative index, or {@code -1} when absent
         */
        int unguardedAlternative(final int kindId) {
            final int position = Arrays.binarySearch(this.kindIds, kindId);
            return position < 0 ? -1 : this.kindAlternatives[position];
        }

        /**
         * Returns a bounded table-size summary.
         *
         * @return the number of guarded and unguarded keys
         */
        @NotNull
        @Override
        public String toString() {
            return "ChoiceDispatch[guards=" + this.guards.length + ", kinds=" + this.kindIds.length + ']';
        }
    }
}

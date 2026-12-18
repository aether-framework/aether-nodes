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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import static de.splatgames.aether.nodes.analysis.unify.TestTypes.BOOL;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.INT;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.list;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.pair;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.var;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the iterative unifier with a small recursive reference on bounded random terms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifierDifferentialTest {

    /**
     * Number of deterministic random cases.
     */
    private static final int CASES = 2_000;

    /**
     * Number of variables available to each case.
     */
    private static final int VARIABLES = 6;

    /**
     * Seed that makes every generated case reproducible.
     */
    private static final long SEED = 0x5A5AL;

    @Test
    @DisplayName("two thousand bounded random terms match the recursive reference")
    void matchesRecursiveReference() {
        final Random random = new Random(SEED);
        for (int caseIndex = 0; caseIndex < CASES; caseIndex++) {
            final UnificationTable<TestTypes.Term> table = UnificationTable.create();
            final InferenceVar[] variables = new InferenceVar[VARIABLES];
            final int[] levels = new int[VARIABLES];
            for (int index = 0; index < variables.length; index++) {
                levels[index] = random.nextInt(8);
                variables[index] = table.newVar(levels[index]);
            }
            final TestTypes.Term left = randomTerm(random, variables, 0, new int[]{30});
            final TestTypes.Term right = randomTerm(random, variables, 0, new int[]{30});
            final Reference reference = new Reference();
            final ReferenceResult expected = reference.unify(left, right);
            final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 4_096);

            final UnifyResult<TestTypes.Term> actual = unifier.unify(left, right);

            assertThat(kind(actual)).as("case %s", caseIndex).isEqualTo(expected.kind());
            if (actual instanceof UnifyResult.Unified<TestTypes.Term>) {
                assertThat(unifier.resolve(left)).as("resolved left in case %s", caseIndex)
                        .isEqualTo(unifier.resolve(right));
            } else {
                for (int index = 0; index < variables.length; index++) {
                    final InferenceVar variable = variables[index];
                    assertThat(table.root(variable)).as("root rollback in case %s", caseIndex).isEqualTo(variable);
                    assertThat(table.isBound(variable)).as("binding rollback in case %s", caseIndex).isFalse();
                    assertThat(table.level(variable)).as("level rollback in case %s", caseIndex)
                            .isEqualTo(levels[index]);
                }
            }
            if (actual instanceof UnifyResult.Mismatch<TestTypes.Term> mismatch) {
                assertThat(mismatch.expected()).as("inner expected in case %s", caseIndex)
                        .isEqualTo(expected.expected());
                assertThat(mismatch.found()).as("inner found in case %s", caseIndex)
                        .isEqualTo(expected.found());
            }
        }
    }

    /**
     * Creates a deterministic term with at most the supplied node allowance.
     *
     * @param random the seeded source
     * @param variables the case variables
     * @param depth the current constructor depth
     * @param remaining one mutable remaining-node counter
     * @return the generated term
     */
    @NotNull
    private static TestTypes.Term randomTerm(@NotNull final Random random,
                                             @NotNull final InferenceVar[] variables,
                                             final int depth, @NotNull final int[] remaining) {
        remaining[0]--;
        if (remaining[0] <= 0 || depth >= 4) {
            return random.nextBoolean() ? INT : var(variables[random.nextInt(variables.length)]);
        }
        return switch (random.nextInt(6)) {
            case 0 -> INT;
            case 1 -> BOOL;
            case 2 -> var(variables[random.nextInt(variables.length)]);
            case 3 -> list(randomTerm(random, variables, depth + 1, remaining));
            default -> pair(randomTerm(random, variables, depth + 1, remaining),
                    randomTerm(random, variables, depth + 1, remaining));
        };
    }

    /**
     * Classifies a production result in the reference vocabulary.
     *
     * @param result the production result
     * @return its success, mismatch or infinite kind
     */
    @NotNull
    private static Kind kind(@NotNull final UnifyResult<TestTypes.Term> result) {
        return switch (result) {
            case UnifyResult.Unified<TestTypes.Term> ignored -> Kind.UNIFIED;
            case UnifyResult.Mismatch<TestTypes.Term> ignored -> Kind.MISMATCH;
            case UnifyResult.InfiniteType<TestTypes.Term> ignored -> Kind.INFINITE;
            case UnifyResult.TooLarge<TestTypes.Term> ignored -> Kind.TOO_LARGE;
        };
    }

    /**
     * Names the bounded reference outcomes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * Successful substitution.
         */
        UNIFIED,

        /**
         * Constructor mismatch.
         */
        MISMATCH,

        /**
         * Occurs-check failure.
         */
        INFINITE,

        /**
         * Production budget exhaustion, never expected for generated cases.
         */
        TOO_LARGE
    }

    /**
     * Carries a reference classification and optional first mismatch.
     *
     * @param kind the outcome class
     * @param expected the substituted inner expected term, or {@code null}
     * @param found the substituted inner found term, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReferenceResult(@NotNull Kind kind, @Nullable TestTypes.Term expected,
                                   @Nullable TestTypes.Term found) {

        /**
         * Validates the mandatory kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ReferenceResult {
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Implements a recursive substitution-map oracle for small generated terms only.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reference {

        /**
         * Current substitution by canonical variable index.
         */
        @NotNull
        private final Map<Integer, TestTypes.Term> bindings = new HashMap<>();

        /**
         * Reference union-find parents.
         */
        @NotNull
        private final int[] parent = new int[VARIABLES];

        /**
         * Reference union-find ranks.
         */
        @NotNull
        private final int[] rank = new int[VARIABLES];

        /**
         * Creates an empty reference substitution with singleton variable classes.
         */
        Reference() {
            for (int index = 0; index < this.parent.length; index++) {
                this.parent[index] = index;
            }
        }

        /**
         * Unifies two small terms in source order.
         *
         * @param expected the expected term
         * @param found the found term
         * @return the first reference outcome
         */
        @NotNull
        ReferenceResult unify(@NotNull final TestTypes.Term expected, @NotNull final TestTypes.Term found) {
            final TestTypes.Term left = this.deref(expected);
            final TestTypes.Term right = this.deref(found);
            if (left.equals(right)) {
                return new ReferenceResult(Kind.UNIFIED, null, null);
            }
            if (left.variable() != null && right.variable() != null) {
                this.union(left.variable().index(), right.variable().index());
                return new ReferenceResult(Kind.UNIFIED, null, null);
            }
            if (left.variable() != null) {
                if (this.occurs(left.variable(), right)) {
                    return new ReferenceResult(Kind.INFINITE, null, null);
                }
                this.bindings.put(this.find(left.variable().index()), right);
                return new ReferenceResult(Kind.UNIFIED, null, null);
            }
            if (right.variable() != null) {
                if (this.occurs(right.variable(), left)) {
                    return new ReferenceResult(Kind.INFINITE, null, null);
                }
                this.bindings.put(this.find(right.variable().index()), left);
                return new ReferenceResult(Kind.UNIFIED, null, null);
            }
            if (!left.head().equals(right.head()) || left.args().size() != right.args().size()) {
                return new ReferenceResult(Kind.MISMATCH, this.substitute(left), this.substitute(right));
            }
            for (int index = 0; index < left.args().size(); index++) {
                final ReferenceResult child = this.unify(left.args().get(index), right.args().get(index));
                if (child.kind() != Kind.UNIFIED) {
                    return child;
                }
            }
            return new ReferenceResult(Kind.UNIFIED, null, null);
        }

        /**
         * Follows direct variable substitutions.
         *
         * @param term the term to dereference
         * @return an unbound variable or structural term
         */
        @NotNull
        private TestTypes.Term deref(@NotNull final TestTypes.Term term) {
            TestTypes.Term current = term;
            while (current.variable() != null) {
                final int root = this.find(current.variable().index());
                final TestTypes.Term binding = this.bindings.get(root);
                if (binding == null) {
                    return var(new InferenceVar(root));
                }
                current = binding;
            }
            return current;
        }

        /**
         * Finds and compresses one reference representative.
         *
         * @param variable the variable index
         * @return its canonical root
         */
        private int find(final int variable) {
            int root = variable;
            while (this.parent[root] != root) {
                root = this.parent[root];
            }
            int current = variable;
            while (this.parent[current] != current) {
                final int next = this.parent[current];
                this.parent[current] = root;
                current = next;
            }
            return root;
        }

        /**
         * Merges two unbound reference classes with the production rank rule.
         *
         * @param a the first canonical variable index
         * @param b the second canonical variable index
         */
        private void union(final int a, final int b) {
            final int aRoot = this.find(a);
            final int bRoot = this.find(b);
            if (aRoot == bRoot) {
                return;
            }
            if (this.rank[aRoot] >= this.rank[bRoot]) {
                this.parent[bRoot] = aRoot;
                if (this.rank[aRoot] == this.rank[bRoot]) {
                    this.rank[aRoot]++;
                }
            } else {
                this.parent[aRoot] = bRoot;
            }
        }

        /**
         * Checks whether a variable occurs after current substitutions.
         *
         * @param variable the sought variable
         * @param term the small term to inspect
         * @return whether the variable occurs
         */
        private boolean occurs(@NotNull final InferenceVar variable, @NotNull final TestTypes.Term term) {
            final TestTypes.Term resolved = this.deref(term);
            if (resolved.variable() != null) {
                return resolved.variable().equals(variable);
            }
            for (final TestTypes.Term child : resolved.args()) {
                if (this.occurs(variable, child)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Applies the current substitution recursively to a small term.
         *
         * @param term the term to substitute
         * @return its structural substitution
         */
        @NotNull
        private TestTypes.Term substitute(@NotNull final TestTypes.Term term) {
            final TestTypes.Term resolved = this.deref(term);
            if (resolved.variable() != null || resolved.args().isEmpty()) {
                return resolved;
            }
            final TestTypes.Term[] children = new TestTypes.Term[resolved.args().size()];
            for (int index = 0; index < children.length; index++) {
                children[index] = this.substitute(resolved.args().get(index));
            }
            return TestTypes.Term.node(resolved.head(), children);
        }
    }
}

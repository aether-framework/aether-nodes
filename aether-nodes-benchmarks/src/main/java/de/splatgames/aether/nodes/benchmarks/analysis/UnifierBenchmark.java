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

package de.splatgames.aether.nodes.benchmarks.analysis;

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.TableSnapshot;
import de.splatgames.aether.nodes.analysis.unify.TypeStructure;
import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures union-find mutation, structural unification and memoised shared resolution.
 *
 * <p>The full union-find case allocates one million variables, unions a chain and finds every root. The structural
 * case unifies two equal binary terms of depth 16 with inference variables at their leaves. The shared-resolution case
 * builds 20 top-down duplicated bindings whose expanded tree would be exponential without per-root memoisation. The
 * {@link #snapshot} parameter measures normal mutation against undo-logged mutation and rollback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(org.openjdk.jmh.annotations.Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class UnifierBenchmark {

    /**
     * Full benchmark variable count.
     */
    private static final int VARIABLE_COUNT = 1_000_000;

    /**
     * Full benchmark equal binary-term depth.
     */
    private static final int TERM_DEPTH = 16;

    /**
     * Full benchmark duplicated-binding depth.
     */
    private static final int SHARED_DEPTH = 20;

    /**
     * Shared immutable term-structure callbacks.
     */
    @NotNull
    private static final BenchmarkStructure STRUCTURE = new BenchmarkStructure();

    /**
     * Shared integer leaf.
     */
    @NotNull
    private static final BenchmarkType INT = new BenchmarkType(null, "Int", List.of());

    /**
     * Whether each invocation opens an outer rollback snapshot.
     */
    @Param({"false", "true"})
    public boolean snapshot;

    /**
     * Variable count selected for this state.
     */
    private final int variableCount;

    /**
     * Equal binary-term depth selected for this state.
     */
    private final int termDepth;

    /**
     * Duplicated-binding depth selected for this state.
     */
    private final int sharedDepth;

    /**
     * Creates the full JMH benchmark state.
     */
    public UnifierBenchmark() {
        this(VARIABLE_COUNT, TERM_DEPTH, SHARED_DEPTH);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param variableCount the positive union-find variable count
     * @param termDepth the positive binary-term depth
     * @param sharedDepth the positive duplicated-binding depth
     * @throws IllegalArgumentException if a size is not positive
     */
    UnifierBenchmark(final int variableCount, final int termDepth, final int sharedDepth) {
        requirePositive(variableCount, "variableCount");
        requirePositive(termDepth, "termDepth");
        requirePositive(sharedDepth, "sharedDepth");
        this.variableCount = variableCount;
        this.termDepth = termDepth;
        this.sharedDepth = sharedDepth;
    }

    /**
     * Allocates, unions and finds every variable, optionally under one rollback scope.
     *
     * @return the configured variable count plus the root-index checksum
     */
    @Benchmark
    public long unionFind() {
        final UnificationTable<BenchmarkType> table = UnificationTable.create();
        final TableSnapshot outer = this.snapshot ? table.snapshot() : null;
        final InferenceVar[] variables = new InferenceVar[this.variableCount];
        for (int index = 0; index < variables.length; index++) {
            variables[index] = table.newVar(0);
        }
        for (int index = 1; index < variables.length; index++) {
            table.union(variables[index - 1], variables[index]);
        }
        long checksum = table.size();
        for (final InferenceVar variable : variables) {
            checksum += table.root(variable).index();
        }
        if (outer != null) {
            table.rollbackTo(outer);
        }
        return checksum;
    }

    /**
     * Builds and unifies two equal binary terms with fresh variables at every leaf.
     *
     * @return a successful unification result
     */
    @NotNull
    @Benchmark
    public UnifyResult<BenchmarkType> unifyTerms() {
        final UnificationTable<BenchmarkType> table = UnificationTable.create();
        final TableSnapshot outer = this.snapshot ? table.snapshot() : null;
        final BenchmarkType left = binary(table, this.termDepth);
        final BenchmarkType right = binary(table, this.termDepth);
        final UnifyResult<BenchmarkType> result = Unifier.of(table, STRUCTURE).unify(left, right);
        if (outer != null) {
            table.rollbackTo(outer);
        }
        return result;
    }

    /**
     * Resolves a duplicated top-down binding chain into a shared DAG.
     *
     * @return the number of duplicated pair levels in the resolved result
     * @throws IllegalStateException if resolution does not preserve sharing between duplicated children
     */
    @Benchmark
    public int resolveShared() {
        final UnificationTable<BenchmarkType> table = UnificationTable.create();
        final TableSnapshot outer = this.snapshot ? table.snapshot() : null;
        final InferenceVar[] variables = new InferenceVar[this.sharedDepth + 1];
        for (int index = 0; index < variables.length; index++) {
            variables[index] = table.newVar(0);
        }
        for (int index = 0; index < this.sharedDepth; index++) {
            final BenchmarkType child = STRUCTURE.fromVariable(variables[index + 1]);
            table.bind(variables[index], new BenchmarkType(null, "Pair", List.of(child, child)));
        }
        table.bind(variables[this.sharedDepth], INT);
        final BenchmarkType resolved = Unifier.of(table, STRUCTURE).resolve(STRUCTURE.fromVariable(variables[0]));
        int depth = 0;
        BenchmarkType current = resolved;
        while (!current.args().isEmpty()) {
            if (current.args().get(0) != current.args().get(1)) {
                throw new IllegalStateException("resolved duplicated children are not shared");
            }
            current = current.args().get(0);
            depth++;
        }
        if (outer != null) {
            table.rollbackTo(outer);
        }
        return depth;
    }

    /**
     * Builds a full binary term recursively; benchmark depth is fixed and small.
     *
     * @param table the table that creates leaf variables
     * @param depth the positive remaining constructor depth
     * @return a full binary term
     */
    @NotNull
    private static BenchmarkType binary(@NotNull final UnificationTable<BenchmarkType> table, final int depth) {
        if (depth == 0) {
            return STRUCTURE.fromVariable(table.newVar(0));
        }
        return new BenchmarkType(null, "Pair", List.of(binary(table, depth - 1), binary(table, depth - 1)));
    }

    /**
     * Rejects a non-positive smoke-test size.
     *
     * @param value the supplied size
     * @param name the parameter name
     * @throws IllegalArgumentException if {@code value} is not positive
     */
    private static void requirePositive(final int value, @NotNull final String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }

    /**
     * Represents one benchmark variable, leaf or binary constructor.
     *
     * @param variable the represented variable, or {@code null}
     * @param head the structural name
     * @param args the ordered children
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BenchmarkType(@Nullable InferenceVar variable, @NotNull String head,
                                 @NotNull @Unmodifiable List<BenchmarkType> args) {

        /**
         * Copies and validates benchmark components.
         *
         * @throws NullPointerException if {@code head}, {@code args} or a child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private BenchmarkType {
            Objects.requireNonNull(head, "head");
            args = List.copyOf(args);
        }
    }

    /**
     * Exposes benchmark terms to the production unifier.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BenchmarkStructure implements TypeStructure<BenchmarkType> {

        /**
         * Creates the stateless benchmark structure.
         */
        private BenchmarkStructure() {
        }

        /**
         * Recognises benchmark variable terms.
         *
         * @param type the term to inspect
         * @return its variable, or {@code null}
         */
        @Nullable
        @Override
        public InferenceVar asVariable(@NotNull final BenchmarkType type) {
            return type.variable();
        }

        /**
         * Creates a benchmark variable term.
         *
         * @param variable the represented handle
         * @return the variable term
         */
        @NotNull
        @Override
        public BenchmarkType fromVariable(@NotNull final InferenceVar variable) {
            return new BenchmarkType(variable, "", List.of());
        }

        /**
         * Compares constructor names and arities.
         *
         * @param a the first term
         * @param b the second term
         * @return whether both structural shapes match
         */
        @Override
        public boolean sameShape(@NotNull final BenchmarkType a, @NotNull final BenchmarkType b) {
            return a.head().equals(b.head()) && a.args().size() == b.args().size();
        }

        /**
         * Returns benchmark child count.
         *
         * @param type the structural term
         * @return its arity
         */
        @Override
        public int arity(@NotNull final BenchmarkType type) {
            return type.args().size();
        }

        /**
         * Reads one benchmark child.
         *
         * @param type the parent term
         * @param index the child index
         * @return the indexed child
         */
        @NotNull
        @Override
        public BenchmarkType child(@NotNull final BenchmarkType type, final int index) {
            return type.args().get(index);
        }

        /**
         * Rebuilds a benchmark constructor.
         *
         * @param type the original term
         * @param children the replacement children
         * @return the rebuilt term
         */
        @NotNull
        @Override
        public BenchmarkType withChildren(@NotNull final BenchmarkType type,
                                          @NotNull @Unmodifiable final List<BenchmarkType> children) {
            return new BenchmarkType(null, type.head(), children);
        }
    }
}

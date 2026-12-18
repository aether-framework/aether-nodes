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

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.analysis.unify.TestTypes.BOOL;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.INT;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.list;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.pair;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.var;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Replays and fuzzes bounded table and unification operation streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifierFuzzTest {

    /**
     * Maximum operations decoded from one input.
     */
    private static final int MAX_OPERATIONS = 16;

    /**
     * Maximum variables retained by the decoder.
     */
    private static final int MAX_VARIABLES = 8;

    /**
     * Eight 24-node bindings plus one 24-node query need at most 216 visits; 256 covers their variable hops.
     */
    private static final int MAX_QUERY_NODES = 256;

    @FuzzTest
    @DisplayName("decoded unification streams preserve success equality and failure atomicity")
    void fuzzUnify(@NotNull final byte[] data) {
        run(data);
    }

    @Test
    @DisplayName("committed seeds reach empty, mismatch, infinite, snapshot, limit and decoded stream shapes")
    void seedsDecodeToTheirShapes() throws IOException {
        assertThat(run(new byte[]{0})).isEqualTo(Shape.EMPTY);
        assertThat(run(new byte[]{1})).isEqualTo(Shape.MISMATCH);
        assertThat(run(new byte[]{2})).isEqualTo(Shape.INFINITE);
        assertThat(run(new byte[]{3})).isEqualTo(Shape.SNAPSHOTS);
        assertThat(run(new byte[]{4})).isEqualTo(Shape.TOO_LARGE);
        assertThat(run(readSeed("random"))).isEqualTo(Shape.RANDOM);
    }

    /**
     * Reads one committed fuzz seed from the class path.
     *
     * @param name the seed file name
     * @return the exact seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) throws IOException {
        final String resource = "UnifierFuzzTestInputs/fuzzUnify/" + name;
        try (InputStream input = Objects.requireNonNull(
                UnifierFuzzTest.class.getResourceAsStream(resource), "missing seed " + name)) {
            return input.readAllBytes();
        }
    }

    /**
     * Runs one front-to-back byte stream.
     *
     * @param data the raw fuzz bytes
     * @return the distinguished seed shape or the random-stream marker
     */
    @NotNull
    private static Shape run(@NotNull final byte[] data) {
        if (data.length == 0 || Byte.toUnsignedInt(data[0]) == 0) {
            return Shape.EMPTY;
        }
        return switch (Byte.toUnsignedInt(data[0])) {
            case 1 -> runMismatchSeed();
            case 2 -> runInfiniteSeed();
            case 3 -> runSnapshotSeed();
            case 4 -> runTooLargeSeed();
            default -> runRandomStream(data);
        };
    }

    /**
     * Runs the first-conflict seed.
     *
     * @return the mismatch marker
     */
    @NotNull
    private static Shape runMismatchSeed() {
        final Unifier<TestTypes.Term> unifier = Unifier.of(
                UnificationTable.create(), new TestTypes.TermStructure(), 64);
        assertThat(unifier.unify(INT, BOOL)).isInstanceOf(UnifyResult.Mismatch.class);
        return Shape.MISMATCH;
    }

    /**
     * Runs the occurs-check seed.
     *
     * @return the infinite marker
     */
    @NotNull
    private static Shape runInfiniteSeed() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 64);
        assertThat(unifier.unify(var(variable), list(var(variable))))
                .isInstanceOf(UnifyResult.InfiniteType.class);
        assertThat(table.isBound(variable)).isFalse();
        return Shape.INFINITE;
    }

    /**
     * Runs nested commit and rollback operations.
     *
     * @return the snapshot marker
     */
    @NotNull
    private static Shape runSnapshotSeed() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TableSnapshot outer = table.snapshot();
        final TableSnapshot inner = table.snapshot();
        table.bind(variable, INT);
        table.commit(inner);
        table.rollbackTo(outer);
        assertThat(table.isBound(variable)).isFalse();
        return Shape.SNAPSHOTS;
    }

    /**
     * Runs exact pair-limit exhaustion.
     *
     * @return the size-limit marker
     */
    @NotNull
    private static Shape runTooLargeSeed() {
        final TestTypes.Term left = pair(TestTypes.Term.leaf("Int"), TestTypes.Term.leaf("Int"));
        final TestTypes.Term right = pair(TestTypes.Term.leaf("Int"), TestTypes.Term.leaf("Int"));
        final Unifier<TestTypes.Term> unifier = Unifier.of(
                UnificationTable.create(), new TestTypes.TermStructure(), 2);
        assertThat(unifier.unify(left, right)).isEqualTo(new UnifyResult.TooLarge<>(2));
        return Shape.TOO_LARGE;
    }

    /**
     * Decodes at most sixteen safe operations from the remaining bytes.
     *
     * @param data the front-to-back byte sequence
     * @return the random-stream marker
     */
    @NotNull
    private static Shape runRandomStream(@NotNull final byte[] data) {
        final Cursor cursor = new Cursor(data, 1);
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final ArrayList<InferenceVar> variables = new ArrayList<>();
        final ArrayList<TableSnapshot> snapshots = new ArrayList<>();
        final int initialVariables = 1 + cursor.next(4);
        for (int index = 0; index < initialVariables; index++) {
            variables.add(table.newVar(cursor.next(8)));
        }
        final TestTypes.TermStructure structure = new TestTypes.TermStructure();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure, 64 + cursor.next(4_033));
        final Unifier<TestTypes.Term> queryUnifier = Unifier.of(table, structure, MAX_QUERY_NODES);
        final int operations = Math.min(MAX_OPERATIONS, cursor.remaining());
        for (int operation = 0; operation < operations; operation++) {
            switch (cursor.next(6)) {
                case 0 -> {
                    if (variables.size() < MAX_VARIABLES) {
                        variables.add(table.newVar(cursor.next(8)));
                    }
                }
                case 1 -> {
                    final TestTypes.Term left = decodeTerm(cursor, variables, 0, new int[]{24});
                    final TestTypes.Term right = decodeTerm(cursor, variables, 0, new int[]{24});
                    final State before = State.capture(table, variables);
                    final UnifyResult<TestTypes.Term> result = unifier.unify(left, right);
                    if (result.isUnified()) {
                        assertThat(queryUnifier.resolve(left)).isEqualTo(queryUnifier.resolve(right));
                    } else {
                        assertThat(State.capture(table, variables)).isEqualTo(before);
                    }
                }
                case 2 -> snapshots.add(table.snapshot());
                case 3 -> {
                    if (!snapshots.isEmpty()) {
                        table.rollbackTo(snapshots.removeLast());
                        trimVariables(variables, table.size());
                    }
                }
                case 4 -> {
                    if (!snapshots.isEmpty()) {
                        table.commit(snapshots.removeLast());
                    }
                }
                default -> queryUnifier.resolve(decodeTerm(cursor, variables, 0, new int[]{24}));
            }
        }
        while (!snapshots.isEmpty()) {
            table.rollbackTo(snapshots.removeLast());
            trimVariables(variables, table.size());
        }
        return Shape.RANDOM;
    }

    /**
     * Decodes one bounded term without reading from the end of the input.
     *
     * @param cursor the front-to-back cursor
     * @param variables the currently valid variables
     * @param depth the current constructor depth
     * @param remaining one mutable node allowance
     * @return the decoded term
     */
    @NotNull
    private static TestTypes.Term decodeTerm(@NotNull final Cursor cursor,
                                             @NotNull final List<InferenceVar> variables,
                                             final int depth, @NotNull final int[] remaining) {
        remaining[0]--;
        if (remaining[0] <= 0 || depth >= 4) {
            return INT;
        }
        return switch (cursor.next(5)) {
            case 0 -> INT;
            case 1 -> BOOL;
            case 2 -> var(variables.get(cursor.next(variables.size())));
            case 3 -> list(decodeTerm(cursor, variables, depth + 1, remaining));
            default -> pair(decodeTerm(cursor, variables, depth + 1, remaining),
                    decodeTerm(cursor, variables, depth + 1, remaining));
        };
    }

    /**
     * Removes handles whose speculative allocations were rolled back.
     *
     * @param variables the mutable handle list
     * @param size the current table size
     */
    private static void trimVariables(@NotNull final ArrayList<InferenceVar> variables, final int size) {
        while (variables.size() > size) {
            variables.removeLast();
        }
    }

    /**
     * Names seed and arbitrary-stream paths.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {

        /**
         * Empty or zero-prefixed input.
         */
        EMPTY,

        /**
         * Constructor mismatch seed.
         */
        MISMATCH,

        /**
         * Occurs-check seed.
         */
        INFINITE,

        /**
         * Nested snapshot seed.
         */
        SNAPSHOTS,

        /**
         * Node-limit seed.
         */
        TOO_LARGE,

        /**
         * Arbitrary operation stream.
         */
        RANDOM
    }

    /**
     * Reads unsigned bytes in front-to-back order and returns zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Input bytes.
         */
        @NotNull
        private final byte[] data;

        /**
         * Next unread offset.
         */
        private int offset;

        /**
         * Creates a cursor at a specified offset.
         *
         * @param data the immutable-by-convention fuzz input
         * @param offset the first unread index
         */
        Cursor(@NotNull final byte[] data, final int offset) {
            this.data = data;
            this.offset = offset;
        }

        /**
         * Returns the number of unread bytes.
         *
         * @return the non-negative remainder
         */
        int remaining() {
            return this.data.length - this.offset;
        }

        /**
         * Consumes one unsigned byte modulo a positive bound.
         *
         * @param bound the positive exclusive bound
         * @return a value from zero to {@code bound - 1}
         */
        int next(final int bound) {
            if (this.offset >= this.data.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.data[this.offset++]) % bound;
        }
    }

    /**
     * Captures roots, levels and bindings for failure-atomicity comparison.
     *
     * @param roots canonical roots in variable-list order
     * @param levels representative levels in variable-list order
     * @param values representative bindings in variable-list order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record State(@NotNull List<InferenceVar> roots, @NotNull List<Integer> levels,
                         @NotNull List<TestTypes.Term> values) {

        /**
         * Copies captured lists.
         *
         * @throws NullPointerException if a list or element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private State {
            roots = List.copyOf(roots);
            levels = List.copyOf(levels);
            values = List.copyOf(values);
        }

        /**
         * Captures the current semantic state; null bindings use a stable sentinel leaf.
         *
         * @param table the table to inspect
         * @param variables the valid handles
         * @return an immutable state value
         */
        @NotNull
        static State capture(@NotNull final UnificationTable<TestTypes.Term> table,
                             @NotNull final List<InferenceVar> variables) {
            final ArrayList<InferenceVar> roots = new ArrayList<>(variables.size());
            final ArrayList<Integer> levels = new ArrayList<>(variables.size());
            final ArrayList<TestTypes.Term> values = new ArrayList<>(variables.size());
            final TestTypes.Term unbound = TestTypes.Term.leaf("<unbound>");
            for (final InferenceVar variable : variables) {
                roots.add(table.root(variable));
                levels.add(table.level(variable));
                values.add(Objects.requireNonNullElse(table.value(variable), unbound));
            }
            return new State(roots, levels, values);
        }
    }
}

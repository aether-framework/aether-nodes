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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static de.splatgames.aether.nodes.analysis.unify.TestTypes.BOOL;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.ERR;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.INT;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.list;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.pair;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.var;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded atomic unification, resolution, occurs checks and levels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifierTest {

    @Test
    @DisplayName("an occurs-check failure reports the canonical variable and rolls back")
    void reportsInfiniteTypeAtomically() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(4);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());
        final TestTypes.Term recursive = list(var(variable));

        final UnifyResult<TestTypes.Term> result = unifier.unify(var(variable), recursive);

        assertAll(
                () -> assertThat(result).isEqualTo(new UnifyResult.InfiniteType<>(var(variable), recursive)),
                () -> assertThat(table.isBound(variable)).isFalse(),
                () -> assertThat(table.openSnapshots()).isZero(),
                () -> assertThat(table.size()).isEqualTo(1));
    }

    @Test
    @DisplayName("the first left-to-right mismatch wins before later variables are visited")
    void reportsFirstMismatchInSourceOrder() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());
        final TestTypes.Term expected = pair(INT, var(variable));
        final TestTypes.Term found = pair(BOOL, INT);

        final UnifyResult<TestTypes.Term> result = unifier.unify(expected, found);

        assertAll(
                () -> assertThat(result).isEqualTo(new UnifyResult.Mismatch<>(INT, BOOL, expected, found)),
                () -> assertThat(table.isBound(variable)).isFalse());
    }

    @Test
    @DisplayName("a mismatch captures conflict-time substitutions before rollback")
    void capturesConflictTimeOperands() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());
        final TestTypes.Term expected = pair(var(variable), var(variable));
        final TestTypes.Term found = pair(INT, BOOL);

        final UnifyResult<TestTypes.Term> result = unifier.unify(expected, found);

        assertAll(
                () -> assertThat(result).isEqualTo(new UnifyResult.Mismatch<>(
                        INT, BOOL, pair(INT, INT), found)),
                () -> assertThat(table.isBound(variable)).isFalse());
    }

    @Test
    @DisplayName("error terms skip only their own pair while other children continue")
    void treatsErrorsAsPoisonLeaves() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        final UnifyResult<TestTypes.Term> top = unifier.unify(ERR, INT);
        final UnifyResult<TestTypes.Term> nested = unifier.unify(pair(ERR, var(variable)), pair(INT, BOOL));

        assertAll(
                () -> assertThat(top).isInstanceOf(UnifyResult.Unified.class),
                () -> assertThat(nested).isInstanceOf(UnifyResult.Unified.class),
                () -> assertThat(table.value(variable)).isEqualTo(BOOL));
    }

    @Test
    @DisplayName("the pair budget accepts exactly the limit and rejects one fewer")
    void enforcesExactPairBudget() {
        final TestTypes.Term left = pair(TestTypes.Term.leaf("Int"), TestTypes.Term.leaf("Int"));
        final TestTypes.Term right = pair(TestTypes.Term.leaf("Int"), TestTypes.Term.leaf("Int"));
        final UnificationTable<TestTypes.Term> enoughTable = UnificationTable.create();
        final UnificationTable<TestTypes.Term> shortTable = UnificationTable.create();

        final UnifyResult<TestTypes.Term> enough = Unifier.of(
                enoughTable, new TestTypes.TermStructure(), 3).unify(left, right);
        final UnifyResult<TestTypes.Term> shortResult = Unifier.of(
                shortTable, new TestTypes.TermStructure(), 2).unify(left, right);

        assertAll(
                () -> assertThat(enough).isInstanceOf(UnifyResult.Unified.class),
                () -> assertThat(shortResult).isEqualTo(new UnifyResult.TooLarge<>(2)));
    }

    @Test
    @DisplayName("the occurs budget includes the outer pair and every visited target node")
    void enforcesExactOccursBudget() {
        final UnificationTable<TestTypes.Term> enoughTable = UnificationTable.create();
        final InferenceVar enoughVar = enoughTable.newVar(0);
        final TestTypes.Term enoughTarget = pair(TestTypes.Term.leaf("Int"), TestTypes.Term.leaf("Int"));
        final UnificationTable<TestTypes.Term> shortTable = UnificationTable.create();
        final InferenceVar shortVar = shortTable.newVar(0);
        final TestTypes.Term shortTarget = pair(TestTypes.Term.leaf("Int"), TestTypes.Term.leaf("Int"));

        final UnifyResult<TestTypes.Term> enough = Unifier.of(
                enoughTable, new TestTypes.TermStructure(), 4).unify(var(enoughVar), enoughTarget);
        final UnifyResult<TestTypes.Term> shortResult = Unifier.of(
                shortTable, new TestTypes.TermStructure(), 3).unify(var(shortVar), shortTarget);

        assertAll(
                () -> assertThat(enough).isInstanceOf(UnifyResult.Unified.class),
                () -> assertThat(enoughTable.value(enoughVar)).isEqualTo(enoughTarget),
                () -> assertThat(shortResult).isEqualTo(new UnifyResult.TooLarge<>(3)),
                () -> assertThat(shortTable.isBound(shortVar)).isFalse());
    }

    @Test
    @DisplayName("repeated shallow references validate one bound root only once per unification")
    void validatesRepeatedBoundRootOnce() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        table.bind(variable, pair(INT, INT));
        final TestTypes.Term variableType = var(variable);
        final TestTypes.Term expected = pair(variableType, variableType);
        final TestTypes.Term found = pair(pair(INT, INT), pair(INT, INT));

        final UnifyResult<TestTypes.Term> result = Unifier.of(
                table, new TestTypes.TermStructure(), 12).unify(expected, found);

        assertThat(result).isInstanceOf(UnifyResult.Unified.class);
    }

    @Test
    @DisplayName("failure-operand resolution converts its own exhaustion to TooLarge")
    void convertsFailureResolutionLimit() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 2);
        final TestTypes.Term expected = pair(TestTypes.Term.leaf("Int"), INT);
        final TestTypes.Term found = pair(TestTypes.Term.leaf("Bool"), INT);

        final UnifyResult<TestTypes.Term> result = unifier.unify(expected, found);

        assertThat(result).isEqualTo(new UnifyResult.TooLarge<>(2));
    }

    @Test
    @DisplayName("resolve substitutes bindings, canonicalises roots and avoids unchanged rebuilds")
    void resolvesBindingsAndPreservesUnchangedIdentity() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar first = table.newVar(0);
        final InferenceVar second = table.newVar(0);
        table.union(first, second);
        table.bind(first, INT);
        final TestTypes.TermStructure structure = new TestTypes.TermStructure();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);
        final TestTypes.Term unchanged = pair(INT, BOOL);

        final TestTypes.Term resolved = unifier.resolve(pair(var(second), BOOL));
        final TestTypes.Term same = unifier.resolve(unchanged);

        assertAll(
                () -> assertThat(resolved).isEqualTo(pair(INT, BOOL)),
                () -> assertThat(same).isSameAs(unchanged),
                () -> assertThat(structure.withChildrenCalls()).isEqualTo(1));
    }

    @Test
    @DisplayName("resolve preserves unbound variable terms and does not rebuild their parents")
    void preservesIdentityForTypesWithUnboundVariables() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TestTypes.TermStructure structure = new TestTypes.TermStructure();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);
        final TestTypes.Term variableType = var(variable);
        final TestTypes.Term type = list(variableType);

        final TestTypes.Term resolved = unifier.resolve(type);
        final TestTypes.Term resolvedVariable = unifier.resolve(variableType);

        assertAll(
                () -> assertThat(resolved).isSameAs(type),
                () -> assertThat(resolvedVariable).isSameAs(variableType),
                () -> assertThat(structure.withChildrenCalls()).isZero());
    }

    @Test
    @DisplayName("resolve preserves unchanged parents when child callbacks return fresh equal instances")
    void preservesIdentityWithFreshChildInstances() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final TestTypes.TermStructure structure = new TestTypes.TermStructure().withFreshChildren();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);
        final TestTypes.Term type = pair(INT, BOOL);

        final TestTypes.Term resolved = unifier.resolve(type);

        assertAll(
                () -> assertThat(resolved).isSameAs(type),
                () -> assertThat(structure.withChildrenCalls()).isZero(),
                () -> assertThat(structure.childCalls()).isEqualTo(2));
    }

    @Test
    @DisplayName("dereferencing a bound variable charges one hop rather than its whole value")
    void chargesOneUnitForBoundVariableDereference() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TestTypes.Term value = pair(pair(INT, INT), pair(INT, INT));
        table.bind(variable, value);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 8);

        final UnifyResult<TestTypes.Term> result = unifier.unify(var(variable), BOOL);

        assertThat(result).isEqualTo(new UnifyResult.Mismatch<>(value, BOOL, value, BOOL));
    }

    @Test
    @DisplayName("unifying variables retains the minimum lexical level")
    void retainsMinimumLevelWhenUnifyingVariables() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar lower = table.newVar(2);
        final InferenceVar higher = table.newVar(9);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        final UnifyResult<TestTypes.Term> result = unifier.unify(var(lower), var(higher));

        assertAll(
                () -> assertThat(result.isUnified()).isTrue(),
                () -> assertThat(table.level(higher)).isEqualTo(2));
    }

    @Test
    @DisplayName("unification lowers free levels through stored bindings and generalisation is ordered")
    void lowersLevelsAndCollectsGeneralizableRoots() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar outer = table.newVar(5);
        final InferenceVar nested = table.newVar(7);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        assertThat(unifier.unify(var(outer), pair(var(nested), INT)).isUnified()).isTrue();
        final InferenceVar equalBoundary = table.newVar(4);
        final List<InferenceVar> generalizable = unifier.generalizable(
                pair(var(nested), pair(var(equalBoundary), var(nested))), 4);

        assertAll(
                () -> assertThat(table.level(nested)).isEqualTo(5),
                () -> assertThat(generalizable).containsExactly(nested),
                () -> assertThatThrownBy(() -> generalizable.add(equalBoundary))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("level lowering follows a previously bound root value")
    void lowersLevelsInsideBoundValues() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar bound = table.newVar(8);
        final InferenceVar nested = table.newVar(8);
        table.bind(bound, list(var(nested)));
        final InferenceVar outer = table.newVar(3);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        final UnifyResult<TestTypes.Term> result = unifier.unify(var(outer), var(bound));

        assertAll(
                () -> assertThat(result.isUnified()).isTrue(),
                () -> assertThat(table.level(nested)).isEqualTo(3));
    }

    @Test
    @DisplayName("occurs finds canonical roots while generalisation deduplicates unified variables")
    void queriesCanonicalVariables() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar first = table.newVar(6);
        final InferenceVar second = table.newVar(7);
        table.union(first, second);
        final InferenceVar root = table.root(first);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        assertAll(
                () -> assertThat(unifier.occurs(second, pair(INT, var(first)))).isTrue(),
                () -> assertThat(unifier.occurs(second, BOOL)).isFalse(),
                () -> assertThat(unifier.generalizable(pair(var(first), var(second)), 5))
                        .containsExactly(root));
    }

    @Test
    @DisplayName("interned variable terms cannot hide direct binding cycles from structural queries")
    void detectsDirectCyclesWithInternedVariableTerms() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TestTypes.TermStructure structure = new TestTypes.TermStructure().interningVariables();
        final TestTypes.Term variableType = structure.fromVariable(variable);
        table.bind(variable, list(variableType));
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure, 1_000);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> unifier.occurs(variable, variableType))
                        .withMessage("cyclic binding through ?0"),
                () -> assertThatIllegalStateException().isThrownBy(() -> unifier.generalizable(variableType, 0))
                        .withMessage("cyclic binding through ?0"));
    }

    @Test
    @DisplayName("direct cyclic bindings make every structural query fail without recursion")
    void rejectsDirectCyclicBindings() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        table.bind(variable, list(var(variable)));
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 1_000);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> unifier.resolve(var(variable)))
                        .withMessage("cyclic binding through ?0"),
                () -> assertThatIllegalStateException().isThrownBy(() -> unifier.occurs(variable, var(variable)))
                        .withMessage("cyclic binding through ?0"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> unifier.generalizable(var(variable), 0))
                        .withMessage("cyclic binding through ?0"));
    }

    @Test
    @DisplayName("unification rejects a direct cyclic binding while resolving a failure operand")
    void rejectsDirectCyclicBindingDuringFailureResolution() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        table.bind(variable, list(var(variable)));
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 1_000);

        assertThatIllegalStateException()
                .isThrownBy(() -> unifier.unify(list(var(variable)), BOOL))
                .withMessage("cyclic binding through ?0");
        assertThat(table.openSnapshots()).isZero();
    }

    @Test
    @DisplayName("a same-shape arity violation fails after rolling back earlier bindings")
    void rejectsSameShapeArityViolationAtomically() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TestTypes.Term left = pair(var(variable), new TestTypes.Term(null, "Odd", List.of(INT)));
        final TestTypes.Term right = pair(INT, new TestTypes.Term(null, "Odd", List.of(INT, BOOL)));
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure().violatingArity());

        assertThatIllegalStateException().isThrownBy(() -> unifier.unify(left, right))
                .withMessage("TypeStructure.sameShape accepted types of arity 1 and 2");
        assertThat(table.isBound(variable)).isFalse();
    }

    @Test
    @DisplayName("a failed unification restores established unions, bindings, levels and compression paths")
    void restoresEstablishedStateAfterFailure() {
        final UnificationTable<TestTypes.Term> table = establishedTable();
        final UnificationTable<TestTypes.Term> twin = establishedTable();
        final InferenceVar deep = new InferenceVar(7);
        final InferenceVar bound = new InferenceVar(8);
        final InferenceVar fresh = new InferenceVar(9);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        final UnifyResult<TestTypes.Term> result = unifier.unify(
                pair(var(deep), var(bound)), pair(var(fresh), BOOL));

        assertThat(result).isInstanceOf(UnifyResult.Mismatch.class);
        assertThat(compressionWrites(table, deep)).isEqualTo(compressionWrites(twin, deep));
        for (int index = 0; index < 10; index++) {
            final InferenceVar variable = new InferenceVar(index);
            assertAll(
                    () -> assertThat(table.root(variable)).isEqualTo(twin.root(variable)),
                    () -> assertThat(table.value(variable)).isEqualTo(twin.value(variable)),
                    () -> assertThat(table.level(variable)).isEqualTo(twin.level(variable)));
        }
    }

    @Test
    @DisplayName("a structure callback failure propagates unchanged after rollback")
    void propagatesCallbackFailureAtomically() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final RuntimeException failure = new RuntimeException("shape failed");
        final TestTypes.Term expected = pair(var(variable), INT);
        final TestTypes.Term found = pair(BOOL, BOOL);
        final TestTypes.TermStructure structure = new TestTypes.TermStructure().failingWith(failure);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);

        assertThatThrownBy(() -> unifier.unify(expected, found)).isSameAs(failure);
        assertAll(
                () -> assertThat(table.isBound(variable)).isFalse(),
                () -> assertThat(table.openSnapshots()).isZero());
    }

    @Test
    @DisplayName("a sneakily thrown checked callback exception rolls back the unification")
    void rollsBackCheckedCallbackFailure() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final IOException failure = new IOException("checked");
        final TestTypes.TermStructure structure = new TestTypes.TermStructure() {
            @Override
            public boolean sameShape(@NotNull final TestTypes.Term a, @NotNull final TestTypes.Term b) {
                TestTypes.throwUnchecked(failure);
                return false;
            }
        };
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);

        assertThatThrownBy(() -> unifier.unify(pair(var(variable), INT), pair(BOOL, INT))).isSameAs(failure);
        assertAll(
                () -> assertThat(table.isBound(variable)).isFalse(),
                () -> assertThat(table.openSnapshots()).isZero());
    }

    @Test
    @DisplayName("a callback-leaked table snapshot is abandoned with the unification")
    void abandonsCallbackSnapshots() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final LeakingStructure structure = new LeakingStructure(table);
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);

        assertThatIllegalStateException().isThrownBy(() -> unifier.unify(pair(var(variable), INT), pair(BOOL, BOOL)))
                .withMessage("TypeStructure callback left 1 snapshots open");
        assertAll(
                () -> assertThat(table.isBound(variable)).isFalse(),
                () -> assertThat(table.openSnapshots()).isZero());
    }

    @Test
    @DisplayName("identity unification costs one unit and performs no binding")
    void shortcutsIdenticalTerms() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TestTypes.Term term = pair(var(variable), var(variable));
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure(), 1);

        final UnifyResult<TestTypes.Term> result = unifier.unify(term, term);

        assertAll(
                () -> assertThat(result.isUnified()).isTrue(),
                () -> assertThat(table.isBound(variable)).isFalse());
    }

    @Test
    @DisplayName("factories and public operations validate limits and null arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesPublicArguments() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, new TestTypes.TermStructure());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Unifier.of(table, new TestTypes.TermStructure(), 0))
                        .withMessage("maxNodes must be positive: 0"),
                () -> assertThatNullPointerException().isThrownBy(() -> Unifier.of(null, new TestTypes.TermStructure()))
                        .withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(() -> Unifier.of(table, null))
                        .withMessage("structure"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Unifier.of(null, new TestTypes.TermStructure(), 1))
                        .withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(() -> Unifier.of(table, null, 1))
                        .withMessage("structure"),
                () -> assertThatNullPointerException().isThrownBy(() -> unifier.unify(null, INT))
                        .withMessage("expected"),
                () -> assertThatNullPointerException().isThrownBy(() -> unifier.unify(INT, null))
                        .withMessage("found"),
                () -> assertThatNullPointerException().isThrownBy(() -> unifier.resolve(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> unifier.occurs(null, INT))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> unifier.occurs(new InferenceVar(0), null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> unifier.generalizable(null, 0))
                        .withMessage("type"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> unifier.generalizable(INT, -1))
                        .withMessage("level must not be negative: -1"),
                () -> assertThat(unifier).hasToString("Unifier[maxNodes=1000000, variables=0]"));
    }

    /**
     * Creates a table with established compression paths, a binding and a lowered level.
     *
     * @return the prepared mutable table
     */
    @NotNull
    private static UnificationTable<TestTypes.Term> establishedTable() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar[] variables = new InferenceVar[10];
        for (int index = 0; index < variables.length; index++) {
            variables[index] = table.newVar(index + 1);
        }
        table.union(variables[0], variables[1]);
        table.union(variables[2], variables[3]);
        table.union(variables[0], variables[2]);
        table.union(variables[4], variables[5]);
        table.union(variables[6], variables[7]);
        table.union(variables[4], variables[6]);
        table.union(variables[0], variables[4]);
        table.lowerLevel(variables[8], 0);
        table.bind(variables[8], INT);
        return table;
    }

    /**
     * Counts path-compression writes made from a fresh snapshot and restores the table afterwards.
     *
     * @param table the table whose parent path is inspected
     * @param variable the path endpoint to resolve
     * @return the number of logged compression writes
     */
    private static int compressionWrites(@NotNull final UnificationTable<TestTypes.Term> table,
                                         @NotNull final InferenceVar variable) {
        final TableSnapshot snapshot = table.snapshot();
        table.root(variable);
        final int writes = table.undoLength();
        table.rollbackTo(snapshot);
        return writes;
    }

    /**
     * Opens one forbidden callback snapshot to exercise operation cleanup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LeakingStructure extends TestTypes.TermStructure {

        /**
         * Table captured only for the deliberate contract violation.
         */
        @NotNull
        private final UnificationTable<TestTypes.Term> table;

        /**
         * Whether the single forbidden scope has already been opened.
         */
        private boolean leaked;

        /**
         * Creates a deliberate table-access violation.
         *
         * @param table the table whose snapshot is leaked
         */
        LeakingStructure(@NotNull final UnificationTable<TestTypes.Term> table) {
            this.table = table;
        }

        /**
         * Leaks one scope before delegating to normal shape comparison.
         *
         * @param a the first structural term
         * @param b the second structural term
         * @return the normal fixture comparison
         */
        @Override
        public boolean sameShape(@NotNull final TestTypes.Term a, @NotNull final TestTypes.Term b) {
            if (!this.leaked) {
                this.table.snapshot();
                this.leaked = true;
            }
            return super.sameShape(a, b);
        }
    }
}

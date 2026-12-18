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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies union-find storage, binding and lexical-level contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnificationTableTest {

    @Test
    @DisplayName("new variables are unbound roots at their requested levels")
    void createsUnboundRoots() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(5);
        final InferenceVar second = table.newVar(7);

        assertAll(
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table.root(first)).isEqualTo(first),
                () -> assertThat(table.root(second)).isEqualTo(second),
                () -> assertThat(table.level(first)).isEqualTo(5),
                () -> assertThat(table.level(second)).isEqualTo(7),
                () -> assertThat(table.isBound(first)).isFalse(),
                () -> assertThat(table.value(first)).isNull(),
                () -> assertThat(table).hasToString("UnificationTable[variables=2, snapshots=0]"));
    }

    @Test
    @DisplayName("union by rank chooses the first root on a tie and keeps the minimum level")
    void unionsByRankAndLevel() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(8);
        final InferenceVar second = table.newVar(3);
        final InferenceVar third = table.newVar(9);

        table.union(first, second);
        table.union(third, second);

        assertAll(
                () -> assertThat(table.root(first)).isEqualTo(first),
                () -> assertThat(table.root(second)).isEqualTo(first),
                () -> assertThat(table.root(third)).isEqualTo(first),
                () -> assertThat(table.level(third)).isEqualTo(3));
    }

    @Test
    @DisplayName("union moves the sole binding in either argument order")
    void unionsBoundAndUnboundRootsInEitherOrder() {
        final UnificationTable<String> leftTable = UnificationTable.create();
        final InferenceVar leftBound = leftTable.newVar(7);
        final InferenceVar leftFree = leftTable.newVar(2);
        leftTable.bind(leftBound, "Int");
        leftTable.union(leftBound, leftFree);

        final UnificationTable<String> rightTable = UnificationTable.create();
        final InferenceVar rightFree = rightTable.newVar(7);
        final InferenceVar rightBound = rightTable.newVar(2);
        rightTable.bind(rightBound, "Bool");
        rightTable.union(rightFree, rightBound);

        assertAll(
                () -> assertThat(leftTable.value(leftFree)).isEqualTo("Int"),
                () -> assertThat(leftTable.level(leftBound)).isEqualTo(2),
                () -> assertThat(rightTable.value(rightFree)).isEqualTo("Bool"),
                () -> assertThat(rightTable.level(rightBound)).isEqualTo(2));
    }

    @Test
    @DisplayName("union of two bound roots fails without changing either binding")
    void rejectsTwoBoundRootsAtomically() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(1);
        final InferenceVar second = table.newVar(2);
        table.bind(first, "Int");
        table.bind(second, "Bool");

        assertThatIllegalStateException()
                .isThrownBy(() -> table.union(first, second))
                .withMessage("?0 and ?1 are both bound");
        assertAll(
                () -> assertThat(table.root(first)).isEqualTo(first),
                () -> assertThat(table.root(second)).isEqualTo(second),
                () -> assertThat(table.value(first)).isEqualTo("Int"),
                () -> assertThat(table.value(second)).isEqualTo("Bool"));
    }

    @Test
    @DisplayName("binding rejects null and a second value while same-root union is a no-op")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesBindingAndSameRootUnion() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(4);
        table.bind(variable, "Int");
        table.union(variable, variable);

        assertAll(
                () -> assertThat(table.value(variable)).isEqualTo("Int"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.bind(variable, null))
                        .withMessage("value"),
                () -> assertThatIllegalStateException().isThrownBy(() -> table.bind(variable, "Bool"))
                        .withMessage("?0 is already bound"));
    }

    @Test
    @DisplayName("lowering changes a level only when the new level is smaller")
    void lowersLevelsMonotonically() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(8);

        table.lowerLevel(variable, 9);
        table.lowerLevel(variable, 3);

        assertThat(table.level(variable)).isEqualTo(3);
    }

    @Test
    @DisplayName("table methods reject negative levels, null handles and out-of-range handles")
    void validatesVariablesAndLevels() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final InferenceVar outside = new InferenceVar(7);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.newVar(-1))
                        .withMessage("level must not be negative: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.lowerLevel(variable, -1))
                        .withMessage("level must not be negative: -1"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.root(null))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.isBound(null))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.value(null))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.level(null))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.bind(null, "Int"))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.union(null, variable))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.union(variable, null))
                        .withMessage("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.lowerLevel(null, 0))
                        .withMessage("variable"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.root(outside))
                        .withMessage("?7 is not a variable of this table (size 1)"));
    }
}

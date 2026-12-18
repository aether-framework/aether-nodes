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

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies snapshot nesting, rollback, commit and callback-scope handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TableSnapshotTest {

    @Test
    @DisplayName("rollback restores bindings, levels, unions and variable count")
    void rollsBackAllSemanticChanges() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(8);
        final TableSnapshot snapshot = table.snapshot();
        final InferenceVar second = table.newVar(5);
        table.union(first, second);
        table.lowerLevel(first, 2);
        table.bind(first, "Int");

        table.rollbackTo(snapshot);

        assertAll(
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.root(first)).isEqualTo(first),
                () -> assertThat(table.level(first)).isEqualTo(8),
                () -> assertThat(table.value(first)).isNull(),
                () -> assertThat(table.inSnapshot()).isFalse(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.root(second))
                        .withMessage("?1 is not a variable of this table (size 1)"));
    }

    @Test
    @DisplayName("rollback restores path-compression writes")
    void restoresPathCompressionWrites() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar[] variables = new InferenceVar[8];
        for (int index = 0; index < variables.length; index++) {
            variables[index] = table.newVar(0);
        }
        table.union(variables[0], variables[1]);
        table.union(variables[2], variables[3]);
        table.union(variables[0], variables[2]);
        table.union(variables[4], variables[5]);
        table.union(variables[6], variables[7]);
        table.union(variables[4], variables[6]);
        table.union(variables[0], variables[4]);

        final TableSnapshot first = table.snapshot();
        table.root(variables[7]);
        final int firstCompressionWrites = table.undoLength();
        table.rollbackTo(first);
        final TableSnapshot second = table.snapshot();
        table.root(variables[7]);
        final int secondCompressionWrites = table.undoLength();
        table.rollbackTo(second);

        assertAll(
                () -> assertThat(firstCompressionWrites).isPositive(),
                () -> assertThat(secondCompressionWrites).isEqualTo(firstCompressionWrites));
    }

    @Test
    @DisplayName("only the innermost token of the owning table can close")
    void enforcesSnapshotStackDisciplineAndOwnership() {
        final UnificationTable<String> table = UnificationTable.create();
        final UnificationTable<String> other = UnificationTable.create();
        final TableSnapshot outer = table.snapshot();
        final TableSnapshot inner = table.snapshot();
        final TableSnapshot foreign = other.snapshot();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> table.commit(outer))
                        .withMessage("snapshot is not the innermost open snapshot of this table"),
                () -> assertThatIllegalStateException().isThrownBy(() -> table.rollbackTo(foreign))
                        .withMessage("snapshot is not the innermost open snapshot of this table"),
                () -> assertThat(table.openSnapshots()).isEqualTo(2));
        table.rollbackTo(inner);
        table.commit(outer);
        assertThatIllegalStateException().isThrownBy(() -> table.rollbackTo(inner))
                .withMessage("snapshot is not the innermost open snapshot of this table");
        other.rollbackTo(foreign);
    }

    @Test
    @DisplayName("an inner commit remains reversible by the outer snapshot")
    void outerRollbackUndoesInnerCommit() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TableSnapshot outer = table.snapshot();
        final TableSnapshot inner = table.snapshot();
        table.bind(variable, "Int");
        table.commit(inner);

        assertThat(table.value(variable)).isEqualTo("Int");
        table.rollbackTo(outer);

        assertThat(table.value(variable)).isNull();
    }

    @Test
    @DisplayName("closing the outermost commit clears the log and disables future logging")
    void outerCommitClearsAndDisablesTheLog() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(0);
        final InferenceVar second = table.newVar(0);
        final TableSnapshot snapshot = table.snapshot();
        table.union(first, second);
        assertThat(table.undoLength()).isPositive();
        table.commit(snapshot);

        InferenceVar previous = table.newVar(0);
        for (int index = 0; index < 100_000; index++) {
            final InferenceVar next = table.newVar(0);
            table.union(previous, next);
            previous = next;
        }

        assertAll(
                () -> assertThat(table.inSnapshot()).isFalse(),
                () -> assertThat(table.undoLength()).isZero());
    }

    @Test
    @DisplayName("probe always rolls back and propagates callback failures unchanged")
    void probeRollsBackResultsAndFailures() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final RuntimeException failure = new RuntimeException("boom");

        final String result = table.probe(attempt -> {
            attempt.bind(variable, "Int");
            return "observed";
        });

        assertAll(
                () -> assertThat(result).isEqualTo("observed"),
                () -> assertThat(table.value(variable)).isNull(),
                () -> assertThatThrownBy(() -> table.probe(attempt -> {
                    attempt.bind(variable, "Bool");
                    throw failure;
                })).isSameAs(failure),
                () -> assertThat(table.value(variable)).isNull());
    }

    @Test
    @DisplayName("probe rejects a null result after rollback")
    void probeRejectsNullAfterRollback() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);

        assertThatNullPointerException().isThrownBy(() -> table.probe(attempt -> {
            attempt.bind(variable, "Int");
            return null;
        })).withMessage("attempt returned null");
        assertThat(table.value(variable)).isNull();
    }

    @Test
    @DisplayName("commitIfNonNull commits a value and rolls back null")
    void commitsOnlyNonNullAttempts() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(0);
        final InferenceVar second = table.newVar(0);

        final String committed = table.commitIfNonNull(attempt -> {
            attempt.bind(first, "Int");
            return "yes";
        });
        final String absent = table.commitIfNonNull(attempt -> {
            attempt.bind(second, "Bool");
            return null;
        });

        assertAll(
                () -> assertThat(committed).isEqualTo("yes"),
                () -> assertThat(absent).isNull(),
                () -> assertThat(table.value(first)).isEqualTo("Int"),
                () -> assertThat(table.value(second)).isNull());
    }

    @Test
    @DisplayName("commitIfNonNull rolls back callback failures and propagates them unchanged")
    void commitIfNonNullRollsBackFailures() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final RuntimeException failure = new RuntimeException("boom");

        assertThatThrownBy(() -> table.commitIfNonNull(attempt -> {
            attempt.bind(variable, "Int");
            throw failure;
        })).isSameAs(failure);

        assertAll(
                () -> assertThat(table.value(variable)).isNull(),
                () -> assertThat(table.openSnapshots()).isZero());
    }

    @Test
    @DisplayName("callback helpers roll back sneakily thrown checked exceptions")
    void callbackHelpersRollBackCheckedFailures() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar first = table.newVar(0);
        final InferenceVar second = table.newVar(0);
        final IOException probeFailure = new IOException("probe");
        final IOException commitFailure = new IOException("commit");

        assertThatThrownBy(() -> table.probe(attempt -> {
            attempt.bind(first, "Int");
            TestTypes.throwUnchecked(probeFailure);
            return "unreachable";
        })).isSameAs(probeFailure);
        assertThatThrownBy(() -> table.commitIfNonNull(attempt -> {
            attempt.bind(second, "Bool");
            TestTypes.throwUnchecked(commitFailure);
            return "unreachable";
        })).isSameAs(commitFailure);

        assertAll(
                () -> assertThat(table.value(first)).isNull(),
                () -> assertThat(table.value(second)).isNull(),
                () -> assertThat(table.openSnapshots()).isZero());
    }

    @Test
    @DisplayName("an enclosing rollback undoes a successful commitIfNonNull")
    void enclosingRollbackUndoesCommittedAttempt() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final TableSnapshot outer = table.snapshot();
        table.commitIfNonNull(attempt -> {
            attempt.bind(variable, "Int");
            return "yes";
        });

        table.rollbackTo(outer);

        assertThat(table.value(variable)).isNull();
    }

    @Test
    @DisplayName("callback helpers abandon leaked inner snapshots and all changes")
    void abandonsLeakedSnapshots() {
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);

        assertThatIllegalStateException().isThrownBy(() -> table.probe(attempt -> {
            attempt.bind(variable, "Int");
            attempt.snapshot();
            attempt.snapshot();
            return "leaked";
        })).withMessage("attempt left 2 snapshots open");
        assertThatIllegalStateException().isThrownBy(() -> table.commitIfNonNull(attempt -> {
            attempt.bind(variable, "Bool");
            attempt.snapshot();
            return "leaked";
        })).withMessage("attempt left 1 snapshots open");

        assertAll(
                () -> assertThat(table.openSnapshots()).isZero(),
                () -> assertThat(table.value(variable)).isNull());
    }

    @Test
    @DisplayName("snapshot operations and callback helpers reject null arguments")
    void rejectsNullArguments() {
        final UnificationTable<String> table = UnificationTable.create();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> table.rollbackTo(null))
                        .withMessage("snapshot"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.commit(null))
                        .withMessage("snapshot"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.probe(null))
                        .withMessage("attempt"),
                () -> assertThatNullPointerException().isThrownBy(() -> table.commitIfNonNull(null))
                        .withMessage("attempt"));
    }

    @Test
    @DisplayName("snapshot tokens render captured boundaries")
    void rendersCapturedBoundaries() {
        final UnificationTable<String> table = UnificationTable.create();
        table.newVar(0);
        final TableSnapshot snapshot = table.snapshot();

        assertThat(snapshot).hasToString("TableSnapshot[depth=0, undo=0, variables=1]");
        table.rollbackTo(snapshot);
    }
}

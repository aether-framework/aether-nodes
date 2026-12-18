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

package de.splatgames.aether.nodes.kit.config.merge;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies merge outcome forms and identity-based factory validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MergeOutcomeTest {

    @Test
    @DisplayName("winner retains only its selected definition")
    void createsWinner() {
        final Definition definition = definition(1);
        final MergeOutcome outcome = MergeOutcome.winner(definition);

        assertAll(
                () -> assertThat(outcome.isAbsent()).isFalse(),
                () -> assertThat(outcome.winner()).isSameAs(definition),
                () -> assertThat(outcome.value()).isNull(),
                () -> assertThat(outcome.kind()).isNull(),
                () -> assertThat(outcome.contributors()).isEmpty(),
                () -> assertThat(outcome.overridden()).isEmpty(),
                () -> assertThat(outcome.proof()).isNull());
    }

    @Test
    @DisplayName("absent is shared and contains no candidate state")
    void returnsSharedAbsentOutcome() {
        final MergeOutcome outcome = MergeOutcome.absent();

        assertAll(
                () -> assertThat(outcome).isSameAs(MergeOutcome.absent()),
                () -> assertThat(outcome.isAbsent()).isTrue(),
                () -> assertThat(outcome.winner()).isNull(),
                () -> assertThat(outcome.value()).isNull());
    }

    @Test
    @DisplayName("merged copies a valid identity partition")
    void createsMergedOutcome() {
        final Definition first = definition(1);
        final Definition second = definition(2);
        final MergeOutcome outcome = MergeOutcome.merged(
                IntegerValue.of(2), ConfigProvenance.Kind.UNIFIED, second, List.of(first, second), List.of());

        assertAll(
                () -> assertThat(outcome.winner()).isSameAs(second),
                () -> assertThat(outcome.value()).isEqualTo(IntegerValue.of(2)),
                () -> assertThat(outcome.kind()).isEqualTo(ConfigProvenance.Kind.UNIFIED),
                () -> assertThat(outcome.contributors()).containsExactly(first, second));
    }

    @Test
    @DisplayName("merged rejects non-merge kinds and incomplete or duplicate partitions")
    void rejectsInvalidMergedForms() {
        final Definition first = definition(1);
        final Definition equalButDistinct = definition(1);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MergeOutcome.merged(
                        IntegerValue.of(1), ConfigProvenance.Kind.SINGLE, first, List.of(first), List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MergeOutcome.merged(
                        IntegerValue.of(1), ConfigProvenance.Kind.UNIFIED, first, List.of(), List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MergeOutcome.merged(
                        IntegerValue.of(1), ConfigProvenance.Kind.UNIFIED, first,
                        List.of(equalButDistinct), List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MergeOutcome.merged(
                        IntegerValue.of(1), ConfigProvenance.Kind.UNIFIED, first,
                        List.of(first, first), List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MergeOutcome.merged(
                        IntegerValue.of(1), ConfigProvenance.Kind.UNIFIED, first,
                        List.of(first), List.of(first))));
    }

    @Test
    @DisplayName("conflict chooses the last definition when order keys tie")
    void createsConflict() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = diagnostics.error(
                KitConfigCodes.CONFLICTING_VALUES, null, Arg.code("path", "x"));
        final Definition first = definition(1);
        final Definition second = definition(2);

        final MergeOutcome outcome = MergeOutcome.conflict(proof, List.of(first, second));

        assertAll(
                () -> assertThat(outcome.winner()).isSameAs(second),
                () -> assertThat(outcome.kind()).isEqualTo(ConfigProvenance.Kind.CONFLICT),
                () -> assertThat(outcome.proof()).isSameAs(proof),
                () -> assertThat(outcome.contributors()).containsExactly(first, second));
        diagnostics.finish();
    }

    @Test
    @DisplayName("factories reject nulls empty conflicts and identity duplicates")
    @SuppressWarnings("DataFlowIssue")
    void rejectsInvalidFactoryArguments() {
        final Definition definition = definition(1);
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = diagnostics.error(
                KitConfigCodes.CONFLICTING_VALUES, null, Arg.code("path", "x"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> MergeOutcome.winner(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> MergeOutcome.conflict(proof, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> MergeOutcome.conflict(proof, List.of(definition, definition))));
        diagnostics.finish();
    }

    /**
     * Builds an unsequenced definition with a distinct value.
     *
     * @param value the integer payload
     * @return a new definition
     */
    @NotNull
    private static Definition definition(final long value) {
        return Definition.builder(ConfigPath.of("x"), IntegerValue.of(value)).build();
    }
}

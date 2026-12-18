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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies dataflow result queries, bounds, diagnostics and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataflowResultTest {

    @Test
    @DisplayName("accessors expose captured metadata and substitute bottom for missing states")
    void accessorsExposeCapturedValues() {
        final DenseBits bottom = DenseBits.empty();
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "liveness",
                Direction.BACKWARD,
                true,
                7L,
                1_000_000L,
                bottom,
                new Object[]{DenseBits.of(1), null},
                new Object[]{DenseBits.of(2), null},
                new boolean[]{true, false},
                new Object[]{DenseBits.of(3), null});

        assertAll(
                () -> assertThat(result.analysisName()).isEqualTo("liveness"),
                () -> assertThat(result.direction()).isSameAs(Direction.BACKWARD),
                () -> assertThat(result.converged()).isTrue(),
                () -> assertThat(result.blockVisits()).isEqualTo(7L),
                () -> assertThat(result.blockVisitLimit()).isEqualTo(1_000_000L),
                () -> assertThat(result.instructionStates()).isTrue(),
                () -> assertThat(result.isReachable(new BlockId(0))).isTrue(),
                () -> assertThat(result.isReachable(new BlockId(1))).isFalse(),
                () -> assertThat(result.atBlockStart(new BlockId(0))).isEqualTo(DenseBits.of(1)),
                () -> assertThat(result.atBlockStart(new BlockId(1))).isSameAs(bottom),
                () -> assertThat(result.atBlockEnd(new BlockId(0))).isEqualTo(DenseBits.of(2)),
                () -> assertThat(result.atBlockEnd(new BlockId(1))).isSameAs(bottom),
                () -> assertThat(result.beforeInstruction(new InstId(0))).isEqualTo(DenseBits.of(3)),
                () -> assertThat(result.beforeInstruction(new InstId(1))).isSameAs(bottom));
    }

    @Test
    @DisplayName("captured capacities bound block and instruction queries")
    void queriesCheckCapturedBounds() {
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "a",
                Direction.FORWARD,
                true,
                1L,
                2L,
                DenseBits.empty(),
                new Object[1],
                new Object[1],
                new boolean[1],
                new Object[1]);

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> result.isReachable(new BlockId(1))),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> result.atBlockStart(new BlockId(1))),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> result.atBlockEnd(new BlockId(1))),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> result.beforeInstruction(new InstId(1))),
                () -> assertThatNullPointerException().isThrownBy(() -> result.isReachable(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> result.atBlockStart(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> result.atBlockEnd(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> result.beforeInstruction(null)));
    }

    @Test
    @DisplayName("instruction retention precondition is checked before identifier validation")
    void instructionRetentionIsCheckedFirst() {
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "a",
                Direction.FORWARD,
                true,
                1L,
                2L,
                DenseBits.empty(),
                new Object[1],
                new Object[1],
                new boolean[]{true},
                null);

        assertThatIllegalStateException()
                .isThrownBy(() -> result.beforeInstruction(new InstId(99)))
                .withMessage("instruction states were not kept; use DataflowOptions.withInstructionStates(true)");
    }

    @Test
    @DisplayName("converged results do not report a warning")
    void convergedResultDoesNotReport() {
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "liveness",
                Direction.BACKWARD,
                true,
                7L,
                1_000_000L,
                DenseBits.empty(),
                new Object[1],
                new Object[1],
                new boolean[]{true},
                null);
        final Diagnostics diagnostics = Diagnostics.create();

        final boolean reported = result.reportIfNotConverged(diagnostics, "live", "demo");

        assertAll(
                () -> assertThat(reported).isFalse(),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("non-converged results report one literal AN0553 warning")
    void nonConvergedResultReportsWarning() {
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "liveness",
                Direction.BACKWARD,
                false,
                1_000_000L,
                1_000_000L,
                DenseBits.empty(),
                new Object[1],
                new Object[1],
                new boolean[]{true},
                null);
        final Diagnostics diagnostics = Diagnostics.create();

        final boolean reported = result.reportIfNotConverged(diagnostics, "liveness", "demo");
        final DiagnosticList finished = diagnostics.finish();
        final Diagnostic diagnostic = finished.all().getFirst();

        assertAll(
                () -> assertThat(reported).isTrue(),
                () -> assertThat(finished.all()).hasSize(1),
                () -> assertThat(diagnostic.code()).isSameAs(IrCodes.DATAFLOW_NOT_CONVERGED),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(diagnostic.labels()).isEmpty(),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "dataflow analysis `liveness` did not converge within 1000000 block visits in `demo`"));
    }

    @Test
    @DisplayName("reporting rejects nulls and propagates finished-collector failures")
    void reportingRejectsInvalidArguments() {
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "a",
                Direction.FORWARD,
                false,
                1L,
                1L,
                DenseBits.empty(),
                new Object[1],
                new Object[1],
                new boolean[]{true},
                null);
        final Diagnostics diagnostics = Diagnostics.create();
        final Diagnostics finished = Diagnostics.create();
        finished.finish();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> result.reportIfNotConverged(null, "a", "u")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> result.reportIfNotConverged(diagnostics, null, "u")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> result.reportIfNotConverged(diagnostics, "a", null)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> result.reportIfNotConverged(finished, "a", "u")));
    }

    @Test
    @DisplayName("text output contains metadata but no lattice-state dump")
    void textIsBounded() {
        final DataflowResult<DenseBits> result = new DataflowResult<>(
                "liveness",
                Direction.BACKWARD,
                true,
                7L,
                1_000_000L,
                DenseBits.empty(),
                new Object[1],
                new Object[1],
                new boolean[]{true},
                null);

        assertThat(result.toString()).isEqualTo(
                "DataflowResult[analysis=liveness, direction=BACKWARD, converged=true, blockVisits=7, "
                        + "limit=1000000]");
    }
}

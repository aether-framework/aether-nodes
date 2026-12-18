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

package de.splatgames.aether.nodes.ir.cfg;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies conversion of CFG problems to coded bug diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgVerifierReportTest {

    @Test
    @DisplayName("report emits one spanless AN0550 bug with the literal rendered message")
    void reportsProblemAsBugDiagnostic() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId open = cfg.addBlock();
        final ValueId value = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Return(value));
        final Diagnostics diagnostics = Diagnostics.create();

        final int count = CfgVerifier.report(cfg, "f", diagnostics);
        final DiagnosticList result = diagnostics.finish();
        final Diagnostic diagnostic = result.all().getFirst();

        assertAll(
                () -> assertThat(count).isOne(),
                () -> assertThat(result.all()).hasSize(1),
                () -> assertThat(diagnostic.code()).isSameAs(IrCodes.INVALID_IR),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.BUG),
                () -> assertThat(diagnostic.labels()).isEmpty(),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "invalid IR in `f`: MISSING_TERMINATOR in " + open + ": the block has no terminator"));
    }

    @Test
    @DisplayName("a valid CFG reports nothing and returns zero")
    void skipsDiagnosticsForValidCfg() {
        final Diagnostics diagnostics = Diagnostics.create();

        final int count = CfgVerifier.report(TestInsts.loop(), "loop", diagnostics);

        assertAll(
                () -> assertThat(count).isZero(),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("the list overload preserves order and does not require a CFG")
    void reportsExistingProblemList() {
        final List<CfgProblem> problems = List.of(
                new CfgProblem(
                        CfgProblem.Kind.MISSING_TERMINATOR,
                        new BlockId(1),
                        null,
                        "the block has no terminator"),
                new CfgProblem(
                        CfgProblem.Kind.DEAD_BLOCK_REFERENCE,
                        new BlockId(2),
                        new InstId(3),
                        "bb4 is not a live block"));
        final Diagnostics diagnostics = Diagnostics.create();

        final int count = CfgVerifier.report(problems, "unit", diagnostics);

        assertAll(
                () -> assertThat(count).isEqualTo(2),
                () -> assertThat(diagnostics.finish().all())
                        .extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "invalid IR in `unit`: MISSING_TERMINATOR in bb1: the block has no terminator",
                                "invalid IR in `unit`: DEAD_BLOCK_REFERENCE in bb2 at inst3: "
                                        + "bb4 is not a live block"));
    }

    @Test
    @DisplayName("verifier and reporter reject required null arguments")
    void rejectsNullArguments() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final Diagnostics diagnostics = Diagnostics.create();
        final List<CfgProblem> problems = List.of(new CfgProblem(
                CfgProblem.Kind.MISSING_TERMINATOR,
                cfg.entry(),
                null,
                "the block has no terminator"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> CfgVerifier.verify(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgVerifier.report((Cfg<TestInst>) null, "f", diagnostics)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgVerifier.report(cfg, null, diagnostics)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgVerifier.report(cfg, "f", null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgVerifier.report((List<CfgProblem>) null, "f", diagnostics)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgVerifier.report(problems, null, diagnostics)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CfgVerifier.report(problems, "f", null)));
    }

    @Test
    @DisplayName("report propagates collector lifecycle failures")
    void rejectsFinishedCollector() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();
        final List<CfgProblem> problems = List.of(new CfgProblem(
                CfgProblem.Kind.MISSING_TERMINATOR,
                new BlockId(0),
                null,
                "the block has no terminator"));

        assertThatIllegalStateException()
                .isThrownBy(() -> CfgVerifier.report(problems, "f", diagnostics));
    }
}

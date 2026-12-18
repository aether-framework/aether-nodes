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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.ExecResults;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies tool-result variants, snapshots and unavailable diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolResultTest {

    @Test
    @DisplayName("result records copy collections and classify only success as succeeded")
    void snapshotsRecordComponents() {
        final ExecResult exec = ExecResults.exited(Command.of("tool"), 0, "", "");
        final List<Path> outputs = new ArrayList<>(List.of(Path.of("out.o")));
        final List<Diagnostic> diagnostics = new ArrayList<>(List.of(
                Diagnostic.builder(Severity.WARNING, Message.text("warning")).build()));
        final ToolResult.Succeeded succeeded = new ToolResult.Succeeded(outputs, diagnostics, exec);
        final ToolResult.Failed failed = new ToolResult.Failed(diagnostics, exec);
        outputs.clear();
        diagnostics.clear();

        assertThat(succeeded.outputs()).containsExactly(Path.of("out.o"));
        assertThat(succeeded.diagnostics()).hasSize(1);
        assertThat(succeeded.succeeded()).isTrue();
        assertThat(failed.succeeded()).isFalse();
        assertThat(new ToolResult.Crashed(List.of(), exec, null).succeeded()).isFalse();
        assertThat(new ToolResult.Unavailable(List.of(), ToolKind.CLANG).succeeded()).isFalse();
        assertThatThrownBy(() -> succeeded.outputs().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("result records reject absent required components and null elements")
    void rejectsAbsentRecordComponents() {
        final ExecResult exec = ExecResults.exited(Command.of("tool"), 0, "", "");

        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Succeeded(null, List.of(), exec));
        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Succeeded(List.of(), null, exec));
        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Succeeded(List.of(), List.of(), null));
        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Failed(null, exec));
        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Crashed(List.of(), null, null));
        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Unavailable(List.of(), null));
        assertThatNullPointerException().isThrownBy(() -> new ToolResult.Unavailable(
                java.util.Arrays.asList((Diagnostic) null), ToolKind.CLANG));
    }

    @Test
    @DisplayName("unavailable without candidates reports one error and installation help")
    void reportsUnavailableWithoutCandidates() {
        final ToolResult.Unavailable unavailable = ToolResult.unavailable(ToolKind.CLANG, List.of());
        final Diagnostic diagnostic = unavailable.diagnostics().get(0);

        assertThat(unavailable.kind()).isSameAs(ToolKind.CLANG);
        assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_UNAVAILABLE);
        assertThat(diagnostic.message().toPlainString()).isEqualTo("no `clang` installation was found");
        assertThat(diagnostic.notes())
                .extracting(note -> note.kind(), note -> note.message().toPlainString())
                .containsExactly(org.assertj.core.groups.Tuple.tuple(
                        NoteKind.HELP, "install it, put it on PATH, or configure its location"));
    }

    @Test
    @DisplayName("unavailable lists rejected candidates in order and caps notes at sixteen")
    void capsUnavailableCandidateNotes() {
        final List<ProbeCandidate> candidates = new ArrayList<>();
        candidates.add(new ProbeCandidate(Path.of("accepted"), "configured", true, "version 1.0.0"));
        for (int index = 0; index < 17; index++) {
            candidates.add(new ProbeCandidate(Path.of("candidate-" + index), "PATH", false, "not executable"));
        }

        final Diagnostic diagnostic = ToolResult.unavailable(ToolKind.CLANG, candidates).diagnostics().get(0);

        assertThat(diagnostic.notes()).hasSize(18);
        assertThat(diagnostic.notes().get(0).message().toPlainString())
                .isEqualTo("PATH: candidate-0: not executable");
        assertThat(diagnostic.notes().get(15).message().toPlainString())
                .isEqualTo("PATH: candidate-15: not executable");
        assertThat(diagnostic.notes().get(16).message().toPlainString()).isEqualTo("and 1 more");
        assertThat(diagnostic.notes().get(17).kind()).isEqualTo(NoteKind.HELP);
    }

    @Test
    @DisplayName("unavailable rejects null inputs and candidate elements")
    void rejectsUnavailableNulls() {
        assertThatNullPointerException().isThrownBy(() -> ToolResult.unavailable(null, List.of()));
        assertThatNullPointerException().isThrownBy(() -> ToolResult.unavailable(ToolKind.CLANG, null));
        assertThatNullPointerException().isThrownBy(() -> ToolResult.unavailable(
                ToolKind.CLANG, java.util.Arrays.asList((ProbeCandidate) null)));
    }
}

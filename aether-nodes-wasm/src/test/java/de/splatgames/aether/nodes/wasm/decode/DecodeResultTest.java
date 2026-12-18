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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies decoded-result invariants and diagnostic conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodeResultTest {

    @Test
    @DisplayName("success exposes its module and converts warnings in order")
    void exposesSuccessfulModuleAndWarnings() {
        final DecodedModule decoded = WasmReader.read(module(), WasmFeatures.wasm3()).moduleOrThrow();
        final WasmProblem first = new WasmProblem(
                WasmCodes.NAME_SECTION_IGNORED,
                8,
                List.of(Arg.text("detail", "bad names")));
        final WasmProblem second = new WasmProblem(
                WasmCodes.CUSTOM_SECTION_UNDECODABLE,
                9,
                List.of(Arg.text("name", "producers"), Arg.text("detail", "bad payload")));
        final DecodeResult result = new DecodeResult(decoded, List.of(first, second));

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.moduleOrThrow()).isSameAs(decoded),
                () -> assertThat(result.findError()).isNull(),
                () -> assertThat(result.problems()).containsExactly(first, second),
                () -> assertThat(result.diagnostics().all()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0758", "AN0759"),
                () -> assertThat(result.toString()).isEqualTo("DecodeResult[success=true, problems=2]"));
    }

    @Test
    @DisplayName("failure exposes its first error and crosses the diagnostic exception boundary")
    void exposesFailureAndThrowsDiagnostics() {
        final WasmProblem warning = new WasmProblem(
                WasmCodes.NAME_SECTION_IGNORED,
                8,
                List.of(Arg.text("detail", "bad names")));
        final WasmProblem error = new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                12,
                List.of(Arg.text("detail", "illegal opcode 0xff")));
        final DecodeResult result = new DecodeResult(null, List.of(warning, error));
        final Throwable thrown = catchThrowable(result::moduleOrThrow);

        assertAll(
                () -> assertThat(result.isSuccess()).isFalse(),
                () -> assertThat(result.findError()).isSameAs(error),
                () -> assertThat(thrown).isInstanceOf(DiagnosticException.class),
                () -> assertThat(((DiagnosticException) thrown).diagnostics().all())
                        .extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0758", "AN0750"),
                () -> assertThat(result.toString()).isEqualTo("DecodeResult[success=false, problems=2]"));
    }

    @Test
    @DisplayName("constructor rejects null problems and every module-error mismatch")
    void rejectsInvalidConstruction() {
        final DecodedModule decoded = WasmReader.read(module(), WasmFeatures.wasm3()).moduleOrThrow();
        final WasmProblem error = new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                0,
                List.of(Arg.text("detail", "bad")));
        final List<WasmProblem> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new DecodeResult(null, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new DecodeResult(decoded, withNull)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new DecodeResult(null, List.of()))
                        .withMessageContaining("exactly when no error"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new DecodeResult(decoded, List.of(error)))
                        .withMessageContaining("exactly when no error"));
    }
}

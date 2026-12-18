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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.internal.BoundedText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bound WebAssembly problems and bounded input-derived text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmProblemTest {

    @Test
    @DisplayName("offset-aware templates bind a derived offset and convert to a locationless diagnostic")
    void bindsOffsetAndConverts() {
        final WasmProblem problem = new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                7,
                List.of(Arg.text("detail", "illegal opcode 0xff")));
        final Diagnostic diagnostic = problem.toDiagnostic();

        assertAll(
                () -> assertThat(problem.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(problem.message())
                        .isEqualTo("malformed module at byte 7: illegal opcode 0xff"),
                () -> assertThat(problem.toString())
                        .isEqualTo("AN0750: malformed module at byte 7: illegal opcode 0xff"),
                () -> assertThat(diagnostic.code()).isSameAs(WasmCodes.MALFORMED_MODULE),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(problem.message()),
                () -> assertThat(diagnostic.labels()).isEmpty());
    }

    @Test
    @DisplayName("templates without an offset do not receive one")
    void bindsTemplateWithoutOffset() {
        final WasmProblem problem = new WasmProblem(
                WasmCodes.WEB_LIMIT_EXCEEDED,
                91,
                List.of(
                        Arg.text("limit", "number of types"),
                        Arg.number("actual", 1_001),
                        Arg.number("maximum", 1_000)));

        assertThat(problem.message())
                .isEqualTo("module exceeds the web engine limit for number of types: 1001 > 1000");
    }

    @Test
    @DisplayName("constructor rejects invalid offsets, nulls and non-exact template arguments")
    void rejectsInvalidConstruction() {
        final List<Arg> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new WasmProblem(null, 0, List.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new WasmProblem(WasmCodes.MALFORMED_MODULE, 0, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new WasmProblem(WasmCodes.MALFORMED_MODULE, 0, withNull)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new WasmProblem(WasmCodes.MALFORMED_MODULE, -1,
                                        List.of(Arg.text("detail", "bad"))))
                        .withMessageContaining("non-negative"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new WasmProblem(WasmCodes.MALFORMED_MODULE, 0,
                                        List.of(Arg.text("offset", "forged"), Arg.text("detail", "bad"))))
                        .withMessageContaining("derived"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new WasmProblem(WasmCodes.MALFORMED_MODULE, 0, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new WasmProblem(WasmCodes.MALFORMED_MODULE, 0,
                                        List.of(Arg.text("detail", "bad"), Arg.text("extra", "unused")))));
    }

    @Test
    @DisplayName("input-derived text truncates by code point and escapes controls and unpaired surrogates")
    void boundsInputDerivedText() {
        final String surrogateAtCut = "a".repeat(63) + "😀" + "tail";
        final String controlAndSurrogate = "line\n\u0085 \uD800";

        assertAll(
                () -> assertThat(BoundedText.of(surrogateAtCut))
                        .isEqualTo("a".repeat(63) + "😀..."),
                () -> assertThat(BoundedText.of(controlAndSurrogate))
                        .isEqualTo("line\\u{a}\\u{85}\\u{2028}\\u{d800}"),
                () -> assertThatNullPointerException().isThrownBy(() -> BoundedText.of(null)));
    }
}

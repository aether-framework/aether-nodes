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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value presence, warning state, fail-fast conversion, and source-map retention.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureResultTest {

    @Test
    @DisplayName("clean text input has a value and no retained source map")
    void exposesCleanSuccess() {
        final SignatureResult<CompiledType> result = SignatureCompiler.defaults().type("String");

        assertAll(
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.valueOrThrow().descriptor()).isEqualTo("Ljava/lang/String;"),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.hasWarnings()).isFalse(),
                () -> assertThat(result.sourceMap()).isNull(),
                () -> assertThat(result.toString()).isEqualTo("SignatureResult[ok, errors=0, warnings=0]"));
    }

    @Test
    @DisplayName("warning-only text input retains a value and private source map")
    void exposesWarningSuccess() {
        final SignatureResult<CompiledType> result = SignatureCompiler.builder()
                .oracle(ClassOracle.none()).build().type("java.util.List<String>");

        assertAll(
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.hasWarnings()).isTrue(),
                () -> assertThat(result.sourceMap()).isNotNull(),
                () -> assertThat(result.toString()).isEqualTo("SignatureResult[ok, errors=0, warnings=1]"));
    }

    @Test
    @DisplayName("error results fail fast with InvalidSignatureException")
    void convertsErrorsToInvalidSignatureException() {
        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults().method("");

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.sourceMap()).isNotNull(),
                () -> assertThatThrownBy(result::valueOrThrow)
                        .isInstanceOf(InvalidSignatureException.class)
                        .hasMessageStartingWith("<signature>:1:1: error[AN0200]: expected"),
                () -> assertThat(result.toString()).isEqualTo("SignatureResult[failed, errors=1, warnings=0]"));
    }

    @Test
    @DisplayName("factory enforces exact agreement between values and diagnostic errors")
    void factoryEnforcesInvariant() {
        final DiagnosticList errors = SignatureCompiler.defaults().type("Missing").diagnostics();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureResult.of(
                        null, DiagnosticList.empty(), null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureResult.of(
                        "value", errors, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> SignatureResult.of(
                        "value", null, null)).withMessage("diagnostics"));
    }
}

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

package de.splatgames.aether.nodes.emit.literal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.emit.EmitCodes;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal diagnostic factories and argument validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralDiagnosticsTest {

    /**
     * Shared non-empty guest span used as a diagnostic anchor.
     */
    private static final Span SPAN = Span.of(7, 3, 5);

    @Test
    @DisplayName("unrepresentable builds AN0700 with the target detail and primary span")
    void createsUnrepresentableDiagnostic() {
        final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
                LiteralTarget.LLVM_IR, "a lone surrogate U+D800", SPAN);

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(EmitCodes.UNREPRESENTABLE_LITERAL),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("generated LLVM IR text cannot represent a lone surrogate U+D800"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(SPAN),
                () -> assertThat(diagnostic.labels()).hasSize(1));
    }

    @Test
    @DisplayName("constantTooLarge builds AN0701 at the first invalid byte count")
    void createsConstantTooLargeDiagnostic() {
        final Diagnostic diagnostic = LiteralDiagnostics.constantTooLarge(65_536, SPAN);

        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(EmitCodes.STRING_CONSTANT_TOO_LARGE),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "string constant needs 65536 modified UTF-8 bytes; the class-file limit is 65535"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(SPAN));
    }

    @Test
    @DisplayName("factories reject blank details and byte counts within the limit")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LiteralDiagnostics.unrepresentable(LiteralTarget.JAVA, " ", SPAN))
                        .withMessage("detail must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LiteralDiagnostics.constantTooLarge(65_535, SPAN))
                        .withMessageContaining("must exceed 65535"));
    }

    @Test
    @DisplayName("factories reject every null reference parameter by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LiteralDiagnostics.unrepresentable(null, "a value", SPAN))
                        .withMessage("target"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LiteralDiagnostics.unrepresentable(LiteralTarget.JAVA, null, SPAN))
                        .withMessage("detail"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LiteralDiagnostics.unrepresentable(LiteralTarget.JAVA, "a value", null))
                        .withMessage("span"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LiteralDiagnostics.constantTooLarge(65_536, null))
                        .withMessage("span"));
    }
}

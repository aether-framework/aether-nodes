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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the fail-fast JVM emission exception boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitExceptionTest {

    @Test
    @DisplayName("exception retains one failure and renders its diagnostic eagerly")
    void retainsFailureAndDiagnostic() {
        final Diagnostic diagnostic = failureDiagnostic();
        final JvmEmitResult.Failed failure = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, null, List.of());
        final JvmEmitException exception = new JvmEmitException(failure);

        assertAll(
                () -> assertThat(exception).isInstanceOf(DiagnosticException.class),
                () -> assertThat(exception.failure()).isSameAs(failure),
                () -> assertThat(exception.diagnostics()).containsExactly(diagnostic),
                () -> assertThat(exception.getMessage()).isEqualTo(
                        "error[AN0720]: method `big()void` of `p.Big` needs 70001 bytes of bytecode; "
                                + "the class-file limit is 65535"),
                () -> assertThatNullPointerException().isThrownBy(() -> new JvmEmitException(null))
                        .withMessage("failure"));
    }

    /**
     * Creates one representative code-size failure diagnostic.
     *
     * @return an immutable locationless diagnostic
     */
    @NotNull
    private static Diagnostic failureDiagnostic() {
        return Diagnostic.builder(
                        JvmCodes.CODE_TOO_LARGE,
                        JvmCodes.CODE_TOO_LARGE.template().bind(
                                Arg.code("method", "big()void"), Arg.code("class", "p.Big"),
                                Arg.number("size", 70_001)))
                .help("split the guest function into smaller methods or move constant tables into class data")
                .build();
    }
}

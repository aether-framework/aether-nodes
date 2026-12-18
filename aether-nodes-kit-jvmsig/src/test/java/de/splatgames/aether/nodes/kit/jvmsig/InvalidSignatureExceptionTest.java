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

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the signature-specific diagnostic boundary exception.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InvalidSignatureExceptionTest {

    @Test
    @DisplayName("exception renders the first error and summarizes remaining errors")
    void rendersDiagnosticBatch() {
        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults()
                .method("void f(Strng first, Nope second)");
        final InvalidSignatureException exception = new InvalidSignatureException(
                result.diagnostics(), result.sourceMap());

        assertThat(exception)
                .isInstanceOf(DiagnosticException.class)
                .hasMessage("<signature>:1:8: error[AN1075]: cannot resolve type `Strng` (and 1 more error)");
        assertThat(exception.sourceMap()).isSameAs(result.sourceMap());
        assertThat(exception.diagnostics()).isSameAs(result.diagnostics());
    }

    @Test
    @DisplayName("constructor rejects null diagnostics")
    void rejectsNullDiagnostics() {
        assertThatNullPointerException().isThrownBy(() -> new InvalidSignatureException(null, null))
                .withMessage("diagnostics");
    }
}

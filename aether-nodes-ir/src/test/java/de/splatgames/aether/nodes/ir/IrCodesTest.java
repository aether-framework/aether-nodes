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

package de.splatgames.aether.nodes.ir;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the IR diagnostic declaration and committed allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IrCodesTest {

    @Test
    @DisplayName("the IR code space and lock file contain both declarations")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                IrCodes.class,
                Path.of("src/test/resources/aether-codes/AN/IrCodes.codes"),
                new CodeRange(550, 599, "IR"));

        assertAll(
                () -> assertThat(IrCodes.INVALID_IR.id()).isEqualTo("AN0550"),
                () -> assertThat(IrCodes.INVALID_IR.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(IrCodes.INVALID_IR.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(IrCodes.INVALID_IR.summary()).isEqualTo("invalid IR"),
                () -> assertThat(IrCodes.INVALID_IR.toString()).isEqualTo("AN0550"),
                () -> assertThat(IrCodes.PASS_FAILED.id()).isEqualTo("AN0551"),
                () -> assertThat(IrCodes.PASS_FAILED.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(IrCodes.PASS_FAILED.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(IrCodes.PASS_FAILED.summary())
                        .isEqualTo("a pass threw an unexpected exception"),
                () -> assertThat(IrCodes.PASS_FAILED.toString()).isEqualTo("AN0551"),
                () -> assertThat(IrCodes.PRESERVED_ANALYSIS_CHANGED.id()).isEqualTo("AN0552"),
                () -> assertThat(IrCodes.PRESERVED_ANALYSIS_CHANGED.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(IrCodes.PRESERVED_ANALYSIS_CHANGED.defaultSeverity()).isSameAs(Severity.BUG),
                () -> assertThat(IrCodes.PRESERVED_ANALYSIS_CHANGED.summary())
                        .isEqualTo("a preserved analysis result changed"),
                () -> assertThat(IrCodes.PRESERVED_ANALYSIS_CHANGED.toString()).isEqualTo("AN0552"),
                () -> assertThat(IrCodes.DATAFLOW_NOT_CONVERGED.id()).isEqualTo("AN0553"),
                () -> assertThat(IrCodes.DATAFLOW_NOT_CONVERGED.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(IrCodes.DATAFLOW_NOT_CONVERGED.defaultSeverity()).isSameAs(Severity.WARNING),
                () -> assertThat(IrCodes.DATAFLOW_NOT_CONVERGED.summary())
                        .isEqualTo("dataflow analysis did not converge"),
                () -> assertThat(IrCodes.DATAFLOW_NOT_CONVERGED.toString()).isEqualTo("AN0553"));
    }
}

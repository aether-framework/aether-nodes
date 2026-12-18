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

package de.splatgames.aether.nodes.analysis;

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
 * Verifies the analysis diagnostic declarations and committed allocation lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisCodesTest {

    @Test
    @DisplayName("the analysis code space and lock file contain the resolution diagnostics")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                AnalysisCodes.class,
                Path.of("src/test/resources/aether-codes/AN/AnalysisCodes.codes"),
                new CodeRange(520, 549, "analysis"));

        assertAll(
                () -> assertThat(AnalysisCodes.values()).containsExactly(
                        AnalysisCodes.DUPLICATE_DEFINITION,
                        AnalysisCodes.NAME_NOT_FOUND,
                        AnalysisCodes.AMBIGUOUS_NAME,
                        AnalysisCodes.INACCESSIBLE_NAME,
                        AnalysisCodes.UNRESOLVED_EDGE_TARGET,
                        AnalysisCodes.UNSTABLE_EDGE_TARGET,
                        AnalysisCodes.RESOLUTION_NOT_CONVERGED,
                        AnalysisCodes.TYPE_MISMATCH,
                        AnalysisCodes.INFINITE_TYPE,
                        AnalysisCodes.TYPE_TOO_LARGE),
                () -> assertThat(AnalysisCodes.DUPLICATE_DEFINITION.id()).isEqualTo("AN0520"),
                () -> assertThat(AnalysisCodes.DUPLICATE_DEFINITION.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.DUPLICATE_DEFINITION.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.DUPLICATE_DEFINITION.summary())
                        .isEqualTo("a name is defined multiple times"),
                () -> assertThat(AnalysisCodes.DUPLICATE_DEFINITION.toString()).isEqualTo("AN0520"),
                () -> assertThat(AnalysisCodes.NAME_NOT_FOUND.id()).isEqualTo("AN0521"),
                () -> assertThat(AnalysisCodes.NAME_NOT_FOUND.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.NAME_NOT_FOUND.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.NAME_NOT_FOUND.summary()).isEqualTo("a name cannot be found"),
                () -> assertThat(AnalysisCodes.NAME_NOT_FOUND.toString()).isEqualTo("AN0521"),
                () -> assertThat(AnalysisCodes.AMBIGUOUS_NAME.id()).isEqualTo("AN0522"),
                () -> assertThat(AnalysisCodes.AMBIGUOUS_NAME.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.AMBIGUOUS_NAME.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.AMBIGUOUS_NAME.summary()).isEqualTo("a name is ambiguous"),
                () -> assertThat(AnalysisCodes.AMBIGUOUS_NAME.toString()).isEqualTo("AN0522"),
                () -> assertThat(AnalysisCodes.INACCESSIBLE_NAME.id()).isEqualTo("AN0523"),
                () -> assertThat(AnalysisCodes.INACCESSIBLE_NAME.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.INACCESSIBLE_NAME.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.INACCESSIBLE_NAME.summary()).isEqualTo("a name is not accessible"),
                () -> assertThat(AnalysisCodes.INACCESSIBLE_NAME.toString()).isEqualTo("AN0523"),
                () -> assertThat(AnalysisCodes.UNRESOLVED_EDGE_TARGET.id()).isEqualTo("AN0524"),
                () -> assertThat(AnalysisCodes.UNRESOLVED_EDGE_TARGET.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.UNRESOLVED_EDGE_TARGET.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.UNRESOLVED_EDGE_TARGET.summary())
                        .isEqualTo("an edge target cannot be resolved"),
                () -> assertThat(AnalysisCodes.UNSTABLE_EDGE_TARGET.id()).isEqualTo("AN0525"),
                () -> assertThat(AnalysisCodes.UNSTABLE_EDGE_TARGET.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.UNSTABLE_EDGE_TARGET.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.UNSTABLE_EDGE_TARGET.summary())
                        .isEqualTo("an edge target depends on resolution order"),
                () -> assertThat(AnalysisCodes.RESOLUTION_NOT_CONVERGED.id()).isEqualTo("AN0526"),
                () -> assertThat(AnalysisCodes.RESOLUTION_NOT_CONVERGED.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.RESOLUTION_NOT_CONVERGED.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.RESOLUTION_NOT_CONVERGED.summary())
                        .isEqualTo("name resolution did not converge"),
                () -> assertThat(AnalysisCodes.TYPE_MISMATCH.id()).isEqualTo("AN0540"),
                () -> assertThat(AnalysisCodes.TYPE_MISMATCH.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.TYPE_MISMATCH.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.TYPE_MISMATCH.summary()).isEqualTo("types do not match"),
                () -> assertThat(AnalysisCodes.TYPE_MISMATCH.toString()).isEqualTo("AN0540"),
                () -> assertThat(AnalysisCodes.INFINITE_TYPE.id()).isEqualTo("AN0541"),
                () -> assertThat(AnalysisCodes.INFINITE_TYPE.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.INFINITE_TYPE.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.INFINITE_TYPE.summary()).isEqualTo("a type would contain itself"),
                () -> assertThat(AnalysisCodes.INFINITE_TYPE.toString()).isEqualTo("AN0541"),
                () -> assertThat(AnalysisCodes.TYPE_TOO_LARGE.id()).isEqualTo("AN0542"),
                () -> assertThat(AnalysisCodes.TYPE_TOO_LARGE.space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(AnalysisCodes.TYPE_TOO_LARGE.defaultSeverity()).isSameAs(Severity.ERROR),
                () -> assertThat(AnalysisCodes.TYPE_TOO_LARGE.summary()).isEqualTo("a type is too large to check"),
                () -> assertThat(AnalysisCodes.TYPE_TOO_LARGE.toString()).isEqualTo("AN0542"));
    }
}

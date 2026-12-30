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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies build-engine diagnostic code bindings and stable message details.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildDiagnosticsTest {

    @Test
    @DisplayName("binds every build failure factory to its declared code")
    void bindsCodes() {
        final UnitId unit = new UnitId("r", "a");
        final List<Diagnostic> diagnostics = List.of(
                BuildDiagnostics.internalCompilerError(
                        "r:a", new IllegalStateException("s3cr3t-marker"), "report note"),
                BuildDiagnostics.internalErrorAfterErrors(2L),
                BuildDiagnostics.cacheVerificationFailed(unit, "output a differs"),
                BuildDiagnostics.unorderedInterfaceCollection(unit, "members"),
                BuildDiagnostics.unknownJobExecutor("external:x:0", "x"),
                BuildDiagnostics.jobFailed("package:jar", "failed"),
                BuildDiagnostics.compilationCancelled(),
                BuildDiagnostics.outOfMemory("r:a"),
                BuildDiagnostics.stackExhausted("r:a"));

        assertThat(diagnostics).extracting(Diagnostic::code).containsExactly(
                DriverCodes.INTERNAL_COMPILER_ERROR,
                DriverCodes.INTERNAL_ERROR_AFTER_ERRORS,
                DriverCodes.CACHE_VERIFICATION_FAILED,
                DriverCodes.UNORDERED_INTERFACE_COLLECTION,
                DriverCodes.UNKNOWN_JOB_EXECUTOR,
                DriverCodes.JOB_FAILED,
                DriverCodes.COMPILATION_CANCELLED,
                DriverCodes.OUT_OF_MEMORY,
                DriverCodes.STACK_EXHAUSTED);
        assertAll(
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("internal compiler error while compiling r:a: "
                                + "`java.lang.IllegalStateException`"),
                () -> assertThat(diagnostics.getFirst().notes().getFirst().message().toPlainString())
                        .isEqualTo("report note"),
                () -> assertThat(diagnostics.get(1).message().toPlainString())
                        .isEqualTo("an internal error occurred after 2 errors had been reported"));
    }
}

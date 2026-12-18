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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies isolation diagnostic declarations, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationCodesTest {

    @Test
    @DisplayName("the isolation code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                IsolationCodes.class,
                Path.of("src/test/resources/aether-codes/AN/IsolationCodes.codes"),
                new CodeRange(792, 799, "process.isolation"));

        final String[] ids = {
            "AN0792", "AN0793", "AN0794", "AN0795", "AN0796", "AN0797", "AN0798", "AN0799"
        };
        final String[] summaries = {
            "a worker process failed to start",
            "an isolated evaluation exceeded a hard limit",
            "a worker process failed",
            "a worker process violated the protocol",
            "a class is missing from the worker class path",
            "a managed AOT cache could not be used",
            "invalid worker diagnostics were dropped",
            "worker log output was truncated"
        };
        final Severity[] severities = {
            Severity.BUG,
            Severity.ERROR,
            Severity.BUG,
            Severity.BUG,
            Severity.ERROR,
            Severity.WARNING,
            Severity.WARNING,
            Severity.WARNING
        };
        final List<List<String>> parameters = List.of(
                List.of("detail"),
                List.of("limit"),
                List.of("failure", "detail"),
                List.of("detail"),
                List.of("class"),
                List.of("path", "detail"),
                List.of("count"),
                List.of("limit"));
        final IsolationCodes[] codes = IsolationCodes.values();
        assertThat(codes).hasSize(8);
        for (int index = 0; index < codes.length; index++) {
            final IsolationCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isEqualTo(severities[current]),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }
}

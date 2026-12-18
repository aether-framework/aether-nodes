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

package de.splatgames.aether.nodes.process.exec;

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
 * Verifies execution diagnostic declarations, explanations, and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecCodesTest {

    @Test
    @DisplayName("the execution code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                ExecCodes.class,
                Path.of("src/test/resources/aether-codes/AN/ExecCodes.codes"),
                new CodeRange(780, 784, "process.exec"));

        final String[] ids = {"AN0780", "AN0781", "AN0782", "AN0783", "AN0784"};
        final String[] summaries = {
            "a program could not be started",
            "a program exceeded its time limit",
            "a program exceeded its output limit",
            "processes survived termination",
            "a program exited with a failure code"
        };
        final List<List<String>> parameters = List.of(
                List.of("program", "reason"),
                List.of("program", "timeout"),
                List.of("program", "limit"),
                List.of("count", "program"),
                List.of("program", "code"));
        final ExecCodes[] codes = ExecCodes.values();
        assertThat(codes).hasSize(5);
        for (int index = 0; index < codes.length; index++) {
            final ExecCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isEqualTo(
                            current == 3 ? Severity.WARNING : Severity.ERROR),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }
}

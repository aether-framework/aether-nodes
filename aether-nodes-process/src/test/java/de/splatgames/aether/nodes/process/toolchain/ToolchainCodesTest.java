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

package de.splatgames.aether.nodes.process.toolchain;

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
 * Verifies toolchain diagnostic declarations, explanations and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolchainCodesTest {

    @Test
    @DisplayName("the toolchain code range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                ToolchainCodes.class,
                Path.of("src/test/resources/aether-codes/AN/ToolchainCodes.codes"),
                new CodeRange(785, 791, "process.toolchain"));

        final String[] ids = {"AN0785", "AN0786", "AN0787", "AN0788", "AN0789", "AN0790", "AN0791"};
        final String[] summaries = {
            "a required tool is not installed",
            "a tool is outside the supported LLVM versions",
            "a tool rejected generated code",
            "a tool warned about generated code",
            "a tool crashed",
            "linking failed because a symbol is undefined",
            "tool output could not be interpreted"
        };
        final List<List<String>> parameters = List.of(
                List.of("tool"),
                List.of("tool", "version", "minimum", "maximum"),
                List.of("tool", "message"),
                List.of("tool", "message"),
                List.of("tool", "detail"),
                List.of("symbol"),
                List.of("count", "tool"));
        final Severity[] severities = {
            Severity.ERROR,
            Severity.ERROR,
            Severity.BUG,
            Severity.WARNING,
            Severity.BUG,
            Severity.ERROR,
            Severity.WARNING
        };
        final ToolchainCodes[] codes = ToolchainCodes.values();
        assertThat(codes).hasSize(7);
        for (int index = 0; index < codes.length; index++) {
            final ToolchainCodes code = codes[index];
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

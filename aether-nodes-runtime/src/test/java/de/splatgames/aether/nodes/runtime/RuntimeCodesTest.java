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

package de.splatgames.aether.nodes.runtime;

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
 * Verifies runtime diagnostic declarations, templates, explanations and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuntimeCodesTest {

    @Test
    @DisplayName("the runtime range and lock contain every active declaration")
    void verifiesDeclarationAndLockFile() {
        CodeSpaceVerifier.assertValid(
                RuntimeCodes.class,
                Path.of("src/test/resources/aether-codes/AN/RuntimeCodes.codes"),
                new CodeRange(620, 699, "runtime"));

        final String[] ids = {
            "AN0650", "AN0651", "AN0652", "AN0653", "AN0654",
            "AN0655", "AN0656", "AN0657", "AN0658", "AN0659",
            "AN0660", "AN0661", "AN0662", "AN0663"
        };
        final String[] summaries = {
            "an evaluation exceeded its step limit",
            "an evaluation exceeded its call depth limit",
            "an evaluation exhausted the native stack",
            "an evaluation exceeded its allocation limit",
            "an evaluation exceeded its heap allocation guard",
            "an evaluation exceeded its output limit",
            "an evaluation exceeded its deadline",
            "an evaluation was cancelled",
            "an evaluation depends on its own result",
            "a capability was not granted to an evaluation",
            "evaluation code threw an unexpected exception",
            "an evaluation did not stop after being stopped",
            "the heap allocation guard cannot be enforced",
            "guest code continued after an evaluation abort"
        };
        final Severity[] severities = {
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR,
            Severity.BUG, Severity.BUG, Severity.WARNING, Severity.BUG
        };
        final List<List<String>> parameters = List.of(
                List.of("limit"),
                List.of("limit"),
                List.of("depth"),
                List.of("limit", "requested"),
                List.of("limit"),
                List.of("limit"),
                List.of("limit"),
                List.of(),
                List.of("description"),
                List.of("capability"),
                List.of("type", "message"),
                List.of("grace", "reason"),
                List.of("reason"),
                List.of());
        final RuntimeCodes[] codes = RuntimeCodes.values();
        assertThat(codes).hasSize(14);
        for (int index = 0; index < codes.length; index++) {
            final RuntimeCodes code = codes[index];
            final int current = index;
            assertAll(
                    () -> assertThat(code.id()).isEqualTo(ids[current]),
                    () -> assertThat(code.toString()).isEqualTo(ids[current]),
                    () -> assertThat(code.summary()).isEqualTo(summaries[current]),
                    () -> assertThat(code.defaultSeverity()).isSameAs(severities[current]),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.template().parameterNames())
                            .containsExactlyElementsOf(parameters.get(current)));
        }
    }
}

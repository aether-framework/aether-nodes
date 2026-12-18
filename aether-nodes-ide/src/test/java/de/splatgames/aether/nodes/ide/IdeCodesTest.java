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

package de.splatgames.aether.nodes.ide;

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
 * Verifies IDE diagnostic declarations, templates, explanations and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IdeCodesTest {

    @Test
    @DisplayName("the IDE code range and lock contain every active declaration")
    void verifiesDeclarationsAndLockFile() {
        CodeSpaceVerifier.assertValid(
                IdeCodes.class,
                Path.of("src/test/resources/aether-codes/AN/IdeCodes.codes"),
                new CodeRange(950, 959, "ide"));

        final String[] ids = {"AN0950", "AN0951", "AN0952", "AN0953"};
        final String[] summaries = {
            "language feature provider failed",
            "document exceeds the size limit",
            "incremental relexing diverged",
            "diagnostic location outside the workspace"
        };
        final Severity[] severities = {
            Severity.BUG, Severity.WARNING, Severity.BUG, Severity.WARNING
        };
        final List<List<String>> parameters = List.of(
                List.of("feature", "path", "exception"),
                List.of("path", "length", "limit"),
                List.of("path", "difference"),
                List.of("unit"));
        final IdeCodes[] codes = IdeCodes.values();

        assertThat(codes).hasSize(4);
        for (int index = 0; index < codes.length; index++) {
            final IdeCodes code = codes[index];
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

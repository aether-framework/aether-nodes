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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies LSP diagnostic-mapping codes, explanations and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDiagnosticCodesTest {

    @Test
    @DisplayName("the LSP diagnostic-mapping range and lock contain every active declaration")
    void verifiesDeclarationsAndLock() {
        CodeSpaceVerifier.assertValid(LspDiagnosticCodes.class,
                Path.of("src/test/resources/aether-codes/AN/LspDiagnosticCodes.codes"),
                new CodeRange(990, 999, "lsp.convert"));

        assertThat(LspDiagnosticCodes.values()).extracting(LspDiagnosticCodes::id)
                .containsExactly("AN0990", "AN0991");
        assertThat(LspDiagnosticCodes.DIAGNOSTICS_OMITTED.template().parameterNames())
                .containsExactly("count", "limit");
        assertThat(LspDiagnosticCodes.INCLUDED_FILE_ERRORS.template().parameterNames())
                .containsExactly("path", "count");
    }

    @Test
    @DisplayName("AN0990 has a well-formed classpath explanation")
    void omittedDiagnosticsHasExplanation() {
        final String explanation = CodeSpace.FRAMEWORK.explanation(LspDiagnosticCodes.DIAGNOSTICS_OMITTED);

        assertThat(explanation)
                .isNotNull()
                .startsWith("# AN0990\n\n")
                .contains("```text\n1 more diagnostic not shown in this file (limit 500)\n```")
                .doesNotContain("info[AN0990]")
                .endsWith("\n");
    }

    @Test
    @DisplayName("AN0991 has an explanation resource")
    void hasRequiredExplanation() throws Exception {
        try (java.io.InputStream stream = LspDiagnosticCodes.class.getResourceAsStream(
                "/META-INF/aether-nodes/explain/AN/AN0991.md")) {
            assertThat(stream).isNotNull();
        }
    }
}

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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies LSP diagnostics, explanations and lock allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspCodesTest {

    @Test
    @DisplayName("the LSP code range and lock contain every active declaration")
    void verifiesDeclarationsAndLock() {
        CodeSpaceVerifier.assertValid(LspCodes.class,
                Path.of("src/test/resources/aether-codes/AN/LspCodes.codes"),
                new CodeRange(970, 989, "lsp"));

        assertThat(LspCodes.values()).extracting(LspCodes::id).containsExactly(
                "AN0970", "AN0971", "AN0972", "AN0973", "AN0974", "AN0975", "AN0976", "AN0977");
        assertThat(LspCodes.RANGE_CLAMPED.template().parameterNames()).containsExactly("uri");
        assertThat(LspCodes.VERSION_NOT_NEWER.template().parameterNames())
                .containsExactly("version", "uri", "current");
    }

    @Test
    @DisplayName("every error or warning declaration has an explanation resource")
    void hasRequiredExplanations() throws Exception {
        for (final LspCodes code : LspCodes.values()) {
            if (code == LspCodes.REQUEST_FAILED) {
                continue;
            }
            try (java.io.InputStream stream = LspCodes.class.getResourceAsStream(
                    "/META-INF/aether-nodes/explain/AN/" + code.id() + ".md")) {
                assertThat(stream).as(code.id()).isNotNull();
            }
        }
    }
}

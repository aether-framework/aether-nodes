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
package de.splatgames.aether.nodes.examples.snippets.lsp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies deterministic values returned by the diagnostics and highlighting snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class DiagnosticsHighlightingSnippetsTest {

    @Test
    @DisplayName("diagnostics and highlighting snippets return their documented literal values")
    void returnsDocumentedValues() {
        assertAll(
                () -> assertEquals("LanguageServer[language=tiny, started=false]",
                        DiagnosticsHighlightingSnippets.diagnosticSettings().toString()),
                () -> assertEquals(
                        "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                                + "\"end\":{\"line\":0,\"character\":3}},\"severity\":2,"
                                + "\"code\":\"AN0005\",\"source\":\"Aether Nodes\","
                                + "\"message\":\"invalid bytes replaced\",\"data\":{\"an\":1}}",
                        DiagnosticsHighlightingSnippets.diagnosticMapping()),
                () -> assertArrayEquals(new int[]{0, 0, 2, 15, 0, 0, 3, 2, 8, 1, 1, 0, 2, 19, 0},
                        DiagnosticsHighlightingSnippets.semanticTokensEncoding()),
                () -> assertEquals("AN0100", DiagnosticsHighlightingSnippets.publishedDiagnostics()));
    }
}

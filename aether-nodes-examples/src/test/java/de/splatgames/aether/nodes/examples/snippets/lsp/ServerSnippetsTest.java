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
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies deterministic return values from all compiled language-server snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
final class ServerSnippetsTest {

    @Test
    @DisplayName("language-server snippets return their documented literal values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(2, ServerSnippets.languageServerMain(new String[]{"--pipe=x"})),
                () -> assertEquals("3:0", ServerSnippets.lspTestClientSession()),
                () -> assertEquals("\"alpha\"", ServerSnippets.typedFileRequest()),
                () -> assertEquals("1:null", ServerSnippets.reloadedDocumentRequest()),
                () -> assertEquals("0:-32801:1", ServerSnippets.closedFileRequest()),
                () -> assertEquals("alpha, alphabet", ServerSnippets.completionRequest()),
                () -> assertEquals("0:1", ServerSnippets.editorSettings()),
                () -> assertEquals("{\"lint\":\"strict\"}", ServerSnippets.initializeHook()),
                () -> assertEquals("index ready", ServerSnippets.clientLogMessage()),
                () -> assertEquals("1:0:3", ServerSnippets.positionConversion()),
                () -> assertEquals("file:///ws/cä.tiny:file:///ws/c%C3%A4.tiny",
                        ServerSnippets.documentUriCanonicalization()));
    }
}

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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled LSP snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProtocolSnippetsTest {

    @Test
    @DisplayName("capability lookup reports its documented literal result")
    void capabilityLookupReportsDocumentedResult() {
        assertEquals("true:false", ProtocolSnippets.capabilityLookup());
        assertEquals("4:let answer = 42;", ProtocolSnippets.didChangeDecode());
        assertEquals("main:1:value", ProtocolSnippets.documentSymbolTree());
    }
}

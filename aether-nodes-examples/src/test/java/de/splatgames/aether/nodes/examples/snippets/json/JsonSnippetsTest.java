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

package de.splatgames.aether.nodes.examples.snippets.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled JSON facade and value snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonSnippetsTest {

    @Test
    @DisplayName("JSON snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals("port 8080", JsonSnippets.readJson()),
                () -> assertEquals(
                        "{\"name\":\"Aether\",\"versions\":[1,2],\"active\":true}",
                        JsonSnippets.buildJson()),
                () -> assertEquals("6", JsonSnippets.pullReader()),
                () -> assertEquals(
                        "{\"method\":\"textDocument/didOpen\",\"params\":{\"version\":1}}",
                        JsonSnippets.streamWriter()),
                () -> assertEquals("{\"mode\":\"safe\"}", JsonSnippets.jsonLimits()),
                () -> assertEquals("AN0920 at 3", JsonSnippets.parseOrThrow()),
                () -> assertEquals(
                        "9007199254740993 / 9.007199254740992E15",
                        JsonSnippets.numberPrecision()));
    }
}

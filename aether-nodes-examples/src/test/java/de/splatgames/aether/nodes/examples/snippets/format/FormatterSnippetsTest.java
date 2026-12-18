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

package de.splatgames.aether.nodes.examples.snippets.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled concrete-syntax formatter and line-diff snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatterSnippetsTest {

    @Test
    @DisplayName("formatter snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals(
                        "# server\n[server]\nport = 80\n\nhost = x\n",
                        FormatterSnippets.formatterFormat()),
                () -> assertEquals("AN0906 changed=false", FormatterSnippets.formatterOptions()),
                () -> assertEquals("0..10 -> \"a = 1\\n\"", FormatterSnippets.formatterEdits()),
                () -> assertEquals(
                        "2..4 -> \"B\\n\"\n6..6 -> \"d\\n\"",
                        FormatterSnippets.textDiffMinimalEdits()));
    }
}

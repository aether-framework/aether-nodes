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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the values stated beside compiled positioned syntax-tree snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxTreeSnippetsTest {

    @Test
    @DisplayName("positioned syntax-tree snippet comments match their returned values")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals(
                        List.of("name", TextRange.of(0, 4), TextRange.of(0, 4)),
                        SyntaxTreeSnippets.redNavigate()),
                () -> assertEquals("b", SyntaxTreeSnippets.redTokenAtOffset()),
                () -> assertEquals("FILE@0..1\n  IDENT@0..1 \"x\"\n", SyntaxTreeSnippets.redDumpIndented()),
                () -> assertTrue(SyntaxTreeSnippets.redPointer()),
                () -> assertEquals("new", SyntaxTreeSnippets.redReplaceWith()),
                () -> assertEquals(List.of("FILE", "ENTRY"), SyntaxTreeSnippets.redWalk()));
    }
}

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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every result comment beside the compiled comment-syntax snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentSyntaxSnippetsTest {

    @Test
    @DisplayName("the comment syntax snippet recognizes its documented prefix lengths and indented line")
    void recognizesPrefixesAndIndentedLine() {
        assertEquals(java.util.List.of(1, 2, true), CommentSyntaxSnippets.commentSyntaxPrefixes());
    }

    @Test
    @DisplayName("the inline comment snippet finds only its whitespace-preceded marker")
    void recognizesInlinePlacement() {
        assertEquals(java.util.List.of(6, 4), CommentSyntaxSnippets.commentSyntaxInline());
    }
}

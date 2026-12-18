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

/**
 * Verifies the values stated beside compiled batch syntax-edit snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditSnippetsTest {

    @Test
    @DisplayName("batch syntax-edit snippet comments match their returned values")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals("new ", EditSnippets.editReplaceToken()),
                () -> assertEquals(
                        "FILE@0..2\n  IDENT@0..1 \"x\"\n  IDENT@1..2 \"b\"\n",
                        EditSnippets.editBatchInsert()),
                () -> assertEquals("new", EditSnippets.editTextEdits()),
                () -> assertEquals(List.of(), EditSnippets.editVerifyReparse()),
                () -> assertEquals(
                        List.of(true, TextRange.of(4, 5)),
                        EditSnippets.editMapAcrossEdit()));
    }
}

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

package de.splatgames.aether.nodes.examples.snippets.ide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies literal return values from every compiled rename snippet.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameSnippetsTest {

    @Test
    @DisplayName("rename snippets return their documented values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(List.of("0 -> x, 6 -> x", "the word `bcd` is already used[2]"),
                        RenameSnippets.renameProvider()),
                () -> assertEquals(List.of("0 -> x, 6 -> x", "a use of this name comes out of the macro `SWAP`[]"),
                        RenameSnippets.renameMacroUses()),
                () -> assertEquals("max size", RenameSnippets.renameTargetPlaceholder()),
                () -> assertEquals("the name `limit` is already used[12]", RenameSnippets.renameRefusalPlace()));
    }
}

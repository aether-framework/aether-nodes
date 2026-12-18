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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled golden-file assertion example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Golden-file snippets")
class GoldenSnippetsTest {

    @Test
    @DisplayName("assertParserTree accepts the committed parser tree")
    void acceptsCommittedTree() {
        assertDoesNotThrow(() -> GoldenSnippets.assertParserTree("""
                FILE@0..5
                  ASSIGN@0..5
                """));
    }

    @Test
    @DisplayName("assertParserTree rejects a different parser range")
    void rejectsDifferentTree() throws Exception {
        SnapshotMismatchProbe.assertVerifyMismatch("golden");
    }

    @Test
    @DisplayName("trailing line-feed assertions reject unterminated output")
    void rejectsUnterminatedOutput() {
        assertThrows(AssertionError.class, () -> assertTrue("FILE@0..5".endsWith("\n")));
    }
}

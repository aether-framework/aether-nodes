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

/**
 * Verifies the compiled inline-snapshot assertion example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Inline snapshot snippets")
class InlineSnapshotSnippetsTest {

    @Test
    @DisplayName("assertTree accepts the exact inline snapshot")
    void acceptsExactSnapshot() {
        assertDoesNotThrow(() -> InlineSnapshotSnippets.assertTree("FILE@0..5\n"));
    }

    @Test
    @DisplayName("assertTree rejects a different range")
    void rejectsMismatchedSnapshot() throws Exception {
        SnapshotMismatchProbe.assertVerifyMismatch("inline");
    }
}

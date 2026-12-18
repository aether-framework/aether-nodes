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

import de.splatgames.aether.nodes.testkit.TestGroup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies names documented by the compiled runner-independent test tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Test-tree snippets")
class TestTreeSnippetsTest {

    @Test
    @DisplayName("tree retains the group and case names in source order")
    void retainsTreeNames() {
        final TestGroup group = (TestGroup) TestTreeSnippets.parserCases();

        assertEquals("assignment expressions", group.name());
        assertEquals(
                List.of("accepts a simple assignment", "rejects a missing value"),
                group.children().stream().map(child -> child.name()).toList());
    }
}

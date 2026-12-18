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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal values stated beside compiled attribute snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeSnippetsTest {

    @Test
    @DisplayName("attribute snippet comments match their returned values")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals(500L, AttributeSnippets.attributeMemoize()),
                () -> assertEquals("/docs/guide.md", AttributeSnippets.attributeInherited()),
                () -> assertEquals(5, AttributeSnippets.attributeCircular()),
                () -> assertEquals("AN0310", AttributeSnippets.attributeCycleReport()));
    }
}

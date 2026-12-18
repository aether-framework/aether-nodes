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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every result comment beside the compiled line-shape snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineShapeSnippetsTest {

    @Test
    @DisplayName("the classifier snippet selects the documented shape component texts")
    void classifiesStructuralShapes() {
        assertEquals(
                List.of("generated", "server", "host", "example.org"),
                LineShapeSnippets.lineClassifierShapes());
    }

    @Test
    @DisplayName("the section snippet extracts the documented raw qualifier")
    void extractsSectionQualifier() {
        assertEquals(List.of("remote", "origin"), LineShapeSnippets.sectionQualifier());
    }
}

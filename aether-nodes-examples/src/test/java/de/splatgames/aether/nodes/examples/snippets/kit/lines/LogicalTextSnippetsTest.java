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

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies every result comment in the joined-route logical text snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogicalTextSnippetsTest {

    @Test
    @DisplayName("registers logical text and maps the value token to its physical span")
    void registersAndMapsLogicalText() {
        final LogicalTextSnippets.Result result = LogicalTextSnippets.logicalTextRegister();

        assertAll(
                () -> assertEquals("key = value\n", result.text()),
                () -> assertEquals(Span.of(0, 6, 13), result.physicalSpan()));
    }

    @Test
    @DisplayName("rejects null joined-route result components")
    void rejectsNullResultComponents() {
        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new LogicalTextSnippets.Result(null, Span.empty(SourceId.of(0), 0))),
                () -> assertThrows(NullPointerException.class,
                        () -> new LogicalTextSnippets.Result("text", null)));
    }
}

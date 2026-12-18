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

import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Verifies every result comment beside the compiled logical-line snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineSnippetsTest {

    @Test
    @DisplayName("backslash continuation produces the documented texts")
    void verifiesBackslashContinuation() {
        assertEquals(
                List.of("path = /usr/    local", "name = x"),
                LogicalLineSnippets.logicalLineBackslash());
    }

    @Test
    @DisplayName("indentation continuation produces the documented texts")
    void verifiesIndentationContinuation() {
        assertEquals(
                List.of("message = first\nsecond", "next = value"),
                LogicalLineSnippets.logicalLineIndentation());
    }

    @Test
    @DisplayName("offset mapping produces the documented pieces and physical span")
    void verifiesOffsetMapping() {
        final List<Object> values = LogicalLineSnippets.logicalLineOffsets();
        final LogicalLine line = assertInstanceOf(LogicalLine.class, values.get(0));
        final TextRange first = assertInstanceOf(TextRange.class, values.get(1));
        final TextRange second = assertInstanceOf(TextRange.class, values.get(2));
        final Span whole = assertInstanceOf(Span.class, values.get(3));

        assertAll(
                () -> assertEquals("ab", line.text()),
                () -> assertEquals(0, first.start()),
                () -> assertEquals(1, first.end()),
                () -> assertEquals(3, second.start()),
                () -> assertEquals(4, second.end()),
                () -> assertEquals(0, whole.start()),
                () -> assertEquals(4, whole.end()));
    }
}

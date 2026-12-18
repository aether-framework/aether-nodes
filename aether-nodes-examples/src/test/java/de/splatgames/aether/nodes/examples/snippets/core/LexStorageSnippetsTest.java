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

import de.splatgames.aether.nodes.lex.TokenFlags;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the values claimed by compiled token-storage snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexStorageSnippetsTest {

    @Test
    @DisplayName("token buffer construction exposes count text and derived line flag")
    void buildsTokenBuffer() {
        assertEquals(List.of(6, "sum", TokenFlags.AT_LINE_START), LexStorageSnippets.buildTokenBuffer());
    }

    @Test
    @DisplayName("token buffer dump matches its literal golden")
    void dumpsTokenBuffer() {
        assertEquals(List.of("IDENT@1..2 \"x\" [JOINT_WITH_NEXT]\nEOF@2..2 \"\"\n", true),
                LexStorageSnippets.tokenBufferDump());
    }

    @Test
    @DisplayName("token slice contains two tokens and synthetic EOF")
    void slicesTokenBuffer() {
        assertEquals(List.of(3, "+", true), LexStorageSnippets.tokenBufferSlice());
    }

    @Test
    @DisplayName("shifted tail reuse widens the relexed prefix and preserves copied spelling")
    void appendsShiftedTail() {
        assertEquals(List.of(4, "ab", "b"), LexStorageSnippets.appendShiftedTail());
    }

    @Test
    @DisplayName("composed character class accepts identifier and sigil but not EOF")
    void composesCharacterClass() {
        assertEquals(List.of(true, true, false), LexStorageSnippets.charClassCompose());
    }

    @Test
    @DisplayName("text-flow check reports the bidi override offset and code point")
    void findsTextFlowControl() {
        assertEquals(List.of(5, 0x202E), LexStorageSnippets.textFlowCheck());
    }

    @Test
    @DisplayName("mode stack round trip restores base and interns nested frame")
    void internsLexerModes() {
        final List<Object> result = LexStorageSnippets.lexModes();

        assertAll(
                () -> assertEquals(List.of(true, 1), result.subList(0, 2)),
                () -> assertEquals("Interpolation[braceDepth=1]", result.get(2).toString()));
    }
}

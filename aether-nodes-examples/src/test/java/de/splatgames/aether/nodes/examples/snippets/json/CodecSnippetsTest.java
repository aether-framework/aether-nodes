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

package de.splatgames.aether.nodes.examples.snippets.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled explicit-codec snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodecSnippetsTest {

    @Test
    @DisplayName("codec snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals("2,3 -> {\"x\":2,\"y\":3}", CodecSnippets.pointCodec()),
                () -> assertEquals("expected a number at /range/start", CodecSnippets.decodeFailure()),
                () -> assertEquals("[1, 2, 3] -> [1,2,3]", CodecSnippets.listCodec()),
                () -> assertEquals(
                        "expected an integer in [0, 2147483647], found -1 at /1",
                        CodecSnippets.listFailure()),
                () -> assertEquals(
                        "Task[title=ship, level=LOW, owner=null] -> {\"title\":\"ship\",\"level\":\"low\"}",
                        CodecSnippets.recordCodec()),
                () -> assertEquals(
                        "expected a known Level value, found \"urgent\" at /levels/1",
                        CodecSnippets.fieldFailure()));
    }
}

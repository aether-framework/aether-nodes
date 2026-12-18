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

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every literal value claimed by the compiled event-parser snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserSnippetsTest {

    @Test
    @DisplayName("event recording and preceding produce their literal tree dumps")
    void recordsEventTrees() {
        final String eventDump = ParserSnippets.eventParse();
        Golden.assertMatches(Path.of("src/test/resources/examples/snippets/parser/events.txt"), eventDump);
        assertAll(
                () -> assertEquals("""
                        ROOT@0..3
                          IDENT@0..1 "a"
                          PLUS@1..2 "+"
                          IDENT@2..3 "b"
                          EOF@3..3 ""
                        """, eventDump),
                () -> assertEquals("""
                        ROOT@0..9
                          BINARY@0..9
                            BINARY@0..5
                              EXPR@0..1
                                IDENT@0..1 "a"
                              PLUS@2..3 "+"
                              EXPR@4..5
                                IDENT@4..5 "b"
                            PLUS@6..7 "+"
                            EXPR@8..9
                              IDENT@8..9 "c"
                          EOF@9..9 ""
                        """, ParserSnippets.precedeBinary()));
    }

    @Test
    @DisplayName("building and counting sinks return their literal values")
    void replaysIntoCustomSinks() {
        assertAll(
                () -> assertEquals("ROOT(BINARY(BINARY(EXPR(a),EXPR(b)),EXPR(c)))",
                        ParserSnippets.buildRecordTree()),
                () -> assertEquals(4, ParserSnippets.countingSink()));
    }

    @Test
    @DisplayName("tracing and value mode return their literal values")
    void tracesAndEvaluatesWithoutEvents() {
        assertAll(
                () -> assertEquals("""
                        open 0
                        consume 0 IDENT 1
                        complete 0 ROOT
                        """, ParserSnippets.traceParse()),
                () -> assertEquals(3, ParserSnippets.valueModeParse()));
    }
}

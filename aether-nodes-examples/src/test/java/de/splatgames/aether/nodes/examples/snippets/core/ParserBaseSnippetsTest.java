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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every literal value claimed by the compiled beginner-grammar snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserBaseSnippetsTest {

    @Test
    @DisplayName("signature and list snippets return their literal recovered values")
    void parsesSignatureAndList() {
        assertAll(
                () -> assertEquals(
                        "Signature[returnType=void, name=foo, parameters=[String s, int[] a]]",
                        ParserBaseSnippets.signatureParser().toString()),
                () -> assertEquals("x/y/z", ParserBaseSnippets.separatedList()));
    }

    @Test
    @DisplayName("literal decoding and printing tracer snippets return their exact diagnostics and lines")
    void decodesAndTraces() {
        assertAll(
                () -> assertEquals("integer literal is too large for `long`",
                        ParserBaseSnippets.takeLongLiteral()),
                () -> assertEquals("""
                        open #0
                          peek @0 IDENT (expected)
                          consume @0 IDENT
                        complete #0 ROOT
                        """, ParserBaseSnippets.printingTracer()));
    }

    @Test
    @DisplayName("large-stack snippet runs on the named platform worker")
    void runsOnLargeStackWorker() {
        assertTrue(ParserBaseSnippets.largeStackParse());
    }
}

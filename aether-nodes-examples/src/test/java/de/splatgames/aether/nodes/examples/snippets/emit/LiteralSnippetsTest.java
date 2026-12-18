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

package de.splatgames.aether.nodes.examples.snippets.emit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal outcomes claimed by compiled literal-spelling snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralSnippetsTest {

    @Test
    @DisplayName("literal snippets produce their documented values")
    void snippetsProduceDocumentedValues() {
        assertAll(
                () -> assertEquals(
                        "\"Tab\\there \\\"quoted\\\" \\\\ é\\u2028\" \"\\u00E9\"",
                        LiteralSnippets.javaStringLiteral()),
                () -> assertEquals(
                        "[count, class$, $32$nd$20$value, a$$b]",
                        LiteralSnippets.javaIdentifiers().toString()),
                () -> assertEquals(
                        "import java.util.List;\nimport java.util.Map;\n"
                                + "List java.awt.List Map.Entry com.example.api.Packet String",
                        LiteralSnippets.javaImports()),
                () -> assertEquals(
                        "\"<\\/script>\\u2028\" (-0.0) 0.1 (-5n) delete$",
                        LiteralSnippets.jsLiterals()),
                () -> assertEquals(
                        "@greeting = private unnamed_addr constant [10 x i8] c\"Hi \\22you\\22\\0A\\00\"\n"
                                + "%\"my var\"\n0x3FB99999A0000000",
                        LiteralSnippets.llvmCString()),
                () -> assertEquals(
                        "$counter\n$\"a b\"\n\"\\00hi\\ff\"\n0x1.8p0\nnan:0x8000000000001",
                        LiteralSnippets.watLiterals()),
                () -> assertEquals(
                        "AN0700 generated LLVM IR text cannot represent a lone surrogate",
                        LiteralSnippets.literalDiagnostic()));
    }
}

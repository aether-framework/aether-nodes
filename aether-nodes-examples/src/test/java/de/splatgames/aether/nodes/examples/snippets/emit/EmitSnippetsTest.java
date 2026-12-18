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

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the literal outcomes claimed by compiled emission snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EmitSnippetsTest {

    @Test
    @DisplayName("emission snippets produce their documented values")
    void snippetsProduceDocumentedValues() {
        final String mappedSource = EmitSnippets.writeMappedSource();
        Golden.assertMatches(
                Path.of("src/test/resources/examples/snippets/emit/hello.js"), mappedSource);
        assertAll(
                () -> assertTrue(mappedSource.endsWith("\n")),
                () -> assertEquals(
                        "{\"version\":3,\"file\":\"hello.js\",\"sources\":[\"hello.pk\"],"
                                + "\"names\":[\"print\"],\"mappings\":\";IAAAA;A,IACAA;A\"}",
                        EmitSnippets.writeWithRegions()),
                () -> assertEquals("function main() {\n    f(\n        alpha,\n        beta\n    );\n}\n",
                        EmitSnippets.printDocWithRegions()),
                () -> assertTrue(EmitSnippets.outputSourceMapQueries()),
                () -> assertEquals("""
                        SMAP
                        Guest.java
                        Guest
                        *S Guest
                        *F
                        1 guest.pk
                        *L
                        1#1:1
                        *E
                        """, EmitSnippets.smapForJava()),
                () -> assertEquals(
                        "{\"version\":3,\"file\":\"module.wasm\",\"sources\":[\"module.pk\"],"
                                + "\"names\":[\"header\"],\"mappings\":\"AAAAA,iB,uBACA\"}",
                        EmitSnippets.generatedMappingsForBinary()),
                () -> assertEquals(-17, EmitSnippets.vlqRoundTrip()),
                () -> assertEquals(
                        "1 mapping without a source location omitted from out.js",
                        EmitSnippets.omittedMappingsWarning()));
    }
}

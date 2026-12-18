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

import de.splatgames.aether.nodes.emit.c.CPrelude;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the generated outcomes claimed by compiled C emission snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CSnippetsTest {

    @Test
    @DisplayName("C emission snippets produce their documented values")
    void snippetsProduceDocumentedValues() {
        final String unit = CSnippets.cUnit();
        assertAll(
                () -> assertTrue(unit.startsWith(CPrelude.standard().text())),
                () -> assertTrue(unit.endsWith(
                        "#line 3 \"main.pk\"\n"
                                + "int32_t an_total(int32_t a, int32_t b) {\n"
                                + "    return ((int32_t)((uint32_t)(a) + (uint32_t)(b)));\n"
                                + "}\n")),
                () -> assertEquals(
                        "int32_t sum = ((int32_t)((uint32_t)(a) + (uint32_t)(b)));\n"
                                + "int32_t quotient = an_div_i32((int32_t)(a), (int32_t)(b));\n"
                                + "int32_t shifted = ((int32_t)((uint32_t)(a) "
                                + "<< ((uint32_t)(33) & 31u)));",
                        CSnippets.cArithmetic()),
                () -> assertEquals(
                        "\"Hi \\\"you\\\"\\?\\?/\\n\" (-2147483647 - 1) 0x1.999999999999ap-4",
                        CSnippets.cLiterals()),
                () -> assertEquals(
                        "AN0700 generated C text cannot represent a lone surrogate",
                        CSnippets.cUnrepresentable()),
                () -> assertEquals(
                        "[an_main, an_my__var, an_gr_uF6__uDF_e, my_var, null]",
                        CSnippets.cNames().toString()));
    }
}

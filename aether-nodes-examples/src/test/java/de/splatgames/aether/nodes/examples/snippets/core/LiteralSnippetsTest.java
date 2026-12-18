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

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact results documented by the compiled core literal snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Core literal snippets")
class LiteralSnippetsTest {

    @Test
    @DisplayName("integerLiteral decodes the hexadecimal value")
    void decodesInteger() {
        assertEquals(65_535L, LiteralSnippets.integerLiteral());
    }

    @Test
    @DisplayName("negatedLiteral accepts the magnitude of the signed minimum")
    void decodesNegatedMinimum() {
        assertEquals(Long.MIN_VALUE, LiteralSnippets.negatedLiteral());
    }

    @Test
    @DisplayName("bigInteger decodes the separated arbitrary-precision value")
    void decodesBigInteger() {
        assertEquals(new BigInteger("123456789012345678901"), LiteralSnippets.bigInteger());
    }

    @Test
    @DisplayName("both float examples decode the same decimal value")
    void decodesFloatingPoint() {
        assertEquals(123.45D, LiteralSnippets.floatLiteral());
        assertEquals(123.45D, LiteralSnippets.floatLiteralValue());
    }

    @Test
    @DisplayName("escapes preserves the unknown escape while decoding known ones")
    void decodesEscapes() {
        assertEquals("Hello,\tworld\\q!", LiteralSnippets.escapes());
    }

    @Test
    @DisplayName("customEscapes applies the configured quoted-value syntax")
    void decodesCustomEscapes() {
        assertEquals("C:\\tools\\x", LiteralSnippets.customEscapes());
    }
}

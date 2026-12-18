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

package de.splatgames.aether.nodes.examples.snippets.kit.jvmsig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the literal results shown by the compiled JVM-signature syntax snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmsigSyntaxSnippetsTest {

    @Test
    @DisplayName("syntax snippet comments match their token parse event and diagnostic results")
    void commentsMatchResults() {
        assertAll(
                () -> assertEquals("VOID@0..4 \"void\" [AT_LINE_START]",
                        JvmsigSyntaxSnippets.signatureTokens()),
                () -> assertEquals("s", JvmsigSyntaxSnippets.signatureParse()),
                () -> assertTrue(JvmsigSyntaxSnippets.signatureSyntaxDump().startsWith("FIELD_SIG@0..18\n")),
                () -> assertEquals("primitive type `int` cannot be a type argument",
                        JvmsigSyntaxSnippets.signatureDiagnostic()));
    }
}

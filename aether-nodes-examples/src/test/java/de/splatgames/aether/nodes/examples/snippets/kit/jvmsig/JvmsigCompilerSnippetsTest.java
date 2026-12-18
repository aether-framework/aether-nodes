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

/**
 * Verifies the literal values documented by JVM signature compiler snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmsigCompilerSnippetsTest {

    @Test
    @DisplayName("compiler snippets produce their documented descriptor and diagnostic values")
    void producesDocumentedValues() {
        assertAll(
                () -> assertEquals("(Ljava/lang/String;[B)V", JvmsigCompilerSnippets.javaSignaturesMethodType()),
                () -> assertEquals("Ljava/util/List;", JvmsigCompilerSnippets.signatureCompilerEmbedded()),
                () -> assertEquals("(Lcom/example/E;I)V", JvmsigCompilerSnippets.signatureContextInner()),
                () -> assertEquals("AN1075", JvmsigCompilerSnippets.signatureResultFailure()),
                () -> assertEquals(
                        "<T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;"
                                + "Ljava/lang/Comparable<Lcom/example/Box<TT;>;>;",
                        JvmsigCompilerSnippets.signatureCompilerClassHeader()),
                () -> assertEquals("java/lang/Comparable", JvmsigCompilerSnippets.compiledClassClassFile()),
                () -> assertEquals("java.time.Instant", JvmsigCompilerSnippets.importsBuilder()));
    }
}

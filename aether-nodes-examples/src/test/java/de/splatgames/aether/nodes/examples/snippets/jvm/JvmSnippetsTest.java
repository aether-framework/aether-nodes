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

package de.splatgames.aether.nodes.examples.snippets.jvm;

import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the outcomes claimed by compiled JVM emission snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmSnippetsTest {

    @Test
    @DisplayName("JVM snippets produce their documented values")
    void snippetsProduceDocumentedValues() {
        assertAll(
                () -> assertEquals("com/example/Answer.class 3", JvmSnippets.emitClass()),
                () -> assertTrue(JvmSnippets.declareGenerated()),
                () -> assertInstanceOf(
                        JvmEmitResult.Emitted.class, JvmSnippets.verifyDeclaredHierarchy()),
                () -> assertEquals("CODE_TOO_LARGE AN0720", JvmSnippets.emitOrThrow()),
                () -> assertEquals(
                        List.of("[[I", "Ljava/util/Map$Entry;", "V"),
                        JvmSnippets.jvmTypes()));
    }
}

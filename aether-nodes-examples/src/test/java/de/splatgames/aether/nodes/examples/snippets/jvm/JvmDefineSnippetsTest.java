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

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the literal outcomes claimed by compiled JVM definition snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmDefineSnippetsTest {

    @Test
    @DisplayName("JVM definition snippets produce their documented values")
    void snippetsProduceDocumentedValues() throws Throwable {
        final String translatedFrame = JvmDefineSnippets.translateFailure();
        Golden.assertMatches(
                Path.of("src/test/resources/examples/snippets/jvm/translated-frame.txt"), translatedFrame);
        assertAll(
                () -> assertTrue(translatedFrame.endsWith("\n")),
                () -> assertEquals(42L, JvmDefineSnippets.defineHidden()),
                () -> assertEquals(
                        "de.splatgames.aether.nodes.examples.snippets.jvm.generated",
                        JvmDefineSnippets.userAnchor()),
                () -> assertEquals(7, JvmDefineSnippets.isolatedBatch()),
                () -> assertEquals(9, JvmDefineSnippets.isolatedLoaderCall()),
                () -> assertTrue(JvmDefineSnippets.translateTrace()));
    }
}

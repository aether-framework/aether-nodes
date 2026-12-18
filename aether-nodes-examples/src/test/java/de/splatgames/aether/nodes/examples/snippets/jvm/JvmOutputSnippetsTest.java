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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the outcomes claimed by compiled JVM class-output snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmOutputSnippetsTest {

    @Test
    @DisplayName("JVM class-output snippets produce their documented files, entries, and sink keys")
    void snippetsProduceDocumentedValues(@TempDir @NotNull final Path directory) throws IOException {
        assertEquals(
                java.util.List.of("META-INF/MANIFEST.MF", "example/Hello.class"),
                JvmOutputSnippets.classOutputJar(directory));
        try (JarFile jar = new JarFile(directory.resolve("hello.jar").toFile())) {
            assertEquals("example.Hello", jar.getManifest().getMainAttributes().getValue("Main-Class"));
        }
        assertAll(
                () -> assertTrue(JvmOutputSnippets.classOutputDirectory(directory)),
                () -> assertEquals(
                        java.util.List.of("example/Hello.class"),
                        JvmOutputSnippets.classOutputSink(directory)),
                () -> assertEquals("example.Hello", JvmOutputSnippets.jarSpecManifest(directory)));
    }
}

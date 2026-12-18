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

package de.splatgames.aether.nodes.examples.snippets.driver;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every branch of the compiled output examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputSnippetsTest {

    @Test
    @DisplayName("commitOutputs publishes and reports the written portable path")
    void commitsOutput(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        assertEquals(java.util.List.of("main.txt"), OutputSnippets.commitOutputs(out));
        assertEquals("compiled\n", Files.readString(out.resolve("main.txt")));
    }

    @Test
    @DisplayName("commitOutputs returns the first publication problem")
    void reportsCommitProblem(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = Files.createDirectory(directory.resolve("out"));
        Files.createDirectory(out.resolve("main.txt"));
        assertEquals(
                java.util.List.of("cannot write output main.txt: Is a directory"),
                OutputSnippets.commitOutputs(out));
    }

    @Test
    @DisplayName("reproducibleJar publishes a measurable archive")
    void writesReproducibleJar(@NotNull @TempDir final Path directory) throws IOException {
        final Path jar = directory.resolve("app.jar");
        final long reportedSize = Long.parseLong(OutputSnippets.reproducibleJar(
                jar, Map.of("SOURCE_DATE_EPOCH", "946684800")));
        assertEquals(Files.size(jar), reportedSize);
        assertTrue(reportedSize > 0);
    }

    @Test
    @DisplayName("reproducibleJar returns the first archive publication problem")
    void reportsJarProblem(@NotNull @TempDir final Path directory) throws IOException {
        final Path jar = Files.createDirectory(directory.resolve("app.jar"));
        final String result = OutputSnippets.reproducibleJar(jar, Map.of());
        assertTrue(result.startsWith("cannot write output "), result);
        assertTrue(result.endsWith("app.jar: Is a directory"), result);
    }
}

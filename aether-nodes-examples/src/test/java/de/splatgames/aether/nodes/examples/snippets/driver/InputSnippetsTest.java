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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every branch of the compiled input examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputSnippetsTest {

    @Test
    @DisplayName("scanSources returns selected unit wire identities in deterministic order")
    void scansSources(@NotNull @TempDir final Path directory) throws IOException {
        final Path source = Files.createDirectories(directory.resolve("src/nested"));
        Files.writeString(directory.resolve("src/z.calc"), "z");
        Files.writeString(source.resolve("a.calc"), "a");
        Files.writeString(source.resolve("notes.txt"), "notes");
        assertEquals(
                java.util.List.of("r0:nested/a.calc", "r0:z.calc"),
                InputSnippets.scanSources(directory));
    }

    @Test
    @DisplayName("scanSources preserves a successful empty result")
    void scansEmptySourceDirectory(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("src"));
        assertTrue(InputSnippets.scanSources(directory).isEmpty());
    }

    @Test
    @DisplayName("scanSources returns the first error message")
    void reportsScanError(@NotNull @TempDir final Path directory) {
        assertEquals(java.util.List.of("input src does not exist"), InputSnippets.scanSources(directory));
    }

    @Test
    @DisplayName("scanSources returns the first error instead of an earlier warning")
    void reportsFirstErrorAfterWarning(@NotNull @TempDir final Path directory) throws IOException {
        final Path source = Files.createDirectory(directory.resolve("src"));
        final Path linkedDirectory = Files.createDirectory(directory.resolve("linked"));
        try {
            Files.createSymbolicLink(source.resolve("a-link"), linkedDirectory);
            Files.createSymbolicLink(source.resolve("b.calc"), Path.of("missing"));
        } catch (final UnsupportedOperationException | FileSystemException failure) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + failure.getMessage());
            return;
        }

        assertEquals(
                java.util.List.of("cannot read " + Path.of("src/b.calc") + ": broken symbolic link"),
                InputSnippets.scanSources(directory));
    }

    @Test
    @DisplayName("compileGlob returns true and false matches for valid patterns")
    void compilesValidGlobs() {
        assertAll(
                () -> assertEquals("true", InputSnippets.compileGlob("src/**/*.calc")),
                () -> assertEquals("false", InputSnippets.compileGlob("test/**/*.calc")));
    }

    @Test
    @DisplayName("compileGlob returns the diagnostic message for malformed input")
    void reportsInvalidGlob() {
        assertEquals(
                "invalid glob `src/[a`: a character class is not closed",
                InputSnippets.compileGlob("src/[a"));
    }
}

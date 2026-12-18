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

package de.splatgames.aether.nodes.examples.snippets.process;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the pure response-file and Windows command-line snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgumentFilesSnippetsTest {

    @Test
    @DisplayName("GNU response-file snippet writes the selected file")
    void writesGnuResponseFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("arguments.rsp");
        assertAll(
                () -> assertEquals(List.of("@" + file), ArgumentFilesSnippets.gnuResponseFile(file)),
                () -> assertEquals(
                        "\"-o\"\n\"output file.o\"\n\"source file.c\"\n",
                        Files.readString(file, StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("Java argument-file snippet writes the selected file")
    void writesJavaArgumentFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("arguments.txt");
        assertAll(
                () -> assertEquals(
                        List.of("java", "@" + file),
                        ArgumentFilesSnippets.javaArgumentFile("java", file)),
                () -> assertEquals(
                        "\"-cp\"\n\"application classes\"\n\"example.Main\"\n",
                        Files.readString(file, StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("Windows command-line snippet recovers the complete vector")
    void roundTripsWindowsCommandLine() {
        assertTrue(ArgumentFilesSnippets.windowsCommandLine(), "the parsed vector equals the input vector");
    }
}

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

import de.splatgames.aether.nodes.process.exec.ArgumentFiles;
import de.splatgames.aether.nodes.process.exec.WindowsCommandLine;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Supplies response-file, Java argument-file, and Windows command-line examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArgumentFilesSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ArgumentFilesSnippets() {
    }

    /**
     * Writes one GNU response file and returns the tool argument that selects it.
     *
     * @param file response-file destination
     * @return singleton tool argument list
     * @throws IOException if the response file cannot be written
     */
    @NotNull
    public static List<String> gnuResponseFile(@NotNull final Path file) throws IOException {
        // @formatter:off
        // @start region="gnuResponseFile"
        final List<String> arguments = List.of("-o", "output file.o", "source file.c");
        final String text = ArgumentFiles.gnuResponseFile(arguments);
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return List.of("@" + file);
        // @end
        // @formatter:on
    }

    /**
     * Writes one Java-launcher argument file and returns a complete short launch prefix.
     *
     * @param javaExecutable Java launcher path
     * @param file argument-file destination
     * @return Java executable followed by the argument-file selector
     * @throws IOException if the argument file cannot be written
     */
    @NotNull
    public static List<String> javaArgumentFile(@NotNull final String javaExecutable,
            @NotNull final Path file) throws IOException {
        // @formatter:off
        // @start region="javaArgumentFile"
        final List<String> arguments = List.of("-cp", "application classes", "example.Main");
        final String text = ArgumentFiles.javaArgumentFile(arguments);
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return List.of(javaExecutable, "@" + file);
        // @end
        // @formatter:on
    }

    /**
     * Builds and parses one Windows command line without starting a process.
     *
     * @return {@code true} when the complete argument vector is recovered
     */
    public static boolean windowsCommandLine() {
        // @formatter:off
        // @start region="windowsCommandLine"
        final String program = "C:\\Program Files\\tool.exe";
        final List<String> arguments = List.of("source file.c", "-DNAME=\"value\"");
        final String line = WindowsCommandLine.commandLine(program, arguments);
        final List<String> parsed = WindowsCommandLine.parse(line);
        return parsed.equals(List.of(program, "source file.c", "-DNAME=\"value\""));
        // @end
        // @formatter:on
    }
}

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

import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Compiles and exercises the external-tool invocation snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("posix")
@DisplayName("Invocation snippets")
class InvocationSnippetsTest {

    @BeforeEach
    void requirePosixFileSystem() {
        assumeTrue(
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX shell fixtures are unavailable on this file system");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("runTool reports one output from a discovered shell fixture")
    void runsTool(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = Files.writeString(temporary.resolve("demo-tool"), """
                #!/bin/sh
                if [ "$1" = "--version" ]; then
                    printf '%s\n' 'demo-tool 1.0.0'
                    exit 0
                fi
                touch "$3"
                """);
        Files.setPosixFilePermissions(program, EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE));
        final ToolKind kind = ToolKind.custom("demo-tool");
        final ToolInstallation tool = Objects.requireNonNull(
                ToolchainProbe.system().withConfigured(kind, program).find(kind));
        final Path source = Files.writeString(temporary.resolve("source.c"), "int answer(void) { return 42; }\n");
        final Path object = temporary.resolve("source.o");

        assertEquals("built 1 file", InvocationSnippets.runTool(tool, source, object));
        assertTrue(Files.isRegularFile(object), "the fixture created the declared object file");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("mappedToolFailure renders a generated-code diagnostic on the guest line")
    void mapsToolFailure(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = Files.writeString(temporary.resolve("diagnostic-tool"), """
                #!/bin/sh
                if [ "$1" = "--version" ]; then
                    printf '%s\n' 'diagnostic-tool 1.0.0'
                    exit 0
                fi
                printf '%s:2:5: error: unknown name\n' "$1" >&2
                exit 1
                """);
        Files.setPosixFilePermissions(program, EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE));
        final ToolKind kind = ToolKind.custom("diagnostic-tool");
        final ToolInstallation tool = Objects.requireNonNull(
                ToolchainProbe.system().withConfigured(kind, program).find(kind));

        Golden.assertMatches(
                Path.of("src/test/resources/examples/snippets/process/mapped-tool-failure.txt"),
                InvocationSnippets.mappedToolFailure(tool));
    }

    @Test
    @DisplayName("parseToolOutput returns literal parsed severities, locations and messages")
    void parsesToolOutput() {
        assertEquals(
                List.of(
                        "ERROR main.c:7:3 undeclared name",
                        "WARNING main.c:8:3 unused value"),
                InvocationSnippets.parseToolOutput());
    }

    @Test
    @DisplayName("mapLocation returns the complete second guest line")
    void mapsLocation() {
        final Span span = Objects.requireNonNull(InvocationSnippets.mapLocation());

        assertAll(
                () -> assertEquals(15, span.start()),
                () -> assertEquals(29, span.end()));
    }
}

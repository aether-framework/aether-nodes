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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.ExecResults;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies bounded generated-input reproduction bundles and failure handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputPreservationTest {

    @Test
    @DisplayName("copies duplicate file names uniquely and writes command and stderr text")
    void preservesBundleContents(@NotNull @TempDir final Path temporary) throws IOException {
        final Path firstDirectory = Files.createDirectories(temporary.resolve("first"));
        final Path secondDirectory = Files.createDirectories(temporary.resolve("second"));
        final Path first = Files.writeString(firstDirectory.resolve("m.c"), "first", StandardCharsets.UTF_8);
        final Path second = Files.writeString(secondDirectory.resolve("m.c"), "second", StandardCharsets.UTF_8);
        final Path reserved = Files.writeString(firstDirectory.resolve("command.txt"), "input", StandardCharsets.UTF_8);
        final Path missing = temporary.resolve("missing.c");
        final Invocation invocation = Invocation.builder(installation())
                .arguments("-c", first.toString(), second.toString())
                .input(first)
                .input(second)
                .input(reserved)
                .input(missing)
                .build();
        final ExecResult exec = ExecResults.exited(
                Command.of("tool"), 1, "", "m.c:1:1: error: bad\n");

        final InputPreservation.Preservation preservation = InputPreservation.preserve(
                temporary.resolve("preserved"), invocation, exec, invocation.arguments());
        final Path bundle = preservation.path();

        assertThat(preservation.failed()).isFalse();
        assertThat(bundle).isDirectory();
        assertThat(Files.readString(bundle.resolve("m.c"), StandardCharsets.UTF_8)).isEqualTo("first");
        assertThat(Files.readString(bundle.resolve("m-2.c"), StandardCharsets.UTF_8)).isEqualTo("second");
        assertThat(Files.readString(bundle.resolve("command-2.txt"), StandardCharsets.UTF_8)).isEqualTo("input");
        assertThat(Files.exists(bundle.resolve("missing.c"))).isFalse();
        assertThat(Files.readString(bundle.resolve("command.txt"), StandardCharsets.UTF_8))
                .isEqualTo(invocation.tool().executable() + "\n-c\n" + first + "\n" + second + "\n");
        assertThat(Files.readString(bundle.resolve("stderr.txt"), StandardCharsets.UTF_8))
                .isEqualTo("m.c:1:1: error: bad\n");
    }

    @Test
    @DisplayName("copies at most sixty-four regular declared inputs")
    void capsPreservedInputCount(@NotNull @TempDir final Path temporary) throws IOException {
        final Invocation.Builder builder = Invocation.builder(installation());
        for (int index = 0; index < 66; index++) {
            final Path input = Files.writeString(temporary.resolve("input-" + index + ".c"), "x");
            builder.input(input);
        }
        final Invocation invocation = builder.build();
        final ExecResult exec = ExecResults.exited(Command.of("tool"), 1, "", "bad");

        final InputPreservation.Preservation preservation = InputPreservation.preserve(
                temporary.resolve("preserved"), invocation, exec, List.of());
        final List<String> fileNames;
        try (Stream<Path> files = Files.list(preservation.path())) {
            fileNames = files.map(path -> path.getFileName().toString()).sorted().toList();
        }

        assertThat(fileNames).hasSize(66);
        assertThat(fileNames).contains("command.txt", "stderr.txt", "input-0.c", "input-63.c");
        assertThat(fileNames).doesNotContain("input-64.c", "input-65.c");
    }

    @Test
    @DisplayName("skips an input larger than the sixty-four MiB bundle budget")
    void capsPreservedInputBytes(@NotNull @TempDir final Path temporary) throws IOException {
        final Path oversized = temporary.resolve("oversized.c");
        try (FileChannel file = FileChannel.open(
                oversized, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            file.position(67_108_864L);
            file.write(ByteBuffer.wrap(new byte[]{1}));
        }
        final Invocation invocation = Invocation.builder(installation()).input(oversized).build();
        final ExecResult exec = ExecResults.exited(Command.of("tool"), 1, "", "bad");

        final InputPreservation.Preservation preservation = InputPreservation.preserve(
                temporary.resolve("preserved"), invocation, exec, List.of());

        assertThat(preservation.path()).isDirectory();
        assertThat(preservation.path().resolve("oversized.c")).doesNotExist();
    }

    @Test
    @DisplayName("a preservation I/O failure returns a failed marker and leaves no bundle")
    void handlesPreservationFailure(@NotNull @TempDir final Path temporary) throws IOException {
        final Path regularFile = Files.writeString(temporary.resolve("not-a-directory"), "x");
        final Invocation invocation = Invocation.builder(installation()).build();
        final ExecResult exec = ExecResults.exited(Command.of("tool"), 1, "", "bad");

        final InputPreservation.Preservation preservation = InputPreservation.preserve(
                regularFile, invocation, exec, new ArrayList<>());

        assertThat(preservation.path()).isNull();
        assertThat(preservation.failed()).isTrue();
        assertThat(regularFile).isRegularFile();
    }

    /**
     * Creates one compiler fixture for preservation names and command text.
     *
     * @return immutable installation
     */
    @NotNull
    private static ToolInstallation installation() {
        return ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("tool"));
    }
}

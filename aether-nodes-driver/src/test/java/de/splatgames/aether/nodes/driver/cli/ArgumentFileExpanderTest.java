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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded UTF-8 argument-file expansion, environment ordering, origins, and I/O diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgumentFileExpanderTest {

    @Test
    @DisplayName("command-line literals and escaped at signs retain original origins")
    void expandsLiteralArguments(@NotNull @TempDir final Path directory) {
        final ExpandedArguments result = ArgumentFileExpander.expand(List.of("@", "@@x", "tail"), directory);
        assertAll(
                () -> assertThat(result.arguments()).containsExactly("@", "@x", "tail"),
                () -> assertThat(result.origins()).containsExactly(
                        new ValueOrigin.CommandLine(0),
                        new ValueOrigin.CommandLine(1),
                        new ValueOrigin.CommandLine(2)),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("environment tokens precede command-line tokens and direct files receive file origins")
    void expandsEnvironmentAndFile(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("args.txt"), "env-file\nsecond", StandardCharsets.UTF_8);
        final ExpandedArguments result = ArgumentFileExpander.expand(
                List.of("cli"), directory, Map.of("CALC_OPTIONS", "first @args.txt"),
                "CALC_OPTIONS", Cancellation.NONE);
        assertAll(
                () -> assertThat(result.arguments()).containsExactly("first", "env-file", "second", "cli"),
                () -> assertThat(result.origins()).containsExactly(
                        new ValueOrigin.Environment("CALC_OPTIONS", 0),
                        new ValueOrigin.ArgumentFile(Path.of("args.txt"), 1, 0),
                        new ValueOrigin.ArgumentFile(Path.of("args.txt"), 2, 1),
                        new ValueOrigin.CommandLine(0)),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("an initial UTF-8 BOM is dropped while an interior BOM remains")
    void handlesBom(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("args.txt"), "﻿--one ﻿two", StandardCharsets.UTF_8);
        final ExpandedArguments result = ArgumentFileExpander.expand(List.of("@args.txt"), directory);
        assertThat(result.arguments()).containsExactly("--one", "﻿two");
    }

    @Test
    @DisplayName("missing, directory, and invalid paths produce AN0805")
    void reportsPathFailures(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("subdir"));
        final ExpandedArguments result = ArgumentFileExpander.expand(
                List.of("@missing.txt", "@subdir", "@a\0b"), directory);
        assertAll(
                () -> assertThat(result.diagnostics().size()).isEqualTo(3),
                () -> assertThat(result.diagnostics().all())
                        .allMatch(diagnostic -> diagnostic.code().id().equals("AN0805")),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("cannot read argument file missing.txt: file not found"),
                () -> assertThat(result.diagnostics().get(1).message().toPlainString())
                        .isEqualTo("cannot read argument file subdir: not a regular file"),
                () -> assertThat(result.diagnostics().get(2).message().toPlainString())
                        .isEqualTo("cannot read argument file a\0b: invalid path"));
    }

    @Test
    @DisplayName("malformed UTF-8 reports the zero-based first malformed byte")
    void reportsMalformedUtf8(@NotNull @TempDir final Path directory) throws IOException {
        Files.write(directory.resolve("bad.txt"), new byte[]{0x61, 0x20, (byte) 0xc3, 0x28});
        final ExpandedArguments result = ArgumentFileExpander.expand(List.of("@bad.txt"), directory);
        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("cannot read argument file bad.txt: malformed UTF-8 at byte 2");
    }

    @Test
    @DisplayName("a file one byte above the per-file cap is rejected")
    void enforcesPerFileLimit(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] bytes = new byte[16_777_217];
        Files.write(directory.resolve("large.txt"), bytes);
        final ExpandedArguments result = ArgumentFileExpander.expand(List.of("@large.txt"), directory);
        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("cannot read argument file large.txt: file is larger than 16777216 bytes");
    }

    @Test
    @DisplayName("rejected oversized files do not consume the cumulative accepted-file budget")
    void excludesOversizedFilesFromTotalLimit(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] oversized = new byte[16_777_217];
        for (int index = 0; index < 4; index++) {
            Files.write(directory.resolve("large" + index), oversized);
        }
        Files.writeString(directory.resolve("small"), "--werror", StandardCharsets.UTF_8);

        final ExpandedArguments result = ArgumentFileExpander.expand(
                List.of("@large0", "@large1", "@large2", "@large3", "@small"), directory);

        assertAll(
                () -> assertThat(result.arguments()).containsExactly("--werror"),
                () -> assertThat(result.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly(
                                "cannot read argument file large0: file is larger than 16777216 bytes",
                                "cannot read argument file large1: file is larger than 16777216 bytes",
                                "cannot read argument file large2: file is larger than 16777216 bytes",
                                "cannot read argument file large3: file is larger than 16777216 bytes"));
    }

    @Test
    @DisplayName("files beyond the cumulative 64 MiB cap are not read")
    void enforcesTotalLimit(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] bytes = new byte[16_777_216];
        final List<String> arguments = List.of("@a", "@b", "@c", "@d", "@e", "@missing");
        for (final String name : List.of("a", "b", "c", "d")) {
            Files.write(directory.resolve(name), bytes);
        }
        Files.write(directory.resolve("e"), new byte[]{'x'});
        final ExpandedArguments result = ArgumentFileExpander.expand(arguments, directory);
        assertThat(result.diagnostics().all())
                .extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly(
                        "cannot read argument file e: argument files exceed 67108864 bytes in total",
                        "cannot read argument file missing: argument files exceed 67108864 bytes in total");
    }

    @Test
    @Tag("filesystem")
    @DisplayName("an unreadable POSIX argument file reports permission denied when the platform enforces its mode")
    void reportsPermissionDenied(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = Files.writeString(directory.resolve("private.txt"), "x", StandardCharsets.UTF_8);
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        } catch (final UnsupportedOperationException _) {
            Assumptions.abort("POSIX permissions are unavailable");
        }
        Assumptions.assumeTrue(!Files.isReadable(file), "the current user can still read a mode-000 file");
        final ExpandedArguments result = ArgumentFileExpander.expand(List.of("@private.txt"), directory);
        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("cannot read argument file private.txt: permission denied");
    }

    @Test
    @DisplayName("environment expansion diagnostics carry an environment-variable note")
    void attachesEnvironmentOriginNote(@NotNull @TempDir final Path directory) {
        final ExpandedArguments result = ArgumentFileExpander.expand(
                List.of(), directory, Map.of("CALC_OPTIONS", "@missing"),
                "CALC_OPTIONS", Cancellation.NONE);
        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0805"),
                () -> assertThat(result.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("in environment variable CALC_OPTIONS"));
    }

    @Test
    @DisplayName("an unmatched environment quote follows earlier expanded-token diagnostics")
    void ordersEnvironmentDiagnostics(@NotNull @TempDir final Path directory) {
        final ExpandedArguments result = ArgumentFileExpander.expand(
                List.of(), directory, Map.of("CALC_OPTIONS", "@missing 'bad"),
                "CALC_OPTIONS", Cancellation.NONE);
        assertThat(result.diagnostics().codeIds()).containsExactly("AN0805", "AN0812");
    }

    @Test
    @DisplayName("a blank or absent selected environment variable contributes no tokens")
    void ignoresBlankEnvironment(@NotNull @TempDir final Path directory) {
        final ExpandedArguments blank = ArgumentFileExpander.expand(
                List.of("x"), directory, Map.of("X", " \t\r\n"), "X", Cancellation.NONE);
        final ExpandedArguments absent = ArgumentFileExpander.expand(
                List.of("x"), directory, Map.of(), "X", Cancellation.NONE);
        assertAll(
                () -> assertThat(blank.arguments()).containsExactly("x"),
                () -> assertThat(absent.arguments()).containsExactly("x"));
    }

    @Test
    @DisplayName("Unicode whitespace outside the environment separator set remains a token")
    void retainsNonSeparatorUnicodeWhitespace(@NotNull @TempDir final Path directory) {
        final ExpandedArguments result = ArgumentFileExpander.expand(
                List.of("x"), directory, Map.of("X", " "), "X", Cancellation.NONE);

        assertAll(
                () -> assertThat(result.arguments()).containsExactly(" ", "x"),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("a pre-cancelled token aborts before reading an argument file")
    void observesCancellation(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("args.txt"), "x", StandardCharsets.UTF_8);
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> ArgumentFileExpander.expand(
                    List.of("@args.txt"), directory, Map.of(), null, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("public expansion arguments are validated")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesApiInputs(@NotNull @TempDir final Path directory) {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFileExpander.expand(null, directory))
                        .withMessage("args"),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFileExpander.expand(
                        List.of("x"), null)).withMessage("workingDirectory"),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFileExpander.expand(
                        List.of("x"), directory, null, null, Cancellation.NONE)).withMessage("environment"),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFileExpander.expand(
                        List.of("x"), directory, Map.of(), null, null)).withMessage("cancellation"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ArgumentFileExpander.expand(
                        List.of("x"), directory, Map.of(), "", Cancellation.NONE))
                        .withMessageContaining("must not be empty"));
    }
}

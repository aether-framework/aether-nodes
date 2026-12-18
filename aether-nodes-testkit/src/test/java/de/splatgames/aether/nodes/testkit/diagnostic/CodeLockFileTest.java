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

package de.splatgames.aether.nodes.testkit.diagnostic;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical lock-file rendering, tolerant parsing, reconciliation and bounded strict UTF-8 reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeLockFileTest {

    @Test
    @DisplayName("render sorts declarations and records active and retired states")
    void rendersCanonicalText() {
        assertAll(
                () -> assertThat(CodeLockFile.render(List.of(SampleCodes.SECOND, SampleCodes.FIRST)))
                        .isEqualTo("ZZ0001\tactive\nZZ0002\tactive\n"),
                () -> assertThat(CodeLockFile.render(List.of(RetiredCodes.RETIRED, RetiredCodes.ACTIVE)))
                        .isEqualTo("ZR0001\tactive\nZR0002\tretired\n"),
                () -> assertThat(CodeLockFile.render(List.of())).isEmpty());
    }

    @Test
    @DisplayName("parse accepts empty LF CRLF and missing-final-newline forms")
    void parsesAcceptedForms() {
        final CodeLockFile.Parsed empty = CodeLockFile.parse("");
        final CodeLockFile.Parsed lf = CodeLockFile.parse("ZZ0001\tactive\n");
        final CodeLockFile.Parsed missingFinalLf = CodeLockFile.parse("ZZ0001\tretired");
        final CodeLockFile.Parsed crLf = CodeLockFile.parse("ZZ0001\tactive\r\n");

        assertAll(
                () -> assertThat(empty.entries()).isEmpty(),
                () -> assertThat(empty.problems()).isEmpty(),
                () -> assertThat(lf.entries()).containsExactly(new CodeLockFile.Entry("ZZ0001", false)),
                () -> assertThat(lf.problems()).isEmpty(),
                () -> assertThat(missingFinalLf.entries())
                        .containsExactly(new CodeLockFile.Entry("ZZ0001", true)),
                () -> assertThat(missingFinalLf.problems()).isEmpty(),
                () -> assertThat(crLf.entries()).containsExactly(new CodeLockFile.Entry("ZZ0001", false)),
                () -> assertThat(crLf.problems()).isEmpty());
    }

    @Test
    @DisplayName("parse reports each malformed line with visible tabs and carriage returns")
    void reportsMalformedLines() {
        assertAll(
                () -> assertMalformed("ZZ0001\ractive\n", "ZZ0001\\ractive"),
                () -> assertMalformed("ZZ0001 active\n", "ZZ0001 active"),
                () -> assertMalformed("ZZ0001\tactive\t\n", "ZZ0001\\tactive\\t"),
                () -> assertMalformed("ZZ0001\tACTIVE\n", "ZZ0001\\tACTIVE"),
                () -> assertMalformed("\n", ""),
                () -> assertMalformed("# comment\n", "# comment"),
                () -> assertMalformed("<<<<<<< HEAD\n", "<<<<<<< HEAD"),
                () -> assertMalformed("\tactive\n", "\\tactive"),
                () -> assertMalformed(" ZZ0001\tactive\n", " ZZ0001\\tactive"));
    }

    @Test
    @DisplayName("parse rejects a byte-order mark as a visible malformed first line")
    void rejectsByteOrderMark() {
        final CodeLockFile.Parsed parsed = CodeLockFile.parse("\uFEFFZZ0001\tactive\n");

        assertAll(
                () -> assertThat(parsed.entries()).isEmpty(),
                () -> assertThat(parsed.problems()).extracting(CodeProblem::render).containsExactly(
                        "V14 line 1: malformed lock-file line: \"\\uFEFFZZ0001\\tactive\""));
    }

    @Test
    @DisplayName("parse reports duplicate ids but preserves only their first entry")
    void reportsDuplicateIds() {
        final CodeLockFile.Parsed parsed = CodeLockFile.parse(
                "ZZ0001\tactive\nZZ0001\tretired\n");

        assertAll(
                () -> assertThat(parsed.entries()).containsExactly(new CodeLockFile.Entry("ZZ0001", false)),
                () -> assertThat(parsed.problems()).extracting(CodeProblem::render)
                        .containsExactly("V14 ZZ0001: listed twice in the lock file"));
    }

    @Test
    @DisplayName("parse retains unsorted valid entries without a format problem")
    void permitsUnsortedInputForGoldenComparison() {
        final CodeLockFile.Parsed parsed = CodeLockFile.parse(
                "ZZ0002\tactive\nZZ0001\tactive\n");

        assertAll(
                () -> assertThat(parsed.entries()).containsExactly(
                        new CodeLockFile.Entry("ZZ0002", false),
                        new CodeLockFile.Entry("ZZ0001", false)),
                () -> assertThat(parsed.problems()).isEmpty());
    }

    @Test
    @DisplayName("reconcile reports removed ids and retired ids that became active")
    void reportsPermanentReservationViolations() {
        final CodeLockFile.Parsed parsed = new CodeLockFile.Parsed(
                List.of(
                        new CodeLockFile.Entry("ZR0001", true),
                        new CodeLockFile.Entry("ZR9999", false)),
                List.of());

        assertThat(CodeLockFile.reconcile(parsed, List.of(RetiredCodes.ACTIVE, RetiredCodes.RETIRED)))
                .extracting(CodeProblem::render)
                .containsExactly(
                        "V14 ZR9999: listed in the lock file but no longer declared by the enum; "
                                + "codes are never removed or reused",
                        "V15 ZR0001: the lock file records it as retired, but the code is active again; "
                                + "a retired code is never re-activated");
    }

    @Test
    @DisplayName("reconcile allows a missing declaration and an active entry that became retired")
    void permitsAdditionsAndRetirements() {
        final CodeLockFile.Parsed parsed = new CodeLockFile.Parsed(
                List.of(new CodeLockFile.Entry("ZR0002", false)),
                List.of());

        assertThat(CodeLockFile.reconcile(parsed, List.of(RetiredCodes.ACTIVE, RetiredCodes.RETIRED))).isEmpty();
    }

    @Test
    @DisplayName("read returns empty text for an absent path and a directory")
    void treatsNonFilesAsMissing(@TempDir @NotNull final Path temporary) throws IOException {
        final Path directory = Files.createDirectory(temporary.resolve("directory"));

        assertAll(
                () -> assertThat(CodeLockFile.read(temporary.resolve("absent.codes"))).isEmpty(),
                () -> assertThat(CodeLockFile.read(directory)).isEmpty());
    }

    @Test
    @DisplayName("read decodes strict UTF-8 without changing BOM or line endings")
    void readsTextVerbatim(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("codes");
        Files.writeString(file, "﻿ZZ0001\tactive\r\n", StandardCharsets.UTF_8);

        assertThat(CodeLockFile.read(file)).isEqualTo("﻿ZZ0001\tactive\r\n");
    }

    @Test
    @DisplayName("read rejects a file one byte above the lock-file limit")
    void rejectsOversizedFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("oversized.codes");
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            channel.position(CodeSpaceVerifier.MAX_LOCK_FILE_BYTES);
            channel.write(ByteBuffer.wrap(new byte[]{0}));
        }

        assertAll(
                () -> assertThat(CodeSpaceVerifier.MAX_LOCK_FILE_BYTES).isEqualTo(1_048_576),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> CodeLockFile.read(file))
                        .withMessage("code lock file " + file + " has 1048577 bytes, "
                                + "more than the limit of 1048576"));
    }

    @Test
    @DisplayName("read rejects malformed UTF-8")
    void rejectsMalformedUtf8(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("malformed.codes");
        Files.write(file, new byte[]{(byte) 0xC3, 0x28});

        assertThatIllegalStateException()
                .isThrownBy(() -> CodeLockFile.read(file))
                .withMessage("code lock file " + file + " is not valid UTF-8");
    }

    @Test
    @DisplayName("read reports an unreadable POSIX file as an unchecked I/O failure")
    void reportsUnreadableFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("unreadable.codes");
        Files.writeString(file, "ZZ0001\tactive\n", StandardCharsets.UTF_8);
        final PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "POSIX permissions are required for this test");
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(file);
        try {
            Files.setPosixFilePermissions(file, Set.of());
            Assumptions.assumeFalse(Files.isReadable(file), "the current account can still read mode 000 files");

            assertThatThrownBy(() -> CodeLockFile.read(file))
                    .isInstanceOf(UncheckedIOException.class)
                    .hasMessage("cannot read " + file);
        } finally {
            Files.setPosixFilePermissions(file, original);
        }
    }

    @Test
    @DisplayName("lock-file values defensively copy lists and reject null arguments")
    void validatesAndCopiesInputs(@TempDir @NotNull final Path temporary) {
        final List<CodeLockFile.Entry> mutableEntries = new ArrayList<>();
        mutableEntries.add(new CodeLockFile.Entry("ZZ0001", false));
        final CodeLockFile.Parsed parsed = new CodeLockFile.Parsed(mutableEntries, List.of());
        mutableEntries.clear();

        assertAll(
                () -> assertThat(parsed.entries()).containsExactly(new CodeLockFile.Entry("ZZ0001", false)),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeLockFile.render(null))
                        .withMessage("codes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeLockFile.render(Arrays.asList(SampleCodes.FIRST, null))),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeLockFile.read(null))
                        .withMessage("resolvedFile"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeLockFile.parse(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeLockFile.reconcile(null, List.of()))
                        .withMessage("parsed"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeLockFile.reconcile(parsed, null))
                        .withMessage("codes"),
                () -> assertThatNullPointerException().isThrownBy(() -> new CodeLockFile.Entry(null, false))
                        .withMessage("id"),
                () -> assertThatNullPointerException().isThrownBy(() -> new CodeLockFile.Parsed(null, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> new CodeLockFile.Parsed(List.of(), null)),
                () -> assertThat(temporary).exists());
    }

    // The helper keeps literal expected text at each call site while avoiding repeated parsing assertions.
    private static void assertMalformed(@NotNull final String text, @NotNull final String visibleLine) {
        final CodeLockFile.Parsed parsed = CodeLockFile.parse(text);

        assertAll(
                () -> assertThat(parsed.entries()).isEmpty(),
                () -> assertThat(parsed.problems()).extracting(CodeProblem::render)
                        .containsExactly("V14 line 1: malformed lock-file line: \"" + visibleLine + "\""));
    }
}

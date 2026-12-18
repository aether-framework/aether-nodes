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

package de.splatgames.aether.nodes.testkit;

import de.splatgames.aether.nodes.testkit.internal.GoldenFile;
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
import java.nio.file.attribute.FileTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies golden-file normalization, update modes, path resolution and bounded UTF-8 loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GoldenTest {

    @Test
    @DisplayName("CRLF expected text matches LF actual text and exact CRLF actual text")
    void crLfExpectedComparison(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Files.writeString(file, "a\r\nb\r\n", StandardCharsets.UTF_8);

        assertAll(
                () -> assertThatNoException().isThrownBy(() -> Golden.assertMatches(
                        file,
                        "a\nb\n",
                        ExpectMode.VERIFY,
                        temporary)),
                () -> assertThatNoException().isThrownBy(() -> Golden.assertMatches(
                        file,
                        "a\r\nb\r\n",
                        ExpectMode.VERIFY,
                        temporary)));
    }

    @Test
    @DisplayName("LF expected text does not match CRLF actual text")
    void lfExpectedDoesNotNormalizeCrLfActual(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Files.writeString(file, "a\nb\n", StandardCharsets.UTF_8);

        final SnapshotMismatchError error = catchThrowableOfType(
                SnapshotMismatchError.class,
                () -> Golden.assertMatches(file, "a\r\nb\r\n", ExpectMode.VERIFY, temporary));

        assertAll(
                () -> assertThat(error.expected()).isEqualTo("a\nb\n"),
                () -> assertThat(error.actual()).isEqualTo("a\r\nb\r\n"),
                () -> assertThat(error.getMessage()).startsWith("golden file mismatch: " + file + "; "));
    }

    @Test
    @DisplayName("verify creates a missing golden with normalized UTF-8 bytes and then fails for review")
    void verifyCreatesMissingAndFails(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("nested/expected.txt");

        final SnapshotMismatchError error = catchThrowableOfType(
                SnapshotMismatchError.class,
                () -> Golden.assertMatches(file, "value", ExpectMode.VERIFY, temporary));

        assertAll(
                () -> assertThat(error.getMessage()).startsWith(
                        "golden file created: " + file + "; review it and run the test again\n"),
                () -> assertThat(error.expected()).isEmpty(),
                () -> assertThat(error.actual()).isEqualTo("value\n"),
                () -> assertThat(Files.readAllBytes(file))
                        .containsExactly('v', 'a', 'l', 'u', 'e', '\n'));
    }

    @Test
    @DisplayName("strict reports a missing golden without creating its parent directory")
    void strictNeverCreatesMissing(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("missing/expected.txt");

        assertThatThrownBy(() -> Golden.assertMatches(file, "value", ExpectMode.STRICT, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file missing: " + file + "; strict mode never creates golden files\n");
        assertThat(file.getParent()).doesNotExist();
    }

    @Test
    @DisplayName("update creates a missing golden without failing")
    void updateCreatesMissing(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");

        Golden.assertMatches(file, "value", ExpectMode.UPDATE, temporary);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("value\n");
    }

    @Test
    @DisplayName("update rejects a second different value for the same path")
    void updateRejectsDifferentSecondValue(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Golden.assertMatches(file, "first", ExpectMode.UPDATE, temporary);

        assertThatThrownBy(() -> Golden.assertMatches(file, "second", ExpectMode.UPDATE, temporary))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the golden file " + file
                        + ": it was updated twice with different values");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("first\n");
    }

    @Test
    @DisplayName("an update rejects a different value after a matching assertion for the same golden file")
    void matchingThenDifferentUpdateFails(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Files.writeString(file, "matching\n", StandardCharsets.UTF_8);

        Golden.assertMatches(file, "matching", ExpectMode.UPDATE, temporary);

        assertThatThrownBy(() -> Golden.assertMatches(file, "different", ExpectMode.UPDATE, temporary))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the golden file " + file
                        + ": it was updated twice with different values");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("matching\n");
    }

    @Test
    @DisplayName("strict mode reports an existing mismatch without rewriting the golden file")
    void strictNeverRewritesMismatch(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Files.writeString(file, "old\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> Golden.assertMatches(file, "new", ExpectMode.STRICT, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file mismatch: " + file
                        + "; strict mode never rewrites golden files\n");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("old\n");
    }

    @Test
    @DisplayName("an existing CRLF golden equal after normalization is not rewritten in update mode")
    void equalCrLfUpdateDoesNotWrite(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Files.writeString(file, "a\r\nb\r\n", StandardCharsets.UTF_8);
        final FileTime fixed = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(file, fixed);

        Golden.assertMatches(file, "a\nb\n", ExpectMode.UPDATE, temporary);

        assertAll(
                () -> assertThat(Files.getLastModifiedTime(file)).isEqualTo(fixed),
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("a\r\nb\r\n"));
    }

    @Test
    @DisplayName("a regular golden assertion preserves a matching missing final line feed in update mode")
    void regularUpdatePreservesMissingFinalLineFeed(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("regular-missing-lf.txt");
        Files.writeString(file, "matching", StandardCharsets.UTF_8);
        final FileTime fixed = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(file, fixed);

        Golden.assertMatches(file, "matching\n", ExpectMode.UPDATE, temporary);

        assertAll(
                () -> assertThat(Files.getLastModifiedTime(file)).isEqualTo(fixed),
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("matching"));
    }

    @Test
    @DisplayName("a canonical line-oriented assertion restores a matching missing final line feed in update mode")
    void canonicalUpdateRestoresMissingFinalLineFeed(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("canonical-missing-lf.txt");
        Files.writeString(file, "matching", StandardCharsets.UTF_8);

        GoldenFile.assertMatchesEnsuringFinalLineFeed(file, "matching\n", ExpectMode.UPDATE, temporary);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("matching\n");
    }

    @Test
    @DisplayName("an equal repeated update performs no write")
    void equalUpdateDoesNotWrite(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Golden.assertMatches(file, "same", ExpectMode.UPDATE, temporary);
        final FileTime fixed = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(file, fixed);

        Golden.assertMatches(file, "same\n", ExpectMode.UPDATE, temporary);

        assertThat(Files.getLastModifiedTime(file)).isEqualTo(fixed);
    }

    @Test
    @DisplayName("a directory at the golden path is rejected")
    void rejectsDirectory(@TempDir @NotNull final Path temporary) throws IOException {
        final Path directory = Files.createDirectory(temporary.resolve("expected"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Golden.assertMatches(directory, "", ExpectMode.VERIFY, temporary))
                .withMessage("golden file " + directory + " is a directory");
    }

    @Test
    @DisplayName("a relative golden path resolves against the supplied base directory")
    void resolvesRelativePath(@TempDir @NotNull final Path temporary) throws IOException {
        final Path relative = Path.of("goldens/expected.txt");
        final Path resolved = temporary.resolve(relative);
        Files.createDirectories(resolved.getParent());
        Files.writeString(resolved, "value\n", StandardCharsets.UTF_8);

        assertThatNoException().isThrownBy(() -> Golden.assertMatches(
                relative,
                "value",
                ExpectMode.STRICT,
                temporary));
    }

    @Test
    @DisplayName("internal resolution keeps absolute paths and normalizes paths relative to the supplied base")
    void resolvesGoldenFilePaths(@TempDir @NotNull final Path temporary) {
        final Path absolute = temporary.resolve("absolute/../expected.txt").toAbsolutePath();
        final Path otherBase = temporary.resolve("other");
        final Path relative = Path.of("nested/../expected.txt");

        assertAll(
                () -> assertThat(GoldenFile.resolve(absolute, otherBase))
                        .isEqualTo(absolute.normalize()),
                () -> assertThat(GoldenFile.resolve(relative, temporary))
                        .isEqualTo(temporary.resolve("expected.txt")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GoldenFile.resolve(null, temporary))
                        .withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GoldenFile.resolve(relative, null))
                        .withMessage("baseDirectory"));
    }

    @Test
    @DisplayName("malformed UTF-8 is a visible mismatch in verify and is overwritten in update")
    void malformedUtf8(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");
        Files.write(file, new byte[]{(byte) 0xC3, 0x28});

        assertThatThrownBy(() -> Golden.assertMatches(file, "valid", ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file is not valid UTF-8; golden file mismatch: " + file + "; ");

        Golden.assertMatches(file, "valid", ExpectMode.UPDATE, temporary);
        assertThat(Files.readAllBytes(file)).containsExactly('v', 'a', 'l', 'i', 'd', '\n');
    }

    @Test
    @DisplayName("verify reports an unpaired surrogate actual without creating a golden")
    void verifyRejectsUnpairedSurrogateActual(@TempDir @NotNull final Path temporary) {
        assertUnpairedSurrogateIsMismatch(ExpectMode.VERIFY, temporary);
    }

    @Test
    @DisplayName("update reports an unpaired surrogate actual without creating a golden")
    void updateRejectsUnpairedSurrogateActual(@TempDir @NotNull final Path temporary) {
        assertUnpairedSurrogateIsMismatch(ExpectMode.UPDATE, temporary);
    }

    @Test
    @DisplayName("strict reports an unpaired surrogate actual without creating a golden")
    void strictRejectsUnpairedSurrogateActual(@TempDir @NotNull final Path temporary) {
        assertUnpairedSurrogateIsMismatch(ExpectMode.STRICT, temporary);
    }

    @Test
    @DisplayName("a golden file one byte over the public size limit is rejected before reading")
    void rejectsOversizedFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("oversized.txt");
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            channel.position(Golden.MAX_FILE_BYTES);
            channel.write(ByteBuffer.wrap(new byte[]{0}));
        }

        assertAll(
                () -> assertThat(Golden.MAX_FILE_BYTES).isEqualTo(268_435_456L),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> Golden.assertMatches(file, "", ExpectMode.VERIFY, temporary))
                        .withMessage("golden file " + file + " has 268435457 bytes, "
                                + "more than the limit of 268435456"));
    }

    @Test
    @DisplayName("golden assertions reject null reference arguments")
    void rejectsNulls(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("x");
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Golden.assertMatches(null, ""))
                        .withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Golden.assertMatches(file, null))
                        .withMessage("actual"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Golden.assertMatches(null, "", ExpectMode.VERIFY, temporary))
                        .withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Golden.assertMatches(file, null, ExpectMode.VERIFY, temporary))
                        .withMessage("actual"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Golden.assertMatches(file, "", null, temporary))
                        .withMessage("mode"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Golden.assertMatches(file, "", ExpectMode.VERIFY, null))
                        .withMessage("baseDirectory"));
    }

    // All modes must classify the invalid UTF-16 actual before any write can create its parent directory.
    private static void assertUnpairedSurrogateIsMismatch(@NotNull final ExpectMode mode,
            @NotNull final Path temporary) {
        final Path file = temporary.resolve("unpaired-" + mode + "/expected.txt");

        final SnapshotMismatchError error = catchThrowableOfType(
                SnapshotMismatchError.class,
                () -> Golden.assertMatches(file, "x\uD800\n", mode, temporary));

        assertAll(
                () -> assertThat(error.expected()).isEmpty(),
                () -> assertThat(error.actual()).isEqualTo("x\uD800\n"),
                () -> assertThat(error.getMessage())
                        .contains("golden actual contains an unpaired surrogate at offset 1")
                        .contains("--- expected\n+++ actual")
                        .contains("visible differences:\n+\"x\\u{D800}\""),
                () -> assertThat(file).doesNotExist(),
                () -> assertThat(file.getParent()).doesNotExist());
    }
}

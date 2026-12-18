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

package de.splatgames.aether.nodes.testkit.internal;

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared internal golden-file mode implementation directly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GoldenFileTest {

    @Test
    @DisplayName("update creates and rewrites normalized UTF-8 expectations")
    void updateCreatesAndRewrites(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("expected.txt");

        GoldenFile.assertMatches(file, "first", ExpectMode.UPDATE, temporary);
        final Path second = temporary.resolve("second.txt");
        Files.writeString(second, "old\n", StandardCharsets.UTF_8);
        GoldenFile.assertMatches(second, "new", ExpectMode.UPDATE, temporary);

        assertAll(
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("first\n"),
                () -> assertThat(Files.readString(second, StandardCharsets.UTF_8)).isEqualTo("new\n"));
    }

    @Test
    @DisplayName("verify creates a missing expectation and fails for review")
    void verifyCreatesAndFails(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("expected.txt");

        assertThatThrownBy(() -> GoldenFile.assertMatches(file, "value", ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file created: " + file);
        assertThat(file).hasContent("value\n");
    }

    @Test
    @DisplayName("strict reports missing and mismatched expectations without writing")
    void strictNeverWrites(@TempDir @NotNull final Path temporary) throws IOException {
        final Path missing = temporary.resolve("missing.txt");
        final Path existing = temporary.resolve("existing.txt");
        Files.writeString(existing, "old\n", StandardCharsets.UTF_8);

        assertAll(
                () -> assertThatThrownBy(
                        () -> GoldenFile.assertMatches(missing, "new", ExpectMode.STRICT, temporary))
                        .isInstanceOf(SnapshotMismatchError.class),
                () -> assertThatThrownBy(
                        () -> GoldenFile.assertMatches(existing, "new", ExpectMode.STRICT, temporary))
                        .isInstanceOf(SnapshotMismatchError.class),
                () -> assertThat(missing).doesNotExist(),
                () -> assertThat(existing).hasContent("old\n"));
    }

    @Test
    @DisplayName("all explicit comparison arguments reject null")
    void rejectsNullArguments(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("expected.txt");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> GoldenFile.assertMatches(null, "", ExpectMode.VERIFY, temporary)).withMessage("file"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> GoldenFile.assertMatches(file, null, ExpectMode.VERIFY, temporary)).withMessage("actual"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> GoldenFile.assertMatches(file, "", null, temporary)).withMessage("mode"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> GoldenFile.assertMatches(file, "", ExpectMode.VERIFY, null))
                        .withMessage("baseDirectory"));
    }
}

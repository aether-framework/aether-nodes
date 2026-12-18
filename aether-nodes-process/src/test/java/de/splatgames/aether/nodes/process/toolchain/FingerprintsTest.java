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

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests length-delimited installation fingerprints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Tool fingerprints")
class FingerprintsTest {

    /**
     * Stable vector modification time.
     */
    private static final FileTime MTIME = FileTime.from(Instant.parse("2026-01-02T03:04:05Z"));

    @Test
    @DisplayName("literal vector matches the independently computed SHA-256 digest")
    void matchesLiteralVector() {
        final String fingerprint = Fingerprints.of(
                ToolKind.CLANG,
                Path.of("/opt/t/clang-21"),
                Path.of("/opt/t/real/clang"),
                1_234,
                MTIME,
                List.of(),
                "Debian clang version 21.1.8\nTarget: x86_64-pc-linux-gnu",
                "");

        // The digest covers the path text, so each separator has its own vector.
        assertThat(fingerprint).isEqualTo(OsFamily.current().isWindows()
                ? "f3e341d4dfda8ca76ca97357267f08c88caba3e68bc187dd8bb7eb416b68daa8"
                : "c1d6bc8dae939e6dc75a45cc58b2aec7a95b7bd57db07cd02cd06d695e5a62df");
    }

    @Test
    @DisplayName("every file-identity field affects the digest")
    void includesEveryIdentityField() {
        final String base = Fingerprints.of(
                ToolKind.CLANG, Path.of("/tool"), Path.of("/real"), 1, MTIME, List.of(), "out", "err");

        assertThat(Fingerprints.of(
                ToolKind.CC, Path.of("/tool"), Path.of("/real"), 1, MTIME, List.of(), "out", "err"))
                .isNotEqualTo(base);
        assertThat(Fingerprints.of(
                ToolKind.CLANG, Path.of("/other"), Path.of("/real"), 1, MTIME, List.of(), "out", "err"))
                .isNotEqualTo(base);
        assertThat(Fingerprints.of(
                ToolKind.CLANG, Path.of("/tool"), Path.of("/other"), 1, MTIME, List.of(), "out", "err"))
                .isNotEqualTo(base);
        assertThat(Fingerprints.of(
                ToolKind.CLANG, Path.of("/tool"), Path.of("/real"), 2, MTIME, List.of(), "out", "err"))
                .isNotEqualTo(base);
        assertThat(Fingerprints.of(
                ToolKind.CLANG,
                Path.of("/tool"),
                Path.of("/real"),
                1,
                FileTime.from(Instant.parse("2026-01-02T03:04:06Z")),
                List.of(),
                "out",
                "err")).isNotEqualTo(base);
    }

    @Test
    @DisplayName("field boundaries and prefix argument boundaries affect the digest")
    void distinguishesFieldsAndPrefixes() {
        final String base = fingerprint(List.of(), "out", "err");

        assertThat(fingerprint(List.of("x"), "out", "err")).isNotEqualTo(base);
        assertThat(fingerprint(List.of("ab"), "out", "err"))
                .isNotEqualTo(fingerprint(List.of("a", "b"), "out", "err"));
        assertThat(fingerprint(List.of(), "outerr", ""))
                .isNotEqualTo(fingerprint(List.of(), "out", "err"));
    }

    /**
     * Creates a digest while varying the three boundary-sensitive fields.
     *
     * @param prefix prefix argument list
     * @param stdout standard output
     * @param stderr standard error
     * @return lower-case digest
     */
    @NotNull
    private static String fingerprint(@NotNull final List<String> prefix,
            @NotNull final String stdout,
            @NotNull final String stderr) {
        return Fingerprints.of(
                ToolKind.CLANG, Path.of("/tool"), Path.of("/real"), 1, MTIME, prefix, stdout, stderr);
    }
}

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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies deterministic diagnostic renderings and read-only normal verification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticSnapshotsTest {

    @Test
    @DisplayName("renders stable human and raw snapshots")
    void rendersStableSnapshots() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "ab\n"));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(Diagnostic.error(unit.span(0, 2), "boom")));

        assertThat(DiagnosticSnapshots.human(diagnostics, sources)).isEqualTo("""
                error: boom
                 --> /main:1:1
                  |
                1 | ab
                  | ^^

                error: aborting due to 1 previous error
                """);
        assertThat(DiagnosticSnapshots.raw(diagnostics, sources))
                .isEqualTo("/main:1:1-1:3: error - \"boom\"\n");
        assertThat(DiagnosticSnapshots.prose(diagnostics, sources))
                .contains("Error").contains("Boom.").doesNotContain("\u001B");
    }

    @Test
    @DisplayName("public human assertion accepts the committed golden")
    void humanAssertionAcceptsCommittedGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "ab\n"));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(Diagnostic.error(unit.span(0, 2), "boom")));

        assertThatCode(() -> DiagnosticSnapshots.assertHuman(
                Path.of("src/test/resources/diagnostics/human/portExample.txt"), diagnostics, sources))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("renders an empty diagnostic list as empty text in every format")
    void rendersEmptyListAsEmptyText() {
        final SourceMap sources = SourceMap.create();

        assertThat(DiagnosticSnapshots.human(DiagnosticList.empty(), sources)).isEmpty();
        assertThat(DiagnosticSnapshots.prose(DiagnosticList.empty(), sources)).isEmpty();
        assertThat(DiagnosticSnapshots.raw(DiagnosticList.empty(), sources)).isEmpty();
    }

    @Test
    @DisplayName("returns byte-identical text on repeated rendering")
    void renderingIsDeterministic() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "ab\n"));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(Diagnostic.error(unit.span(0, 2), "boom")));

        assertThat(DiagnosticSnapshots.human(diagnostics, sources))
                .isEqualTo(DiagnosticSnapshots.human(diagnostics, sources));
        assertThat(DiagnosticSnapshots.prose(diagnostics, sources))
                .isEqualTo(DiagnosticSnapshots.prose(diagnostics, sources));
        assertThat(DiagnosticSnapshots.raw(diagnostics, sources))
                .isEqualTo(DiagnosticSnapshots.raw(diagnostics, sources));
    }

    @Test
    @DisplayName("verify mode never creates a missing diagnostic golden")
    void verifyNeverCreatesMissingGolden(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("missing.txt");

        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(
                file, "actual\n", ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("-Daether.expect=update");
        assertThat(file).doesNotExist();
    }

    @Test
    @DisplayName("update mode creates and rewrites diagnostic goldens")
    void updateCreatesAndRewrites(@TempDir @NotNull final Path temporary) throws IOException {
        final Path created = temporary.resolve("created.txt");
        final Path rewritten = temporary.resolve("rewritten.txt");
        Files.writeString(rewritten, "old\n", StandardCharsets.UTF_8);

        DiagnosticSnapshots.assertGolden(created, "new\n", ExpectMode.UPDATE, temporary);
        DiagnosticSnapshots.assertGolden(rewritten, "new\n", ExpectMode.UPDATE, temporary);

        assertThat(created).hasContent("new\n");
        assertThat(rewritten).hasContent("new\n");
    }

    @Test
    @DisplayName("verify and strict modes leave a mismatched file byte-identical")
    void readOnlyModesDoNotRewrite(@TempDir @NotNull final Path temporary) throws IOException {
        final Path verify = temporary.resolve("verify.txt");
        final Path strict = temporary.resolve("strict.txt");
        Files.writeString(verify, "old\n", StandardCharsets.UTF_8);
        Files.writeString(strict, "old\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(
                verify, "new\n", ExpectMode.VERIFY, temporary)).isInstanceOf(SnapshotMismatchError.class);
        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(
                strict, "new\n", ExpectMode.STRICT, temporary)).isInstanceOf(SnapshotMismatchError.class);

        assertThat(verify).hasContent("old\n");
        assertThat(strict).hasContent("old\n");
    }

    @Test
    @DisplayName("all modes pass an equal golden without writing")
    void allModesAcceptEqualGolden(@TempDir @NotNull final Path temporary) throws IOException {
        for (final ExpectMode mode : ExpectMode.values()) {
            final Path file = temporary.resolve(mode.name() + ".txt");
            Files.writeString(file, "same\n", StandardCharsets.UTF_8);

            assertThatCode(() -> DiagnosticSnapshots.assertGolden(file, "same\n", mode, temporary))
                    .doesNotThrowAnyException();
            assertThat(file).hasContent("same\n");
        }
    }

    @Test
    @DisplayName("rejects contradictory values for one path in every mode")
    void rejectsContradictoryValues(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("same-path.txt");
        Files.writeString(file, "first\n", StandardCharsets.UTF_8);
        DiagnosticSnapshots.assertGolden(file, "first\n", ExpectMode.VERIFY, temporary);

        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(
                file, "second\n", ExpectMode.VERIFY, temporary))
                .isExactlyInstanceOf(AssertionError.class)
                .hasMessageContaining("updated twice with different values");
    }

    @Test
    @DisplayName("verify mode reports an unpaired surrogate without suggesting an update")
    void verifyReportsUnpairedSurrogateWithoutUpdateAdvice(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("invalid-verify.txt");

        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(file, "\uD800", ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("unpaired surrogate")
                .hasMessageNotContaining("-Daether.expect=update");
        assertThat(file).doesNotExist();
    }

    @Test
    @DisplayName("preserves the invalid UTF-8 qualifier in verify-mode failures")
    void preservesInvalidUtf8Qualifier(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("malformed.txt");
        Files.write(file, new byte[] {(byte) 0xff, (byte) 0xfe, 'x', '\n'});

        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(
                file, "actual\n", ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file is not valid UTF-8; golden file mismatch: ")
                .hasMessageContaining("-Daether.expect=update")
                .hasMessageContaining("rewrite it");
    }

    @Test
    @DisplayName("rejects unpaired surrogate output without creating a file")
    void rejectsUnpairedSurrogate(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("invalid.txt");

        assertThatThrownBy(() -> DiagnosticSnapshots.assertGolden(
                file, "\uD800", ExpectMode.UPDATE, temporary))
                .isInstanceOf(SnapshotMismatchError.class).hasMessageContaining("unpaired surrogate");
        assertThat(file).doesNotExist();
    }
}

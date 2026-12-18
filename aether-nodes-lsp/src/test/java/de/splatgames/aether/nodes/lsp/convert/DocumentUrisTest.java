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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests document URI canonicalization and rendering edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocumentUrisTest {

    @Test
    @DisplayName("file URI spellings canonicalize without resolving path segments")
    void canonicalizesFileUris() {
        assertAll(
                () -> assertThat(DocumentUris.toPath("file:///c%3A/Work/a.tiny").value())
                        .isEqualTo("file:///c:/Work/a.tiny"),
                () -> assertThat(DocumentUris.toPath("FILE:///home/x/A.tiny").value())
                        .isEqualTo("file:///home/x/A.tiny"),
                () -> assertThat(DocumentUris.toPath("file://LOCALHOST/home/x/a.tiny").value())
                        .isEqualTo("file:///home/x/a.tiny"),
                () -> assertThat(DocumentUris.toPath("file://Server/Share/a.tiny").value())
                        .isEqualTo("file://server/Share/a.tiny"),
                () -> assertThat(DocumentUris.toPath("file:///a%20b/c%C3%A4.tiny").value())
                        .isEqualTo("file:///a b/cä.tiny"),
                () -> assertThat(DocumentUris.toPath("file:///home/%F0%90%90%80.tiny").value())
                        .isEqualTo("file:///home/𐐀.tiny"),
                () -> assertThat(DocumentUris.toPath("file:///a/../b").value())
                        .isEqualTo("file:///a/../b"));
    }

    @Test
    @DisplayName("non-file URI spellings retain protocol-significant text")
    void canonicalizesNonFileUris() {
        assertAll(
                () -> assertThat(DocumentUris.toPath("untitled:Untitled-1").value())
                        .isEqualTo("untitled:Untitled-1"),
                () -> assertThat(DocumentUris.toPath("mem:///a.tiny").value())
                        .isEqualTo("mem:///a.tiny"),
                () -> assertThat(DocumentUris.toPath("vscode-notebook-cell:/x.ipynb#W0s").value())
                        .isEqualTo("vscode-notebook-cell:/x.ipynb#W0s"));
    }

    @Test
    @DisplayName("percent-encoded and literal drive separators identify one path on every platform")
    void canonicalizesEquivalentDriveSeparators() {
        assertThat(DocumentUris.toPath("file:///c%3A/w/a.tiny"))
                .isEqualTo(DocumentUris.toPath("file:///c:/w/a.tiny"));
    }

    @Test
    @DisplayName("Windows file systems fold drive-letter case")
    void foldsDriveLetterOnWindows() {
        Assumptions.assumeTrue(File.separatorChar == '\\', "drive letters are special only on Windows");

        assertThat(DocumentUris.toPath("file:///C:/w/a.tiny"))
                .isEqualTo(DocumentUris.toPath("file:///c:/w/a.tiny"));
    }

    @Test
    @DisplayName("non-Windows file systems preserve drive-like directory case")
    void preservesDriveLikeCaseOffWindows() {
        Assumptions.assumeFalse(File.separatorChar == '\\', "drive letters are ordinary path text off Windows");

        assertThat(DocumentUris.toPath("file:///C:/w/a.tiny"))
                .isNotEqualTo(DocumentUris.toPath("file:///c:/w/a.tiny"));
    }

    @Test
    @DisplayName("invalid document URIs retain their cause and bounded input context")
    void rejectsInvalidUris() {
        assertInvalid("file:///a b");
        assertInvalid("file:///a#frag");
        assertInvalid("file:///a?q");
        assertInvalid("file:a/b");
        assertInvalid("x");
        assertInvalid("");
        assertInvalid("1abc:/x");
        assertInvalid("file:///a%0Ab");

        final String large = "file:///" + "x".repeat(1_048_576) + " y";
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DocumentUris.toPath(large))
                .withMessageStartingWith("file:///" + "x".repeat(292) + "...")
                .satisfies(failure -> assertThat(failure.getMessage()).hasSizeLessThan(500));
    }

    @Test
    @DisplayName("rendering uses encoded resource URIs and documents undecodable raw-path re-encoding")
    void rendersUris() {
        final VfsPath decoded = DocumentUris.toPath("file:///a%20b/c%C3%A4.tiny");
        final VfsPath raw = DocumentUris.toPath("file:///a%C3/b");

        assertAll(
                () -> assertThat(DocumentUris.toUri(decoded)).isEqualTo("file:///a%20b/c%C3%A4.tiny"),
                () -> assertThat(DocumentUris.toUri(raw)).isEqualTo("file:///a%25C3/b"),
                () -> assertThat(DocumentUris.toUri(DocumentUris.toPath("virtual:x")))
                        .isEqualTo("virtual:x"));
    }

    @Test
    @DisplayName("URI conversion rejects null values")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> DocumentUris.toPath(null))
                        .withMessage("uri"),
                () -> assertThatNullPointerException().isThrownBy(() -> DocumentUris.toUri(null))
                        .withMessage("path"));
    }

    /**
     * Requires a URI spelling to fail with bounded context and an attached cause.
     *
     * @param uri invalid URI spelling
     */
    private static void assertInvalid(@NotNull final String uri) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DocumentUris.toPath(uri))
                .withMessageStartingWith(uri + " is not a valid document URI: ")
                .withCauseInstanceOf(Exception.class);
    }
}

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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests strict local-file loading and absent-path handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiskFileLoaderTest {

    /**
     * Temporary file-system root.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("UTF-8 files load with no diagnostics and UTF-8 BOM is recorded")
    void loadsUtf8Files() throws IOException {
        final Path plain = this.temporary.resolve("plain.tiny");
        final Path bom = this.temporary.resolve("bom.tiny");
        Files.writeString(plain, "cä");
        Files.write(bom, new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a'});

        final LoadedFile plainResult = DiskFileLoader.strict().load(path(plain), Cancellation.none());
        final LoadedFile bomResult = DiskFileLoader.strict().load(path(bom), Cancellation.none());

        assertAll(
                () -> assertThat(plainResult.text().asString()).isEqualTo("cä"),
                () -> assertThat(plainResult.loadDiagnostics()).isEmpty(),
                () -> assertThat(bomResult.text().asString()).isEqualTo("a"),
                () -> assertThat(bomResult.text().bomLength()).isEqualTo(3));
    }

    @Test
    @DisplayName("missing files, directories and non-file schemes are absent")
    void treatsNonFilesAsAbsent() {
        assertAll(
                () -> assertThat(DiskFileLoader.strict().load(
                        path(this.temporary.resolve("missing")), Cancellation.none())).isNull(),
                () -> assertThat(DiskFileLoader.strict().load(path(this.temporary), Cancellation.none())).isNull(),
                () -> assertThat(DiskFileLoader.strict().load(
                        VfsPath.of(ResourceId.of(java.net.URI.create("mem:///x"))), Cancellation.none())).isNull());
    }

    @Test
    @DisplayName("malformed UTF-8 returns empty text and one locationless malformed-input error")
    void reportsMalformedInput() throws IOException {
        final Path file = this.temporary.resolve("bad.tiny");
        Files.write(file, new byte[]{'a', (byte) 0xC3, 'b'});

        final LoadedFile result = DiskFileLoader.strict().load(path(file), Cancellation.none());

        assertThat(result.text().asString()).isEmpty();
        assertThat(result.loadDiagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(SourceCodes.MALFORMED_INPUT);
            assertThat(diagnostic.code().id()).isEqualTo("AN0003");
            assertThat(diagnostic.labels()).isEmpty();
            assertThat(diagnostic.suggestions()).isEmpty();
        });
    }

    @Test
    @DisplayName("configured byte limits return replacement text and one too-large error")
    void reportsTooLargeInput() throws IOException {
        final Path file = this.temporary.resolve("large.tiny");
        Files.write(file, new byte[]{'1', '2', '3', '4', '5'});
        final DiskFileLoader loader = DiskFileLoader.of(SourceLoader.strict().withMaxBytes(4));

        final LoadedFile result = loader.load(path(file), Cancellation.none());

        assertThat(result.text().asString()).isEmpty();
        assertThat(result.loadDiagnostics()).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.code()).isSameAs(SourceCodes.SOURCE_TOO_LARGE));
    }

    @Test
    @DisplayName("symbolic links to regular files load when the platform permits links")
    void loadsSymbolicLink() throws IOException {
        final Path target = this.temporary.resolve("target.tiny");
        final Path link = this.temporary.resolve("link.tiny");
        Files.writeString(target, "linked");
        try {
            Files.createSymbolicLink(link, target.getFileName());
        } catch (final UnsupportedOperationException | SecurityException | IOException failure) {
            Assumptions.abort("symbolic links are unavailable: " + failure.getMessage());
        }

        assertThat(DiskFileLoader.strict().load(path(link), Cancellation.none()).text().asString())
                .isEqualTo("linked");
    }

    @Test
    @DisplayName("an already cancelled token aborts before file-system access")
    void observesCancellation() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();

            assertThatThrownBy(() -> DiskFileLoader.strict().load(
                    path(this.temporary.resolve("x")), source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("strict loader is shared and configured adapters describe their source loader")
    void exposesFactoryContracts() {
        final DiskFileLoader strict = DiskFileLoader.strict();
        final DiskFileLoader configured = DiskFileLoader.of(SourceLoader.strict().withMaxBytes(4));

        assertThat(DiskFileLoader.strict()).isSameAs(strict);
        assertThat(configured.toString()).startsWith("DiskFileLoader[").endsWith("]");
    }

    @Test
    @DisplayName("loader API rejects null collaborators")
    void rejectsNulls() {
        final VfsPath path = path(this.temporary.resolve("x"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> DiskFileLoader.of(null))
                        .withMessage("loader"),
                () -> assertThatNullPointerException().isThrownBy(() -> DiskFileLoader.strict().load(
                        null, Cancellation.none())).withMessage("path"),
                () -> assertThatNullPointerException().isThrownBy(() -> DiskFileLoader.strict().load(path, null))
                        .withMessage("cancellation"));
    }

    /**
     * Converts a local path to a canonical virtual path.
     *
     * @param file local file
     * @return virtual path
     */
    @NotNull
    private static VfsPath path(@NotNull final Path file) {
        return VfsPath.of(ResourceId.file(file));
    }
}

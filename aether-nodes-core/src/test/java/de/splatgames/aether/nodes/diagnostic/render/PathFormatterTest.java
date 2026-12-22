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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.ProviderNotFoundException;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies stable unit-name and slash-separated relative path formatting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathFormatterTest {

    @Test
    @DisplayName("unit-name formatter is shared and preserves the registered name")
    void unitNameFormatterIsShared() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("display.cfg", ""));

        assertAll(
                () -> assertThat(PathFormatter.unitName()).isSameAs(PathFormatter.unitName()),
                () -> assertThat(PathFormatter.unitName().format(unit)).isEqualTo("display.cfg"));
    }

    @Test
    @DisplayName("relative formatter emits slash-separated names only below its root")
    void formatsPathsBelowRoot() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit below = sources.addRoot(SourceText.of("app.cfg", ""),
                ResourceId.file(Path.of("/project/src/app.cfg")));
        final SourceUnit outside = sources.addRoot(SourceText.of("outside.cfg", ""),
                ResourceId.file(Path.of("/else/outside.cfg")));
        final SourceUnit rootItself = sources.addRoot(SourceText.of("project", ""),
                ResourceId.file(Path.of("/project")));
        final SourceUnit unresourced = sources.addRoot(SourceText.of("virtual.cfg", ""));
        final SourceUnit nonFile = sources.addRoot(SourceText.of("network.cfg", ""),
                ResourceId.of(URI.create("https://example.invalid/network.cfg")));
        final PathFormatter formatter = PathFormatter.relativeTo(Path.of("/project/./"));

        assertAll(
                () -> assertThat(formatter.format(below)).isEqualTo("src/app.cfg"),
                () -> assertThat(formatter.format(outside)).isEqualTo("outside.cfg"),
                () -> assertThat(formatter.format(rootItself)).isEqualTo("project"),
                () -> assertThat(formatter.format(unresourced)).isEqualTo("virtual.cfg"),
                () -> assertThat(formatter.format(nonFile)).isEqualTo("network.cfg"));
    }

    @Test
    @DisplayName("a relative root is resolved against the working directory")
    void resolvesRelativeRoots() {
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("app.cfg", ""),
                ResourceId.file(Path.of("src", "main", "app.cfg")));

        assertAll(
                () -> assertThat(PathFormatter.relativeTo(Path.of("src")).format(unit)).isEqualTo("main/app.cfg"),
                () -> assertThat(PathFormatter.relativeTo(Path.of("")).format(unit)).isEqualTo("src/main/app.cfg"));
    }

    @Test
    @DisplayName("a root from another file-system provider falls back without relativizing")
    void fallsBackAcrossFileSystemProviders(@NotNull @TempDir final Path temp) throws IOException {
        final URI archiveUri = URI.create("jar:" + temp.resolve("paths.zip").toUri());
        final FileSystem archive;
        try {
            archive = FileSystems.newFileSystem(archiveUri, Map.of("create", "true"));
        } catch (final ProviderNotFoundException exception) {
            assumeTrue(false, "the build JDK has no jar file-system provider");
            return;
        }
        try (archive) {
            final SourceMap sources = SourceMap.create();
            final SourceUnit unit = sources.addRoot(SourceText.of("app.cfg", ""),
                    ResourceId.file(Path.of("/project/src/app.cfg")));
            final PathFormatter formatter = PathFormatter.relativeTo(archive.getPath("/project"));

            assertThat(formatter.format(unit)).isEqualTo("app.cfg");
        }
    }

    @Test
    @DisplayName("null roots and units are rejected with parameter names")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PathFormatter.relativeTo(null))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PathFormatter.unitName().format(null))
                        .withMessage("unit"));
    }
}

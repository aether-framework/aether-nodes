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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies repository validation, path rendering and deterministic walks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RepositoryTest {

    /**
     * Test-owned repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("a repository requires a root POM")
    void requiresRootPom() {
        assertThatThrownBy(() -> Repository.at(this.directory))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("no root POM at " + this.directory.toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("a repository root POM must identify the project parent")
    void validatesRootArtifact() throws IOException {
        write(this.directory.resolve("pom.xml"), "<project><artifactId>x</artifactId></project>");

        assertThatThrownBy(() -> Repository.at(this.directory))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(this.directory.resolve("pom.xml").toAbsolutePath().normalize()
                        + " is not aether-nodes-parent");
    }

    @Test
    @DisplayName("declared module names are stripped and preserve POM order")
    void readsDeclaredModules() throws IOException {
        write(this.directory.resolve("pom.xml"), """
                <project><artifactId>aether-nodes-parent</artifactId><modules>
                <module> a </module><module> b </module>
                </modules></project>
                """);

        assertThat(Repository.at(this.directory).declaredModules()).containsExactly("a", "b");
    }

    @Test
    @DisplayName("walk preserves source package directories while pruning adjacent build output and metadata")
    void walksRelevantFiles() throws IOException {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("aether-nodes-core/src/main/java/p/build/A.java", "class A {}")
                .file("aether-nodes-core/target/B.java", "class B {}")
                .file("node_modules/C.java", "class C {}")
                .file("build-config/docsite/__pycache__/D.java", "class D {}")
                .file("aether-nodes-core/bin/main/E.java", "class E {}")
                .file("aether-nodes-core/.settings/F.java", "class F {}")
                .file("aether-nodes-core/.classpath", "<classpath/>")
                .file("aether-nodes-core/.project", "<projectDescription/>")
                .build();

        assertThat(repository.walk(repository.root(),
                (final Path file) -> file.getFileName().toString().endsWith(".java")))
                .extracting(repository::relative)
                .containsExactly("aether-nodes-core/src/main/java/p/build/A.java");
        assertThat(repository.walk(repository.moduleDirectory("aether-nodes-core"), (final Path file) -> true))
                .extracting(repository::relative)
                .doesNotContain("aether-nodes-core/.classpath", "aether-nodes-core/.project");
    }

    @Test
    @DisplayName("relative paths use forward-slash repository elements and reject outside paths")
    void rendersRelativePaths() throws IOException {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("aether-nodes-core/src/A.java", "class A {}")
                .build();

        assertThat(repository.relative(this.directory.resolve("aether-nodes-core/src/A.java")))
                .isEqualTo("aether-nodes-core/src/A.java");
        assertThatThrownBy(() -> repository.relative(this.directory.resolveSibling("outside")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("synthetic repository files cannot escape the test-owned directory")
    void confinesSyntheticFiles() {
        final SyntheticRepository.Builder builder = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("../outside.txt", "outside");

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("path escapes synthetic repository: ../outside.txt");
        assertThat(this.directory.resolveSibling("outside.txt")).doesNotExist();
    }

    /**
     * Writes UTF-8 text after creating the destination parent directory.
     *
     * @param file destination file
     * @param text text to write
     * @throws IOException if directory creation or writing fails
     */
    private static void write(@NotNull final Path file, @NotNull final String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}

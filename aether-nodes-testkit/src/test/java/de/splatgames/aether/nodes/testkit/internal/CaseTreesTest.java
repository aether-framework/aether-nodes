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

import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic directory discovery and iterative case-tree assembly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CaseTreesTest {

    @Test
    @DisplayName("tree preserves full relative-path order while grouping directories")
    void buildsOrderedTree() {
        final TestGroup root = CaseTrees.tree(
                "root",
                List.of("a.tiny", "a/b.tiny", "ab.tiny"),
                path -> new TestCase(path.substring(path.lastIndexOf('/') + 1), null, () -> {
                }));

        final TestGroup directory = (TestGroup) root.children().get(1);
        assertAll(
                () -> assertThat(root.children()).extracting(TestNode::name)
                        .containsExactly("a.tiny", "a", "ab.tiny"),
                () -> assertThat(directory.children()).extracting(TestNode::name).containsExactly("b.tiny"),
                () -> assertThat(root.toString()).contains("children=3"));
    }

    @Test
    @DisplayName("relative file discovery normalizes separators sorts paths and omits directories")
    void discoversSortedFiles(@TempDir @NotNull final Path temporary) throws IOException {
        Files.createDirectories(temporary.resolve("z/empty"));
        Files.createDirectories(temporary.resolve("a"));
        Files.writeString(temporary.resolve("z/c.tiny"), "c");
        Files.writeString(temporary.resolve("a/b.tiny"), "b");
        Files.writeString(temporary.resolve("ignored.txt"), "x");

        final List<String> files = CaseTrees.relativeFiles(temporary, path -> path.endsWith(".tiny"), 2);

        assertThat(files).containsExactly("a/b.tiny", "z/c.tiny");
    }

    @Test
    @DisplayName("relative file discovery fails immediately above the configured accepted-entry limit")
    void enforcesEntryLimit(@TempDir @NotNull final Path temporary) throws IOException {
        Files.writeString(temporary.resolve("a.tiny"), "a");
        Files.writeString(temporary.resolve("b.tiny"), "b");

        assertThatIllegalStateException()
                .isThrownBy(() -> CaseTrees.relativeFiles(temporary, path -> path.endsWith(".tiny"), 1))
                .withMessageContaining("more than 1");
    }

    @Test
    @DisplayName("tree rejects blank roots and paths with empty segments")
    void validatesTreeShape() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CaseTrees.tree(" ", List.of(), path -> leaf(path))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CaseTrees.tree("root", List.of("a//b"), path -> leaf(path))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CaseTrees.relativeFiles(Path.of("."), path -> true, -1)));
    }

    /**
     * Creates a trivial leaf for argument-validation tests.
     *
     * @param path leaf name
     * @return executable leaf
     */
    @NotNull
    private static TestCase leaf(@NotNull final String path) {
        return new TestCase(path, null, () -> {
        });
    }
}

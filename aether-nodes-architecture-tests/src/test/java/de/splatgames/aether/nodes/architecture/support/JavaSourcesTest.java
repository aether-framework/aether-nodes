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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies deterministic source discovery, batch parsing and syntax diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaSourcesTest {

    /**
     * Test-owned repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("main and test sources from multiple modules are delivered in relative-path order")
    void listsAndParsesInOrder() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-json")
                .module("aether-nodes-core")
                .file("aether-nodes-json/src/test/java/p/Z.java", "package p; class Z {}")
                .file("aether-nodes-core/src/main/java/p/A.java", "package p; class A {}")
                .file("aether-nodes-json/src/main/java/p/B.java", "package p; class B {}")
                .build();
        final List<String> visited = new ArrayList<>();

        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> visited.add(source.file().relativePath()));

        assertThat(visited).containsExactly(
                "aether-nodes-core/src/main/java/p/A.java",
                "aether-nodes-json/src/main/java/p/B.java",
                "aether-nodes-json/src/test/java/p/Z.java");
    }

    @Test
    @DisplayName("more than two full parser batches visit every source exactly once")
    void parsesThreeBatches() {
        final SyntheticRepository.Builder builder = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core");
        for (int index = 0; index < 450; index++) {
            assertThat(builder.file("aether-nodes-core/src/main/java/p/C" + index + ".java",
                    "package p; class C" + index + " {}")).isSameAs(builder);
        }
        final Repository repository = builder.build();
        final List<String> visited = new ArrayList<>();

        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> visited.add(source.file().relativePath()));

        assertThat(visited).hasSize(450).doesNotHaveDuplicates();
        assertThat(visited).isSorted();
    }

    @Test
    @DisplayName("syntax errors identify the repository path and one-based line")
    void reportsSyntaxErrors() {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("aether-nodes-core/src/main/java/p/A.java", """
                        package p;
                        class A { String value = "\\q"; }
                        """)
                .build();

        assertThatThrownBy(() -> JavaSources.forEach(repository,
                (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> { }))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("aether-nodes-core/src/main/java/p/A.java:2:");
    }
}

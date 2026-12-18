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

package de.splatgames.aether.nodes.driver.watch.internal;

import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixed watch operands, first-root selection, and watch-only exclusions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatchScopeTest {

    @Test
    @DisplayName("classifies explicit files and directory descendants")
    void classifiesRelevantPaths(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final Path explicit = directory.resolve("single.calc");
        final WatchScope scope = WatchScope.of(
                List.of(root),
                List.of(explicit),
                WatchOptions.defaults().ignored(),
                (candidateRoot, path) -> path.startsWith(candidateRoot.resolve("out")));

        assertAll(
                () -> assertThat(scope.relevant(explicit)).isTrue(),
                () -> assertThat(scope.relevant(directory.resolve("other.calc"))).isFalse(),
                () -> assertThat(scope.relevant(root.resolve("a.calc"))).isTrue(),
                () -> assertThat(scope.relevant(root.resolve("a.calc~"))).isFalse(),
                () -> assertThat(scope.relevant(root.resolve(".a.calc.swp"))).isFalse(),
                () -> assertThat(scope.relevant(root.resolve(".aether-nodes/cache/x"))).isFalse(),
                () -> assertThat(scope.relevant(root.resolve(".aether-nodes-0a1b.tmp"))).isFalse(),
                () -> assertThat(scope.relevant(root.resolve("out/a.txt"))).isFalse(),
                () -> assertThat(scope.relevant(root)).isTrue(),
                () -> assertThat(scope.relevant(directory.resolve("outside/a.calc"))).isFalse());
    }

    @Test
    @DisplayName("keeps an ignored-name directory creation relevant for its descendants")
    void keepsIgnoredNameDirectoryRelevant(@TempDir @NotNull final Path directory) throws Exception {
        final Path root = Files.createDirectory(directory.resolve("src"));
        final Path generated = Files.createDirectory(root.resolve("gen~"));
        final WatchScope scope = WatchScope.of(
                List.of(root), List.of(), WatchOptions.defaults().ignored(), (candidateRoot, path) -> false);

        assertThat(scope.relevant(generated)).isTrue();
    }

    @Test
    @DisplayName("the first containing root decides nested-root exclusions")
    void usesFirstContainingRoot(@TempDir @NotNull final Path directory) {
        final Path outer = directory.resolve("src");
        final Path inner = outer.resolve("lib");
        final Path candidate = inner.resolve("out/a.calc");
        final WatchScope outerFirst = WatchScope.of(
                List.of(outer, inner),
                List.of(),
                List.of(),
                (root, path) -> root.equals(inner) && path.startsWith(inner.resolve("out")));
        final WatchScope innerFirst = WatchScope.of(
                List.of(inner, outer),
                List.of(),
                List.of(),
                (root, path) -> root.equals(inner) && path.startsWith(inner.resolve("out")));

        assertAll(
                () -> assertThat(outerFirst.relevant(candidate)).isTrue(),
                () -> assertThat(innerFirst.relevant(candidate)).isFalse());
    }

    @Test
    @DisplayName("directory pruning uses reserved and metadata rules but not ignore globs")
    void prunesOnlyWholeReservedTrees(@TempDir @NotNull final Path directory) {
        final Path root = directory.resolve("src");
        final WatchScope scope = WatchScope.of(
                List.of(root),
                List.of(),
                WatchOptions.defaults().withIgnored(List.of("**/generated/**")).ignored(),
                (candidateRoot, path) -> path.startsWith(candidateRoot.resolve("out")));

        assertAll(
                () -> assertThat(scope.prunedDirectory(root, root.resolve("out"))).isTrue(),
                () -> assertThat(scope.prunedDirectory(root, root.resolve(".aether-nodes/cache"))).isTrue(),
                () -> assertThat(scope.prunedDirectory(root, root.resolve("generated"))).isFalse(),
                () -> assertThat(scope.prunedDirectory(root, root.resolve("lib"))).isFalse());
    }

    @Test
    @DisplayName("normalizes and order-deduplicates absolute operands")
    void normalizesAndDeduplicates(@TempDir @NotNull final Path directory) {
        final Path normalized = directory.resolve("src");
        final WatchScope scope = WatchScope.of(
                List.of(directory.resolve("src/../src"), normalized),
                List.of(directory.resolve("a/../a.calc"), directory.resolve("a.calc")),
                List.of(),
                (root, path) -> false);

        assertAll(
                () -> assertThat(scope.directories()).containsExactly(normalized),
                () -> assertThat(scope.files()).containsExactly(directory.resolve("a.calc")));
    }

    @Test
    @DisplayName("rejects relative and null operands")
    void rejectsInvalidOperands(@TempDir @NotNull final Path directory) {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatchScope.of(
                                List.of(Path.of("src")), List.of(), List.of(), (root, path) -> false))
                        .withMessage("directory watch path must be absolute: src"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchScope.of(null, List.of(), List.of(), (root, path) -> false))
                        .withMessage("directories"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatchScope.of(
                                List.of(directory), List.of(), List.of(), null))
                        .withMessage("reserved"));
    }
}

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

package de.splatgames.aether.nodes.driver.input;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that host directory insertion order cannot affect scan results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputScannerOrderTest {

    /**
     * Upper-case directory name that differs from {@code b} only by case where the platform allows both.
     */
    @NotNull
    private static final String UPPER = OS.LINUX.isCurrentOs() ? "B" : "D";

    @Test
    @DisplayName("two insertion orders produce identical roots, units, and diagnostics")
    void ignoresDirectoryInsertionOrder(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        createFirstOrder(src);
        final InputScanner scanner = InputScanner.extensions(".calc");
        final ScanResult first = scanner.scan(List.of(Path.of("src")), directory);

        deleteContents(src);
        createSecondOrder(src);
        final ScanResult second = scanner.scan(List.of(Path.of("src")), directory);

        assertThat(second).isEqualTo(first);
    }

    /**
     * Creates the fixture in one deliberately unsorted order.
     *
     * @param root fixture root
     * @throws IOException if fixture creation fails
     */
    private static void createFirstOrder(@NotNull final Path root) throws IOException {
        Files.writeString(root.resolve("z.calc"), "z");
        Files.writeString(root.resolve("a.calc"), "a");
        Files.writeString(root.resolve("M.calc"), "M");
        Files.createDirectory(root.resolve("b"));
        Files.writeString(root.resolve("b/x.calc"), "x");
        Files.createDirectory(root.resolve(UPPER));
        Files.writeString(root.resolve(UPPER + "/x.calc"), "x");
    }

    /**
     * Creates the same fixture in the reverse structural order.
     *
     * @param root fixture root
     * @throws IOException if fixture creation fails
     */
    private static void createSecondOrder(@NotNull final Path root) throws IOException {
        Files.createDirectory(root.resolve(UPPER));
        Files.writeString(root.resolve(UPPER + "/x.calc"), "x");
        Files.createDirectory(root.resolve("b"));
        Files.writeString(root.resolve("b/x.calc"), "x");
        Files.writeString(root.resolve("M.calc"), "M");
        Files.writeString(root.resolve("a.calc"), "a");
        Files.writeString(root.resolve("z.calc"), "z");
    }

    /**
     * Removes only exact paths created by this test, deepest paths first.
     *
     * @param root fixture root retained between runs
     * @throws IOException if cleanup fails
     */
    private static void deleteContents(@NotNull final Path root) throws IOException {
        Files.delete(root.resolve(UPPER + "/x.calc"));
        Files.delete(root.resolve(UPPER));
        Files.delete(root.resolve("b/x.calc"));
        Files.delete(root.resolve("b"));
        Files.delete(root.resolve("M.calc"));
        Files.delete(root.resolve("a.calc"));
        Files.delete(root.resolve("z.calc"));
    }
}

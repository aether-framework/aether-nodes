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

package de.splatgames.aether.nodes.jvm.output;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies factory null handling, deferred I/O, normalized paths, and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassOutputTest {

    @Test
    @DisplayName("factories reject null arguments with their parameter names")
    void factoriesRejectNulls() {
        assertThatNullPointerException().isThrownBy(() -> ClassOutput.directory(null)).withMessage("root");
        assertThatNullPointerException()
                .isThrownBy(() -> ClassOutput.jar(null, JarSpec.reproducible()))
                .withMessage("file");
        assertThatNullPointerException()
                .isThrownBy(() -> ClassOutput.jar(Path.of("a.jar"), null))
                .withMessage("spec");
        assertThatNullPointerException().isThrownBy(() -> ClassOutput.of(null)).withMessage("sink");
    }

    @Test
    @DisplayName("every factory output rejects a null emitted class before other work")
    void outputsRejectNullWrites(@TempDir @NotNull final Path directory) throws IOException {
        final ClassOutput directoryOutput = ClassOutput.directory(directory.resolve("classes"));
        final ClassOutput jarOutput = ClassOutput.jar(directory.resolve("classes.jar"), JarSpec.reproducible());
        final ClassOutput sinkOutput = ClassOutput.of((path, bytes) -> { });
        try {
            assertThatNullPointerException().isThrownBy(() -> directoryOutput.write(null)).withMessage("emitted");
            assertThatNullPointerException().isThrownBy(() -> jarOutput.write(null)).withMessage("emitted");
            assertThatNullPointerException().isThrownBy(() -> sinkOutput.write(null)).withMessage("emitted");
        } finally {
            directoryOutput.close();
            jarOutput.close();
            sinkOutput.close();
        }
    }

    @Test
    @DisplayName("directory and jar factories perform no file-system I/O")
    void factoriesPerformNoIo(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("missing/classes");
        final Path jar = directory.resolve("missing/output.jar");
        final ClassOutput directoryOutput = ClassOutput.directory(root);
        final ClassOutput jarOutput = ClassOutput.jar(jar, JarSpec.reproducible());

        assertThat(root).doesNotExist();
        assertThat(jar).doesNotExist();
        directoryOutput.close();
        assertThat(root).doesNotExist();
        assertThat(jar).doesNotExist();
        jarOutput.close();
        assertThat(jar).isRegularFile();
    }

    @Test
    @DisplayName("factory outputs expose literal bounded summaries")
    void summarizesFactoryOutputs(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = directory.resolve("root").toAbsolutePath().normalize();
        final Path jar = directory.resolve("out.jar").toAbsolutePath().normalize();
        final ClassOutput directoryOutput = ClassOutput.directory(directory.resolve("x/../root"));
        final ClassOutput jarOutput = ClassOutput.jar(jar, JarSpec.reproducible());
        final ClassOutput sinkOutput = ClassOutput.of((path, bytes) -> { });
        try {
            assertThat(directoryOutput).hasToString("ClassOutput.directory[" + root + ']');
            assertThat(jarOutput).hasToString("ClassOutput.jar[" + jar + ", 0 entries]");
            assertThat(sinkOutput).hasToString("ClassOutput.of[0 classes]");
        } finally {
            directoryOutput.close();
            jarOutput.close();
            sinkOutput.close();
        }
    }
}

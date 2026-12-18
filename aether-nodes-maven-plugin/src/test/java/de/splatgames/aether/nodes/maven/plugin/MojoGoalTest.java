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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies goal-specific path defaults and successful-output registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MojoGoalTest {

    @Test
    @DisplayName("both goals resolve every source and output kind to its literal project suffix")
    void resolvesDefaultDirectories(@TempDir @NotNull final Path directory) {
        final ProjectLayout layout = layout(directory);

        assertAll(
                () -> assertThat(MojoGoal.COMPILE.defaultSourceDirectory(layout, "calc"))
                        .isEqualTo(directory.resolve("src/main/calc")),
                () -> assertThat(MojoGoal.TEST_COMPILE.defaultSourceDirectory(layout, "calc"))
                        .isEqualTo(directory.resolve("src/test/calc")),
                () -> assertThat(MojoGoal.COMPILE.defaultOutputDirectory(
                        OutputKindParameter.SOURCES,
                        layout,
                        "calc")).isEqualTo(directory.resolve("target/generated-sources/calc")),
                () -> assertThat(MojoGoal.COMPILE.defaultOutputDirectory(
                        OutputKindParameter.CLASSES,
                        layout,
                        "calc")).isEqualTo(directory.resolve("target/classes")),
                () -> assertThat(MojoGoal.COMPILE.defaultOutputDirectory(
                        OutputKindParameter.RESOURCES,
                        layout,
                        "calc")).isEqualTo(directory.resolve("target/generated-resources/calc")),
                () -> assertThat(MojoGoal.TEST_COMPILE.defaultOutputDirectory(
                        OutputKindParameter.SOURCES,
                        layout,
                        "calc")).isEqualTo(directory.resolve("target/generated-test-sources/calc")),
                () -> assertThat(MojoGoal.TEST_COMPILE.defaultOutputDirectory(
                        OutputKindParameter.CLASSES,
                        layout,
                        "calc")).isEqualTo(directory.resolve("target/test-classes")),
                () -> assertThat(MojoGoal.TEST_COMPILE.defaultOutputDirectory(
                        OutputKindParameter.RESOURCES,
                        layout,
                        "calc")).isEqualTo(directory.resolve("target/generated-test-resources/calc")));
    }

    @Test
    @DisplayName("source and resource kinds register with the matching main or test project seam")
    void registersByGoalAndKind(@TempDir @NotNull final Path directory) {
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();
        final Path generated = directory.resolve("generated");

        MojoGoal.COMPILE.register(OutputKindParameter.SOURCES, generated, outputs);
        MojoGoal.COMPILE.register(OutputKindParameter.CLASSES, generated, outputs);
        MojoGoal.COMPILE.register(OutputKindParameter.RESOURCES, generated, outputs);
        MojoGoal.TEST_COMPILE.register(OutputKindParameter.SOURCES, generated, outputs);
        MojoGoal.TEST_COMPILE.register(OutputKindParameter.CLASSES, generated, outputs);
        MojoGoal.TEST_COMPILE.register(OutputKindParameter.RESOURCES, generated, outputs);

        assertThat(outputs.registrations()).containsExactly(
                "compile|" + generated,
                "resource|" + generated,
                "test-compile|" + generated,
                "test-resource|" + generated);
    }

    @Test
    @DisplayName("goal path and registration methods reject null contract values")
    void rejectsNullValues(@TempDir @NotNull final Path directory) {
        final ProjectLayout layout = layout(directory);
        final TestProviders.RecordingOutputs outputs = new TestProviders.RecordingOutputs();

        assertAll(
                () -> assertThatThrownBy(() -> MojoGoal.COMPILE.defaultSourceDirectory(null, "calc"))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("layout"),
                () -> assertThatThrownBy(() -> MojoGoal.COMPILE.defaultSourceDirectory(layout, null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("language"),
                () -> assertThatThrownBy(() -> MojoGoal.COMPILE.defaultOutputDirectory(null, layout, "calc"))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("kind"),
                () -> assertThatThrownBy(() -> MojoGoal.COMPILE.register(null, directory, outputs))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("kind"));
    }

    /**
     * Creates the literal test project layout under one temporary base directory.
     *
     * @param directory project base directory
     * @return normalized project layout
     */
    @NotNull
    private static ProjectLayout layout(@NotNull final Path directory) {
        return new ProjectLayout(
                directory,
                directory.resolve("target"),
                directory.resolve("target/classes"),
                directory.resolve("target/test-classes"));
    }
}

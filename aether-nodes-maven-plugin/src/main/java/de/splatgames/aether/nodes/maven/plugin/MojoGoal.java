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

import java.nio.file.Path;
import java.util.Objects;

/**
 * Centralizes the source layout, output layout, and registration differences between the two plugin goals.
 *
 * <p>Keeping these decisions together prevents a mojo's defaults from disagreeing with its successful registration.
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum MojoGoal {

    /**
     * Compiles and registers main-project output.
     */
    COMPILE,

    /**
     * Compiles and registers test-project output.
     */
    TEST_COMPILE;

    /**
     * Returns the goal spelling used in Maven logs.
     *
     * @return {@code compile} or {@code test-compile}
     */
    @NotNull
    String goalName() {
        return switch (this) {
            case COMPILE -> "compile";
            case TEST_COMPILE -> "test-compile";
        };
    }

    /**
     * Resolves the conventional language source directory for the goal.
     *
     * @param layout absolute project layout
     * @param language selected provider language
     * @return absolute conventional source directory
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Path defaultSourceDirectory(@NotNull final ProjectLayout layout, @NotNull final String language) {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(language, "language");
        return switch (this) {
            case COMPILE -> layout.basedir().resolve("src/main").resolve(language);
            case TEST_COMPILE -> layout.basedir().resolve("src/test").resolve(language);
        };
    }

    /**
     * Resolves the conventional compiler output directory for the goal and output kind.
     *
     * @param kind output layout kind
     * @param layout absolute project layout
     * @param language selected provider language
     * @return absolute conventional output directory
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not supported by this plugin version
     */
    @NotNull
    Path defaultOutputDirectory(@NotNull final OutputKindParameter kind,
            @NotNull final ProjectLayout layout,
            @NotNull final String language) {
        final OutputKindParameter selected = Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(language, "language");
        return switch (this) {
            case COMPILE -> switch (selected) {
                case SOURCES -> layout.buildDirectory().resolve("generated-sources").resolve(language);
                case CLASSES -> layout.outputDirectory();
                case RESOURCES -> layout.buildDirectory().resolve("generated-resources").resolve(language);
                default -> throw unsupported(selected);
            };
            case TEST_COMPILE -> switch (selected) {
                case SOURCES -> layout.buildDirectory().resolve("generated-test-sources").resolve(language);
                case CLASSES -> layout.testOutputDirectory();
                case RESOURCES -> layout.buildDirectory().resolve("generated-test-resources").resolve(language);
                default -> throw unsupported(selected);
            };
        };
    }

    /**
     * Registers a successful output directory according to the goal and output kind.
     *
     * <p>Class output is already a Maven classes directory and needs no registration.
     *
     * @param kind output registration kind
     * @param directory absolute generated-output directory
     * @param outputs active project registration seam
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not supported by this plugin version
     */
    void register(@NotNull final OutputKindParameter kind,
            @NotNull final Path directory,
            @NotNull final ProjectOutputs outputs) {
        final OutputKindParameter selected = Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(outputs, "outputs");
        switch (this) {
            case COMPILE -> {
                switch (selected) {
                    case SOURCES -> outputs.addCompileSourceRoot(directory);
                    case CLASSES -> {
                    }
                    case RESOURCES -> outputs.addResource(directory);
                    default -> throw unsupported(selected);
                }
            }
            case TEST_COMPILE -> {
                switch (selected) {
                    case SOURCES -> outputs.addTestCompileSourceRoot(directory);
                    case CLASSES -> {
                    }
                    case RESOURCES -> outputs.addTestResource(directory);
                    default -> throw unsupported(selected);
                }
            }
        }
    }

    /**
     * Creates the forward-compatible failure for an unknown enum constant.
     *
     * @param kind unsupported value
     * @return actionable contract failure
     */
    @NotNull
    private static IllegalArgumentException unsupported(@NotNull final OutputKindParameter kind) {
        return new IllegalArgumentException("unsupported output kind: " + kind);
    }
}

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
 * Captures the Maven project directories needed by a plugin execution without retaining a Maven project.
 *
 * <p>Every component is converted to an absolute normalized path at construction. Values are immutable and thread-safe.
 *
 * @param basedir project base directory used to resolve configured relative paths
 * @param buildDirectory Maven build directory
 * @param outputDirectory Maven main classes directory
 * @param testOutputDirectory Maven test classes directory
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ProjectLayout(@NotNull Path basedir,
        @NotNull Path buildDirectory,
        @NotNull Path outputDirectory,
        @NotNull Path testOutputDirectory) {

    /**
     * Rejects null paths and stores absolute normalized forms.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ProjectLayout {
        basedir = Objects.requireNonNull(basedir, "basedir").toAbsolutePath().normalize();
        buildDirectory = Objects.requireNonNull(buildDirectory, "buildDirectory").toAbsolutePath().normalize();
        outputDirectory = Objects.requireNonNull(outputDirectory, "outputDirectory").toAbsolutePath().normalize();
        testOutputDirectory = Objects.requireNonNull(testOutputDirectory, "testOutputDirectory")
                .toAbsolutePath().normalize();
    }
}

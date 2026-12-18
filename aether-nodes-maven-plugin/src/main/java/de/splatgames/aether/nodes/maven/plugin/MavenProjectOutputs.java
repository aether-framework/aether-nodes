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

import org.apache.maven.model.Resource;
import org.apache.maven.project.MavenProject;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Adapts idempotent output registration to Maven's mutable project model.
 *
 * <p>Maven supplies and owns the project. The adapter is confined to one mojo execution and keeps no state beyond that
 * reference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectOutputs
 */
final class MavenProjectOutputs implements ProjectOutputs {

    /**
     * Stores the Maven-owned project receiving successful output directories.
     */
    @NotNull
    private final MavenProject project;

    /**
     * Creates an adapter for the active project.
     *
     * @param project Maven-owned project
     * @throws NullPointerException if {@code project} is {@code null}
     */
    MavenProjectOutputs(@NotNull final MavenProject project) {
        this.project = Objects.requireNonNull(project, "project");
    }

    /**
     * Adds a normalized root only when Maven does not already expose the same string.
     *
     * @param directory absolute generated-source directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @Override
    public void addCompileSourceRoot(@NotNull final Path directory) {
        final String path = normalized(directory);
        if (!this.project.getCompileSourceRoots().contains(path)) {
            this.project.addCompileSourceRoot(path);
        }
    }

    /**
     * Adds a normalized test root only when Maven does not already expose the same string.
     *
     * @param directory absolute generated-test-source directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @Override
    public void addTestCompileSourceRoot(@NotNull final Path directory) {
        final String path = normalized(directory);
        if (!this.project.getTestCompileSourceRoots().contains(path)) {
            this.project.addTestCompileSourceRoot(path);
        }
    }

    /**
     * Adds a normalized resource only when no existing resource names the same directory.
     *
     * @param directory absolute generated-resource directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @Override
    public void addResource(@NotNull final Path directory) {
        final String path = normalized(directory);
        if (!contains(this.project.getResources(), path)) {
            final Resource resource = new Resource();
            resource.setDirectory(path);
            this.project.addResource(resource);
        }
    }

    /**
     * Adds a normalized test resource only when no existing test resource names the same directory.
     *
     * @param directory absolute generated-test-resource directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @Override
    public void addTestResource(@NotNull final Path directory) {
        final String path = normalized(directory);
        if (!contains(this.project.getTestResources(), path)) {
            final Resource resource = new Resource();
            resource.setDirectory(path);
            this.project.addTestResource(resource);
        }
    }

    /**
     * Tests Maven's resource declarations by their configured directory spelling.
     *
     * @param resources Maven-owned resource declarations
     * @param directory normalized directory spelling
     * @return whether an equal directory is already registered
     */
    private static boolean contains(@NotNull final List<Resource> resources, @NotNull final String directory) {
        for (final Resource resource : resources) {
            if (Objects.equals(resource.getDirectory(), directory)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Converts a caller path to the canonical spelling used for comparisons and registration.
     *
     * @param directory output directory
     * @return absolute normalized path string
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @NotNull
    private static String normalized(@NotNull final Path directory) {
        return Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize().toString();
    }
}

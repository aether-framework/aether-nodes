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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Provides deterministic access to a real or synthetic repository tree.
 *
 * <p>The root and root POM are fixed at construction. Walks do not follow symbolic links and prune only known metadata
 * directories or build-output directories adjacent to a build descriptor. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Repository {

    /**
     * Directory names that are never source inputs.
     */
    private static final Set<String> ALWAYS_SKIPPED = Set.of(
            ".git", ".idea", ".claude", ".gradle", ".intellijPlatform", ".settings", "node_modules", "__pycache__");

    /**
     * File names an IDE writes beside a build descriptor when it imports the project; never source inputs.
     */
    private static final Set<String> IDE_PROJECT_FILES = Set.of(".classpath", ".project");

    /**
     * Names that denote build output only beside a recognized build descriptor.
     */
    private static final Set<String> CONDITIONAL_SKIPPED = Set.of("target", "build", "out", "bin");

    /**
     * Build descriptors that establish an adjacent output directory.
     */
    private static final Set<String> BUILD_FILES = Set.of(
            "pom.xml", "build.gradle.kts", "build.gradle", "settings.gradle.kts", "package.json");

    /**
     * Absolute normalized repository root.
     */
    private final Path root;

    /**
     * Eagerly parsed root POM.
     */
    private final Pom rootPom;

    /**
     * Creates a validated repository view.
     *
     * @param root absolute normalized root
     * @param rootPom parsed root POM
     */
    private Repository(@NotNull final Path root, @NotNull final Pom rootPom) {
        this.root = root;
        this.rootPom = rootPom;
    }

    /**
     * Opens the repository selected by the test harness.
     *
     * <p>The {@code aether.repository.root} system property wins; absent that property, {@code ..} is resolved from the
     * process working directory.
     *
     * @return validated repository view
     * @throws IllegalStateException if the selected directory is not the project root
     * @throws UncheckedIOException if its root POM cannot be read
     */
    @NotNull
    public static Repository current() {
        final String configured = System.getProperty("aether.repository.root");
        final Path selected = Path.of(configured == null ? ".." : configured).toAbsolutePath().normalize();
        return at(selected);
    }

    /**
     * Opens a repository at an explicit directory.
     *
     * @param root candidate repository root
     * @return validated repository view using an absolute normalized root
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if {@code pom.xml} is absent or does not identify the project parent
     * @throws UncheckedIOException if the root POM cannot be read
     */
    @NotNull
    @Contract("_ -> new")
    public static Repository at(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        final Path normalized = root.toAbsolutePath().normalize();
        final Path pomFile = normalized.resolve("pom.xml");
        if (!Files.isRegularFile(pomFile)) {
            throw new IllegalStateException("no root POM at " + normalized);
        }
        final Pom pom = Pom.read(pomFile);
        if (!"aether-nodes-parent".equals(pom.artifactId())) {
            throw new IllegalStateException(pomFile + " is not aether-nodes-parent");
        }
        return new Repository(normalized, pom);
    }

    /**
     * Returns the absolute normalized repository root.
     *
     * @return repository root
     */
    @NotNull
    public Path root() {
        return this.root;
    }

    /**
     * Returns the eagerly parsed root POM.
     *
     * @return immutable root POM view
     */
    @NotNull
    public Pom rootPom() {
        return this.rootPom;
    }

    /**
     * Returns module names in root-POM declaration order.
     *
     * @return unmodifiable declared module list
     */
    @NotNull
    public @Unmodifiable List<String> declaredModules() {
        return this.rootPom.modules();
    }

    /**
     * Returns declared modules whose module POM currently exists.
     *
     * @return unmodifiable list retaining root-POM order
     */
    @NotNull
    public @Unmodifiable List<String> existingModules() {
        final List<String> result = new ArrayList<>();
        for (final String module : this.declaredModules()) {
            if (Files.isRegularFile(this.moduleDirectory(module).resolve("pom.xml"))) {
                result.add(module);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Resolves a module name below the repository root without checking existence.
     *
     * @param module root-POM module path
     * @return resolved path
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    public Path moduleDirectory(@NotNull final String module) {
        Objects.requireNonNull(module, "module");
        return this.root.resolve(module);
    }

    /**
     * Renders a path relative to the repository with forward slashes on every platform.
     *
     * @param path path below the repository root
     * @return repository-relative path, empty for the root itself
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the normalized absolute path is outside the repository
     */
    @NotNull
    public String relative(@NotNull final Path path) {
        Objects.requireNonNull(path, "path");
        final Path normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(this.root)) {
            throw new IllegalArgumentException("path is outside repository: " + path);
        }
        final Path relative = this.root.relativize(normalized);
        final List<String> elements = new ArrayList<>();
        for (final Path element : relative) {
            elements.add(element.toString());
        }
        return String.join("/", elements);
    }

    /**
     * Walks accepted regular files below a directory in repository-relative order.
     *
     * @param directory directory to walk
     * @param fileFilter predicate applied to regular files
     * @return fresh unmodifiable sorted list, or an empty list when the directory does not exist
     * @throws NullPointerException if either parameter is {@code null}
     * @throws UncheckedIOException if traversal fails
     */
    @NotNull
    public @Unmodifiable List<Path> walk(@NotNull final Path directory,
                                         @NotNull final Predicate<Path> fileFilter) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(fileFilter, "fileFilter");
        if (!Files.exists(directory)) {
            return List.of();
        }
        final List<Path> result = new ArrayList<>();
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                /*
                 * Prunes repository metadata and adjacent build-output directories.
                 *
                 * @param path directory about to be entered
                 * @param attributes basic attributes supplied by the walker
                 * @return whether traversal continues into the directory
                 */
                @Override
                @NotNull
                public FileVisitResult preVisitDirectory(@NotNull final Path path,
                                                         @NotNull final BasicFileAttributes attributes) {
                    if (!path.equals(directory) && shouldSkip(path)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                /*
                 * Collects accepted regular files.
                 *
                 * @param path visited file
                 * @param attributes basic attributes supplied by the walker
                 * @return continuation signal
                 */
                @Override
                @NotNull
                public FileVisitResult visitFile(@NotNull final Path path,
                                                 @NotNull final BasicFileAttributes attributes) {
                    if (attributes.isRegularFile() && !isIdeProjectFile(path) && fileFilter.test(path)) {
                        result.add(path);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + directory, exception);
        }
        result.sort((final Path left, final Path right) -> this.relative(left).compareTo(this.relative(right)));
        return List.copyOf(result);
    }

    /**
     * Decides whether a file is project metadata written by an IDE import.
     *
     * @param file file under consideration
     * @return {@code true} when the file is never a source input
     */
    private static boolean isIdeProjectFile(@NotNull final Path file) {
        final Path fileName = file.getFileName();
        return fileName != null && IDE_PROJECT_FILES.contains(fileName.toString());
    }

    /**
     * Decides whether a directory is repository metadata or adjacent build output.
     *
     * @param directory directory under consideration
     * @return {@code true} when its subtree must be pruned
     */
    private static boolean shouldSkip(@NotNull final Path directory) {
        final Path fileName = directory.getFileName();
        if (fileName == null) {
            return false;
        }
        final String name = fileName.toString();
        if (ALWAYS_SKIPPED.contains(name)) {
            return true;
        }
        if (!CONDITIONAL_SKIPPED.contains(name)) {
            return false;
        }
        final Path parent = directory.getParent();
        if (parent == null) {
            return false;
        }
        for (final String buildFile : BUILD_FILES) {
            if (Files.isRegularFile(parent.resolve(buildFile))) {
                return true;
            }
        }
        return false;
    }
}

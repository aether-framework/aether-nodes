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

import de.splatgames.aether.nodes.driver.input.Glob;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.BiPredicate;

/**
 * Fixes directory and file operands plus watch-only exclusions for one driver invocation.
 *
 * <p>Directory operands retain command-line order. When roots overlap, the first root containing a path decides its
 * reserved and ignored rules. Explicit file operands remain relevant regardless of directory-root exclusions. Values
 * are immutable and thread-safe when the supplied reserved predicate is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WatchScope {

    /**
     * Directory operands in stable first-root order.
     */
    @NotNull
    private final List<Path> directories;

    /**
     * Explicit file and missing operands in stable order.
     */
    @NotNull
    private final List<Path> files;

    /**
     * Compiled watch-only ignore patterns.
     */
    @NotNull
    private final List<Glob> ignored;

    /**
     * Shared run-owned path rule.
     */
    @NotNull
    private final BiPredicate<Path, Path> reserved;

    /**
     * Stores one validated immutable scope.
     *
     * @param directories deduplicated directory roots
     * @param files deduplicated explicit file paths
     * @param ignored immutable ignore patterns
     * @param reserved run-owned path predicate
     */
    private WatchScope(@NotNull final List<Path> directories,
            @NotNull final List<Path> files,
            @NotNull final List<Glob> ignored,
            @NotNull final BiPredicate<Path, Path> reserved) {
        this.directories = directories;
        this.files = files;
        this.ignored = ignored;
        this.reserved = reserved;
    }

    /**
     * Creates a fixed watch scope from absolute operand paths.
     *
     * <p>Paths are normalized and duplicates are removed without changing first occurrence order. The incoming
     * collections are copied.
     *
     * @param directories absolute directory operands in command-line order
     * @param files absolute explicit-file and missing operands in command-line order
     * @param ignored compiled root-relative ignore patterns
     * @param reserved predicate receiving an operand root and absolute candidate path
     * @return immutable fixed scope
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if an operand path is relative
     */
    @NotNull
    public static WatchScope of(@NotNull final List<Path> directories,
            @NotNull final List<Path> files,
            @NotNull final List<Glob> ignored,
            @NotNull final BiPredicate<Path, Path> reserved) {
        Objects.requireNonNull(directories, "directories");
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(ignored, "ignored");
        Objects.requireNonNull(reserved, "reserved");
        return new WatchScope(
                normalize(directories, "directory"),
                normalize(files, "file"),
                List.copyOf(ignored),
                reserved);
    }

    /**
     * Returns directory operands in command-line order with duplicates removed.
     *
     * @return immutable absolute normalized directory roots
     */
    @NotNull
    public @Unmodifiable List<Path> directories() {
        return this.directories;
    }

    /**
     * Returns explicit file and missing operands in command-line order with duplicates removed.
     *
     * @return immutable absolute normalized file paths
     */
    @NotNull
    public @Unmodifiable List<Path> files() {
        return this.files;
    }

    /**
     * Tests whether a normalized event path can affect watched contents.
     *
     * <p>An explicit file always remains relevant. A directory root itself is relevant so its deletion can trigger a
     * rescan. Existing descendant directories remain relevant unless a reserved or metadata rule prunes them, even when
     * their names match an ignore glob: a later file inside such a directory can be watched. Other descendants become
     * irrelevant through run-owned, metadata, atomic-temporary, and configured ignore rules.
     *
     * @param path absolute event path
     * @return whether the first matching operand branch accepts the path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean relevant(@NotNull final Path path) {
        Objects.requireNonNull(path, "path");
        final Path normalized = path.normalize();
        if (this.files.contains(normalized)) {
            return true;
        }
        for (final Path root : this.directories) {
            if (!normalized.startsWith(root)) {
                continue;
            }
            if (normalized.equals(root)) {
                return true;
            }
            if (Files.isDirectory(normalized)) {
                return !this.reserved.test(root, normalized) && !hasMetadataSegment(root, normalized);
            }
            return !this.excludedUnder(root, normalized);
        }
        return false;
    }

    /**
     * Tests whether one walked file is excluded under the supplied directory root.
     *
     * @param root directory operand governing the file
     * @param file absolute walked file
     * @return whether reserved, metadata, temporary, or ignore rules exclude the file
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean excludedFile(@NotNull final Path root, @NotNull final Path file) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(file, "file");
        if (this.files.contains(file.normalize())) {
            return false;
        }
        return this.excludedUnder(root.normalize(), file.normalize());
    }

    /**
     * Tests whether a walked directory and its complete subtree can be skipped.
     *
     * <p>Ignore globs never prune directories because a descendant may remain relevant.
     *
     * @param root directory operand governing the walk
     * @param directory absolute walked directory
     * @return whether a reserved rule or metadata segment prunes the directory
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean prunedDirectory(@NotNull final Path root, @NotNull final Path directory) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(directory, "directory");
        final Path normalizedRoot = root.normalize();
        final Path normalizedDirectory = directory.normalize();
        return this.reserved.test(normalizedRoot, normalizedDirectory)
                || hasMetadataSegment(normalizedRoot, normalizedDirectory);
    }

    /**
     * Applies every descendant-only exclusion under one governing root.
     *
     * @param root normalized directory root
     * @param path normalized descendant path
     * @return whether the path is excluded
     */
    private boolean excludedUnder(@NotNull final Path root, @NotNull final Path path) {
        if (this.reserved.test(root, path) || hasMetadataSegment(root, path) || isAtomicTemporary(path)) {
            return true;
        }
        final String relative = portableRelative(root, path);
        for (final Glob glob : this.ignored) {
            if (glob.matches(relative)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Normalizes, validates, and order-deduplicates one operand collection.
     *
     * @param paths operand paths
     * @param role role named in validation failures
     * @return immutable absolute normalized paths
     * @throws NullPointerException if an operand path is {@code null}
     * @throws IllegalArgumentException if an operand path is relative
     */
    @NotNull
    private static List<Path> normalize(@NotNull final List<Path> paths, @NotNull final String role) {
        final LinkedHashSet<Path> normalized = new LinkedHashSet<>();
        for (final Path path : paths) {
            Objects.requireNonNull(path, role);
            if (!path.isAbsolute()) {
                throw new IllegalArgumentException(role + " watch path must be absolute: " + path);
            }
            normalized.add(path.normalize());
        }
        return List.copyOf(normalized);
    }

    /**
     * Tests for a metadata directory segment between one root and candidate path.
     *
     * @param root governing root
     * @param path candidate path
     * @return whether a relative segment is exactly {@code .aether-nodes}
     */
    private static boolean hasMetadataSegment(@NotNull final Path root, @NotNull final Path path) {
        if (!path.startsWith(root)) {
            return false;
        }
        for (final Path segment : root.relativize(path)) {
            if (".aether-nodes".equals(segment.toString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests the fixed short temporary naming convention used by atomic outputs.
     *
     * @param path candidate path
     * @return whether its final name has the reserved prefix and suffix
     */
    private static boolean isAtomicTemporary(@NotNull final Path path) {
        final Path name = path.getFileName();
        if (name == null) {
            return false;
        }
        final String text = name.toString();
        return text.startsWith(".aether-nodes-") && text.endsWith(".tmp");
    }

    /**
     * Converts a root-relative host path to portable slash-separated text.
     *
     * @param root governing root
     * @param path descendant path
     * @return portable relative path; empty only when the paths are equal
     */
    @NotNull
    private static String portableRelative(@NotNull final Path root, @NotNull final Path path) {
        final StringJoiner portable = new StringJoiner("/");
        for (final Path segment : root.relativize(path)) {
            portable.add(segment.toString());
        }
        return portable.toString();
    }
}

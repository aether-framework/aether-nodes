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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Creates and removes per-run working directories without following symbolic links.
 *
 * <p>Deletion is best effort and bounded by an entry count. Failures, including an early stop at the bound, are counted
 * rather than thrown because cleanup runs after the process outcome is already known.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TempDirectories {

    /**
     * Prevents construction of the static utility.
     */
    private TempDirectories() {
    }

    /**
     * Creates a temporary directory through the platform provider.
     *
     * @param prefix the file-name prefix
     * @return the created absolute directory path
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IOException if the directory cannot be created
     */
    @NotNull
    public static Path create(@NotNull final String prefix) throws IOException {
        return Files.createTempDirectory(Objects.requireNonNull(prefix, "prefix"));
    }

    /**
     * Deletes at most the configured number of directory entries, children before parents.
     *
     * <p>Symbolic links are deleted as files and are never traversed. A missing root is already clean and returns zero.
     *
     * @param root the root to remove
     * @param maxEntries the maximum visited file-or-directory count
     * @return the number of failed deletions and traversal failures; at least one when the bound stops traversal
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalArgumentException if {@code maxEntries} is negative
     */
    public static int deleteRecursively(@NotNull final Path root, final int maxEntries) {
        Objects.requireNonNull(root, "root");
        if (maxEntries < 0) {
            throw new IllegalArgumentException("maxEntries must not be negative: " + maxEntries);
        }
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        final DeletingVisitor visitor = new DeletingVisitor(maxEntries);
        try {
            Files.walkFileTree(root, visitor);
        } catch (final IOException | SecurityException exception) {
            visitor.recordFailure();
        }
        return visitor.failures();
    }

    /**
     * Deletes entries during an iterative JDK file-tree walk while enforcing the visit bound.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeletingVisitor extends SimpleFileVisitor<Path> {

        /**
         * Maximum number of accepted visits.
         */
        private final int maximum;

        /**
         * Number of accepted visits.
         */
        private int visited;

        /**
         * Number of cleanup failures.
         */
        private int failures;

        /**
         * Whether the visit bound already contributed its one failure.
         */
        private boolean limited;

        /**
         * Creates one bounded visitor.
         *
         * @param maximum the non-negative visit maximum
         */
        private DeletingVisitor(final int maximum) {
            this.maximum = maximum;
        }

        /**
         * Counts a directory before traversal so the root participates in the limit.
         *
         * @param directory the directory about to be entered
         * @param attributes attributes read without following links
         * @return {@link FileVisitResult#CONTINUE} or {@link FileVisitResult#TERMINATE} at the bound
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public FileVisitResult preVisitDirectory(@NotNull final Path directory,
                @NotNull final BasicFileAttributes attributes) {
            Objects.requireNonNull(directory, "directory");
            Objects.requireNonNull(attributes, "attributes");
            return this.acceptVisit();
        }

        /**
         * Deletes one visited file or symbolic link.
         *
         * @param file the entry to delete
         * @param attributes attributes read without following links
         * @return {@link FileVisitResult#CONTINUE} or {@link FileVisitResult#TERMINATE} at the bound
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public FileVisitResult visitFile(@NotNull final Path file,
                @NotNull final BasicFileAttributes attributes) {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(attributes, "attributes");
            final FileVisitResult accepted = this.acceptVisit();
            if (accepted == FileVisitResult.CONTINUE) {
                this.delete(file);
            }
            return accepted;
        }

        /**
         * Records an entry whose metadata could not be read.
         *
         * @param file the inaccessible entry
         * @param exception the provider failure
         * @return {@link FileVisitResult#CONTINUE} while the bound permits traversal
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public FileVisitResult visitFileFailed(@NotNull final Path file,
                @NotNull final IOException exception) {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(exception, "exception");
            final FileVisitResult accepted = this.acceptVisit();
            if (accepted == FileVisitResult.CONTINUE) {
                this.failures++;
            }
            return accepted;
        }

        /**
         * Deletes a directory after all accepted children have been handled.
         *
         * @param directory the directory to remove
         * @param exception a traversal failure, or {@code null}
         * @return {@link FileVisitResult#CONTINUE}
         * @throws NullPointerException if {@code directory} is {@code null}
         */
        @NotNull
        @Override
        public FileVisitResult postVisitDirectory(@NotNull final Path directory,
                @Nullable final IOException exception) {
            Objects.requireNonNull(directory, "directory");
            if (exception != null) {
                this.failures++;
            }
            this.delete(directory);
            return FileVisitResult.CONTINUE;
        }

        /**
         * Reserves one bounded visit or terminates the walk.
         *
         * @return the next traversal action
         */
        @NotNull
        private FileVisitResult acceptVisit() {
            if (this.visited >= this.maximum) {
                if (!this.limited) {
                    this.failures++;
                    this.limited = true;
                }
                return FileVisitResult.TERMINATE;
            }
            this.visited++;
            return FileVisitResult.CONTINUE;
        }

        /**
         * Deletes one accepted entry and converts provider failures to a count.
         *
         * @param entry the file or empty directory to delete
         */
        private void delete(@NotNull final Path entry) {
            try {
                Files.deleteIfExists(entry);
            } catch (final IOException | SecurityException exception) {
                this.failures++;
            }
        }

        /**
         * Records one failure thrown outside a visitor callback.
         */
        private void recordFailure() {
            this.failures++;
        }

        /**
         * Returns the accumulated failure count.
         *
         * @return the non-negative failure count
         */
        private int failures() {
            return this.failures;
        }
    }
}

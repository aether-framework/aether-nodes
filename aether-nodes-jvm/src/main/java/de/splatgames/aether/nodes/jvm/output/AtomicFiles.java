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

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Resolves output names, creates short target-local temporary files, compares exact content, and atomically replaces
 * outputs.
 *
 * <p>The implementation mirrors {@code de.splatgames.aether.nodes.driver.internal.AtomicFiles}; both copies
 * intentionally remain aligned because the JVM module cannot depend on the driver module. Access-denied moves are
 * retried after bounded delays for file indexers on Windows. That provider-specific retry branch is exercised on
 * Windows rather than synthesized on providers that do not produce it. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AtomicFiles {

    /**
     * Mean retry delays after access-denied moves, in milliseconds.
     *
     * <p>Each delay varies by half, so that writers of the same file do not meet again at the same moment.
     */
    private static final long[] MOVE_RETRY_MILLIS = {10L, 25L, 50L, 100L, 250L, 500L};

    /**
     * Maximum random temporary-name creation attempts.
     */
    private static final int TEMP_ATTEMPTS = 3;

    /**
     * Prevents construction of the stateless file utility.
     */
    private AtomicFiles() {
    }

    /**
     * Resolves an output name to a path that lies below its output directory.
     *
     * <p>A portable name such as {@code d:name} is an ordinary file name on most platforms. Windows reads it as a path
     * relative to the current directory of drive D, and resolving it would leave the output directory or silently drop
     * the prefix. Such a name is refused like every other name the file system cannot hold.
     *
     * @param root absolute normalized output directory
     * @param name slash-separated output name
     * @return absolute normalized path below {@code root}
     * @throws NullPointerException if an argument is {@code null}
     * @throws InvalidPathException if the file system cannot hold the name or the name does not lie below {@code root}
     */
    @NotNull
    static Path resolveBelow(@NotNull final Path root, @NotNull final String name) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(name, "name");
        final Path relative = root.getFileSystem().getPath(name);
        final Path target = root.resolve(relative).normalize();
        if (relative.getRoot() != null || target.equals(root) || !target.startsWith(root)) {
            throw new InvalidPathException(name, "Name does not lie below the output directory");
        }
        return target;
    }

    /**
     * Creates a short random sibling temporary file with provider-default permissions.
     *
     * @param parent existing target directory
     * @return newly created path and open stream
     * @throws NullPointerException if {@code parent} is {@code null}
     * @throws FileAlreadyExistsException if all three random names collide
     * @throws IOException if the file cannot otherwise be created
     */
    @NotNull
    static Temp createTemp(@NotNull final Path parent) throws IOException {
        Objects.requireNonNull(parent, "parent");
        for (int attempt = 0; attempt < TEMP_ATTEMPTS; attempt++) {
            final String hex = String.format(Locale.ROOT, "%016x", ThreadLocalRandom.current().nextLong());
            final Path path = parent.resolve(".aether-nodes-" + hex + ".tmp");
            try {
                final OutputStream stream = Files.newOutputStream(
                        path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return new Temp(path, stream);
            } catch (final FileAlreadyExistsException failure) {
                if (attempt == TEMP_ATTEMPTS - 1) {
                    throw failure;
                }
            }
        }
        throw new FileAlreadyExistsException("temporary class output name");
    }

    /**
     * Reports whether a no-follow regular file exactly equals supplied bytes.
     *
     * <p>Metadata and read failures return {@code false}, allowing replacement to produce the actionable failure.
     *
     * @param target existing target candidate
     * @param bytes expected bytes
     * @return whether size and content match exactly
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean sameRegularFile(@NotNull final Path target, @NotNull final byte[] bytes) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(bytes, "bytes");
        try {
            final BasicFileAttributes attributes = Files.readAttributes(
                    target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isRegularFile()
                    && attributes.size() == bytes.length
                    && Arrays.equals(Files.readAllBytes(target), bytes);
        } catch (final IOException | SecurityException _) {
            return false;
        }
    }

    /**
     * Reports whether a no-follow regular file exactly equals a candidate file.
     *
     * <p>Metadata and read failures return {@code false}, allowing replacement to produce the actionable failure.
     *
     * @param target existing target candidate
     * @param candidate complete candidate file
     * @return whether size and content match exactly
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean sameRegularFile(@NotNull final Path target, @NotNull final Path candidate) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(candidate, "candidate");
        try {
            final BasicFileAttributes attributes = Files.readAttributes(
                    target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isRegularFile()
                    && attributes.size() == Files.size(candidate)
                    && Files.mismatch(target, candidate) == -1L;
        } catch (final IOException | SecurityException _) {
            return false;
        }
    }

    /**
     * Rejects a target that is an existing directory without following a final symbolic link.
     *
     * @param target target path
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws FileSystemException if the target is a directory
     * @throws IOException if the target cannot be accepted as a regular-file destination
     */
    static void requireNotDirectory(@NotNull final Path target) throws IOException {
        Objects.requireNonNull(target, "target");
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileSystemException(target.toString(), null, "Is a directory");
        }
    }

    /**
     * Replaces a target atomically when supported and retries bounded access-denied failures.
     *
     * @param temp completed sibling temporary file
     * @param target final target path
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if replacement fails after the bounded retries
     */
    static void move(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        Objects.requireNonNull(temp, "temp");
        Objects.requireNonNull(target, "target");
        for (int attempt = 0; ; attempt++) {
            try {
                moveOnce(temp, target);
                return;
            } catch (final AccessDeniedException failure) {
                if (attempt >= MOVE_RETRY_MILLIS.length) {
                    throw failure;
                }
                try {
                    final long delay = MOVE_RETRY_MILLIS[attempt];
                    Thread.sleep(delay / 2L + ThreadLocalRandom.current().nextLong(delay + 1L));
                } catch (final InterruptedException interruption) {
                    Thread.currentThread().interrupt();
                    final InterruptedIOException interrupted =
                            new InterruptedIOException("class output move interrupted");
                    interrupted.initCause(interruption);
                    throw interrupted;
                }
            }
        }
    }

    /**
     * Deletes a temporary file without replacing the caller's primary failure.
     *
     * @param temp temporary path, which may not exist
     * @throws NullPointerException if {@code temp} is {@code null}
     */
    static void deleteQuietly(@NotNull final Path temp) {
        Objects.requireNonNull(temp, "temp");
        try {
            Files.deleteIfExists(temp);
        } catch (final IOException | SecurityException _) {
            // The caller retains the actionable primary failure.
        }
    }

    /**
     * Attempts one atomic replacement and falls back only when the provider lacks atomic moves.
     *
     * @param temp source temporary file
     * @param target replacement destination
     * @throws IOException if both move forms fail
     */
    private static void moveOnce(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (final AtomicMoveNotSupportedException _) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Couples one newly created temporary path with its open output stream.
     *
     * @param path newly created path
     * @param stream open stream owned by the caller
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Temp(@NotNull Path path, @NotNull OutputStream stream) {
    }
}

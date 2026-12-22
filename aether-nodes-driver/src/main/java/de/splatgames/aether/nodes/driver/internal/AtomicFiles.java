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

package de.splatgames.aether.nodes.driver.internal;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.ApiStatus;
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
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Resolves output names, creates short target-local temporary files, compares content, and moves with bounded
 * Windows-style retries.
 *
 * <p>Output targets and the build cache share the utility so publication has one atomic-replacement implementation.
 * Temporary names never embed the target file name, so a legal maximum-length output still has room for its sibling
 * temporary file. JVM class output mirrors the applicable operations in
 * {@code de.splatgames.aether.nodes.jvm.output.AtomicFiles}; the copies remain separate because the JVM module cannot
 * depend on the driver module. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class AtomicFiles {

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
    public static Path resolveBelow(@NotNull final Path root, @NotNull final String name) {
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
     * Creates a short random sibling temporary file with default provider permissions.
     *
     * @param parent existing target directory
     * @return newly created path and open output stream
     * @throws IOException if three names collide or the file cannot be created
     */
    @NotNull
    public static TempOutput createTemp(@NotNull final Path parent) throws IOException {
        FileAlreadyExistsException collision = null;
        for (int attempt = 0; attempt < TEMP_ATTEMPTS; attempt++) {
            final String hex = String.format(java.util.Locale.ROOT, "%016x", ThreadLocalRandom.current().nextLong());
            final Path path = parent.resolve(".aether-nodes-" + hex + ".tmp");
            try {
                final OutputStream stream = Files.newOutputStream(
                        path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return new TempOutput(path, stream);
            } catch (final FileAlreadyExistsException failure) {
                collision = failure;
            }
        }
        throw collision == null ? new FileAlreadyExistsException("temporary output name") : collision;
    }

    /**
     * Reports whether an existing no-follow regular file has an expected size and digest.
     *
     * <p>Read and metadata failures return {@code false} so the caller can attempt replacement and report that
     * operation's actionable failure instead.
     *
     * @param target existing target candidate
     * @param size expected byte size
     * @param digest expected SHA-256 digest
     * @return whether size and content match
     */
    public static boolean unchanged(@NotNull final Path target, final long size, @NotNull final Digest digest) {
        try {
            final BasicFileAttributes attributes = Files.readAttributes(
                    target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isRegularFile() && attributes.size() == size && Digest.ofFile(target).equals(digest);
        } catch (final IOException | SecurityException _) {
            return false;
        }
    }

    /**
     * Adds owner execute permission when the provider exposes a POSIX view.
     *
     * @param file newly written temporary or committed file
     * @throws IOException if POSIX permissions cannot be read or changed
     */
    public static void addOwnerExecute(@NotNull final Path file) throws IOException {
        final PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (view == null) {
            return;
        }
        final Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
        permissions.addAll(view.readAttributes().permissions());
        if (permissions.add(PosixFilePermission.OWNER_EXECUTE)) {
            view.setPermissions(permissions);
        }
    }

    /**
     * Moves a completed sibling temporary file into place atomically when supported.
     *
     * <p>An access-denied move is retried six times within about a second. Interruption restores the thread flag and
     * aborts with an I/O failure.
     *
     * @param temp completed temporary file
     * @param target final target path
     * @throws FileSystemException if denied access is caused by a directory at the target
     * @throws IOException if replacement fails after the bounded retries
     */
    public static void move(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                moveOnce(temp, target);
                return;
            } catch (final AccessDeniedException failure) {
                if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                    // Windows reports a directory at the target as denied access.
                    throw new FileSystemException(target.toString(), null, "Is a directory");
                }
                if (attempt >= MOVE_RETRY_MILLIS.length) {
                    throw failure;
                }
                try {
                    final long delay = MOVE_RETRY_MILLIS[attempt];
                    Thread.sleep(delay / 2L + ThreadLocalRandom.current().nextLong(delay + 1L));
                } catch (final InterruptedException interruption) {
                    Thread.currentThread().interrupt();
                    final InterruptedIOException interrupted = new InterruptedIOException("output move interrupted");
                    interrupted.initCause(interruption);
                    throw interrupted;
                }
            }
        }
    }

    /**
     * Deletes a temporary file without replacing the primary failure.
     *
     * @param temp temporary path, which may not exist
     */
    public static void deleteBestEffort(@NotNull final Path temp) {
        try {
            Files.deleteIfExists(temp);
        } catch (final IOException | SecurityException _) {
            // The caller retains the actionable primary failure.
        }
    }

    /**
     * Attempts one atomic replacement and falls back when the provider lacks atomic moves.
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
     * Couples one newly created temporary path with its unbuffered output stream.
     *
     * @param path newly created path
     * @param stream open output stream owned by the caller
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TempOutput(@NotNull Path path, @NotNull OutputStream stream) {
    }
}

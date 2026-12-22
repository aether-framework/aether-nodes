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

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Publishes each accepted class atomically beneath one absolute normalized directory root.
 *
 * <p>Writes and close are serialized by a private lock. Equal existing regular-file bytes are retained unchanged. A
 * different file or final symbolic link is replaced through a sibling temporary file. Parent symbolic links are
 * followed by the file-system provider. Closing never performs stale-output cleanup or removes unrelated files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectoryClassOutput implements ClassOutput {

    /**
     * Absolute normalized class-directory root.
     */
    @NotNull
    private final Path root;

    /**
     * Portable path claims confined to {@link #lock}.
     */
    @NotNull
    private final EntryClaims claims = new EntryClaims();

    /**
     * Serializes writes and lifecycle changes.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Whether close has begun. Guarded by {@link #lock}.
     */
    private boolean closed;

    /**
     * Creates one open output without touching the file system.
     *
     * @param root absolute normalized class-directory root
     * @throws NullPointerException if {@code root} is {@code null}
     */
    DirectoryClassOutput(@NotNull final Path root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    /**
     * Validates and atomically publishes one class while holding the private lock.
     *
     * @param emitted complete emitted class
     * @throws NullPointerException if {@code emitted} is {@code null}
     * @throws IllegalStateException if the output is closed
     * @throws IllegalArgumentException if the class path is invalid or conflicts with an accepted path
     * @throws IOException if directories, temporary output, or replacement cannot be completed
     */
    @Blocking
    @Override
    public void write(@NotNull final EmittedClass emitted) throws IOException {
        Objects.requireNonNull(emitted, "emitted");
        synchronized (this.lock) {
            requireOpen();
            final String path = emitted.classFilePath();
            EntryPaths.requireValid(path, "class file path", Integer.MAX_VALUE);
            this.claims.check(path);
            final Path target = AtomicFiles.resolveBelow(this.root, path);
            final Path parent = target.getParent();
            if (parent == null) {
                throw new IOException("class file path " + target + " has no parent directory");
            }
            Files.createDirectories(parent);
            AtomicFiles.requireNotDirectory(target);
            final byte[] bytes = emitted.bytes();
            if (!AtomicFiles.sameRegularFile(target, bytes)) {
                writeChanged(target, parent, bytes);
            }
            this.claims.claim(path);
        }
    }

    /**
     * Marks the directory output closed without deleting any file.
     */
    @Blocking
    @Override
    public void close() {
        synchronized (this.lock) {
            this.closed = true;
        }
    }

    /**
     * Returns the absolute normalized class-directory root.
     *
     * @return bounded directory-output summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ClassOutput.directory[" + this.root + ']';
    }

    /**
     * Writes changed bytes to a sibling temporary file and replaces the target.
     *
     * @param target final class file
     * @param parent existing parent directory
     * @param bytes complete class bytes
     * @throws IOException if temporary writing or replacement fails
     */
    private static void writeChanged(@NotNull final Path target,
            @NotNull final Path parent,
            @NotNull final byte[] bytes) throws IOException {
        final AtomicFiles.Temp temp = AtomicFiles.createTemp(parent);
        try {
            try (OutputStream stream = temp.stream()) {
                stream.write(bytes);
            }
            AtomicFiles.move(temp.path(), target);
        } catch (final IOException | RuntimeException failure) {
            AtomicFiles.deleteQuietly(temp.path());
            throw failure;
        }
    }

    /**
     * Rejects use after the first close call.
     *
     * @throws IllegalStateException if closed
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("class output is closed");
        }
    }
}

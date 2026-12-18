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

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.TreeMap;
import java.util.zip.ZipOutputStream;

/**
 * Buffers accepted classes and publishes one deterministic jar when first closed.
 *
 * <p>Writes and close are serialized by a private lock. Resources are claimed before class writes begin, and classes
 * cannot replace or structurally conflict with them. Closing marks the output closed before any I/O, writes through a
 * sibling temporary file, preserves an equal existing regular file, and clears retained entry bytes even after failure.
 * A later close never retries publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JarClassOutput implements ClassOutput {

    /**
     * Absolute normalized final jar path.
     */
    @NotNull
    private final Path file;

    /**
     * Immutable timestamp, compression, manifest, and resource specification.
     */
    @NotNull
    private final JarSpec spec;

    /**
     * Manifest, resource, and class claims confined to {@link #lock}.
     */
    @NotNull
    private final EntryClaims claims;

    /**
     * Resource and class bytes in natural entry-name order, guarded by {@link #lock}.
     */
    @NotNull
    private final TreeMap<String, byte[]> entries;

    /**
     * Serializes writes, publication, and lifecycle changes.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Whether close has begun. Guarded by {@link #lock}.
     */
    private boolean closed;

    /**
     * Creates one open buffered jar output without performing I/O.
     *
     * @param file absolute normalized final jar path
     * @param spec immutable validated specification
     * @throws NullPointerException if an argument is {@code null}
     */
    JarClassOutput(@NotNull final Path file, @NotNull final JarSpec spec) {
        this.file = Objects.requireNonNull(file, "file");
        this.spec = Objects.requireNonNull(spec, "spec");
        this.claims = EntryClaims.withGeneratedManifest();
        this.entries = new TreeMap<>();
        for (final String path : this.spec.resourcePaths()) {
            this.claims.claim(path);
            this.entries.put(path, Objects.requireNonNull(this.spec.resource(path), "resource"));
        }
    }

    /**
     * Validates and buffers one class while holding the private lock.
     *
     * @param emitted complete emitted class
     * @throws NullPointerException if {@code emitted} is {@code null}
     * @throws IllegalStateException if the output is closed
     * @throws IllegalArgumentException if the class path is invalid, too long, or conflicts with an accepted entry
     */
    @Blocking
    @Override
    public void write(@NotNull final EmittedClass emitted) {
        Objects.requireNonNull(emitted, "emitted");
        synchronized (this.lock) {
            requireOpen();
            final String path = emitted.classFilePath();
            EntryPaths.requireValid(path, "class file path", Integer.MAX_VALUE);
            EntryPaths.requireEntryName(path, "class file path");
            this.claims.check(path);
            this.entries.put(path, emitted.bytes());
            this.claims.claim(path);
        }
    }

    /**
     * Publishes the manifest and buffered entries exactly once, then releases retained bytes.
     *
     * @throws IOException if parent creation, temporary writing, or replacement fails
     */
    @Blocking
    @Override
    public void close() throws IOException {
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            try {
                final Path parent = this.file.getParent();
                if (parent == null) {
                    throw new IOException("jar path " + this.file + " has no parent directory");
                }
                Files.createDirectories(parent);
                AtomicFiles.requireNotDirectory(this.file);
                publish(parent);
            } finally {
                this.entries.clear();
            }
        }
    }

    /**
     * Returns the final path and currently retained entry count.
     *
     * @return bounded jar-output summary read under the private lock
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            return "ClassOutput.jar[" + this.file + ", " + this.entries.size() + " entries]";
        }
    }

    /**
     * Writes a completed candidate and replaces the target only when bytes differ.
     *
     * @param parent existing target parent directory
     * @throws IOException if temporary writing or replacement fails
     */
    private void publish(@NotNull final Path parent) throws IOException {
        final AtomicFiles.Temp temp = AtomicFiles.createTemp(parent);
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(temp.stream()))) {
                JarBytes.write(zip, this.spec, this.entries);
            }
            if (AtomicFiles.sameRegularFile(this.file, temp.path())) {
                AtomicFiles.deleteQuietly(temp.path());
            } else {
                AtomicFiles.move(temp.path(), this.file);
            }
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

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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.internal.AtomicFiles;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implements the Go-style multi-process directory cache behind {@link BuildCache#onDisk(Path, CachePolicy)}.
 *
 * <p>Gets and puts are lock-free across threads and processes. Immutable blobs are published before the result
 * manifest, and the replaceable action entry is published last. Only close-time trimming uses the shared lock registry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiskBuildCache implements BuildCache {

    /**
     * Marker text written once at the cache root.
     */
    @NotNull
    private static final String README_TEXT = "This directory is an Aether Nodes build cache.\n"
            + "Every file in it can be recreated; the directory is safe to delete when no build runs.\n";

    /**
     * Nanoseconds per epoch second.
     */
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /**
     * Cache root exactly as supplied by the caller.
     */
    @NotNull
    private final Path root;

    /**
     * Lookup verification and close-time trimming policy.
     */
    @NotNull
    private final CachePolicy policy;

    /**
     * Clock used for deterministic access times and trim decisions.
     */
    @NotNull
    private final InstantSource clock;

    /**
     * Process-wide trim lock registry.
     */
    @NotNull
    private final FileLockRegistry locks;

    /**
     * Successful lookup counter.
     */
    @NotNull
    private final AtomicLong hits = new AtomicLong();

    /**
     * Unsuccessful lookup counter.
     */
    @NotNull
    private final AtomicLong misses = new AtomicLong();

    /**
     * Successful put counter.
     */
    @NotNull
    private final AtomicLong puts = new AtomicLong();

    /**
     * Corruption observation counter.
     */
    @NotNull
    private final AtomicLong corrupt = new AtomicLong();

    /**
     * Idempotent close guard and use-after-close marker.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Stores an initialized directory cache.
     *
     * @param root initialized cache root
     * @param policy cache policy
     * @param clock clock source
     * @param locks trim lock registry
     */
    private DiskBuildCache(@NotNull final Path root,
            @NotNull final CachePolicy policy,
            @NotNull final InstantSource clock,
            @NotNull final FileLockRegistry locks) {
        this.root = root;
        this.policy = policy;
        this.clock = clock;
        this.locks = locks;
    }

    /**
     * Creates the cache root, marker, and version directory and returns an open cache.
     *
     * @param root cache root
     * @param policy cache policy
     * @param clock clock source
     * @param locks trim lock registry
     * @return initialized open disk cache
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if required directories or the marker cannot be created
     */
    @NotNull
    static DiskBuildCache open(@NotNull final Path root,
            @NotNull final CachePolicy policy,
            @NotNull final InstantSource clock,
            @NotNull final FileLockRegistry locks) throws IOException {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(locks, "locks");
        try {
            Files.createDirectories(root);
            try {
                Files.writeString(
                        root.resolve(CacheFormat.README),
                        README_TEXT,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE);
            } catch (final FileAlreadyExistsException _) {
                // Any existing marker content belongs to the already initialized cache.
            }
            Files.createDirectories(root.resolve(CacheFormat.VERSION_DIRECTORY));
            return new DiskBuildCache(root, policy, clock, locks);
        } catch (final SecurityException failure) {
            throw accessDenied(root.toString(), failure);
        }
    }

    /**
     * Validates an action entry, result manifest, and referenced blobs without throwing for cache state.
     *
     * @param key action key
     * @return validated hit, no-entry miss, or corruption miss
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @NotNull
    @Override
    public Lookup get(@NotNull final ActionKey key) {
        this.ensureOpen();
        Objects.requireNonNull(key, "key");
        final String expectedAction = key.digest().toHex();
        final Path actionFile = CacheFormat.actionFile(this.root, key);
        final BasicFileAttributes actionAttributes;
        try {
            actionAttributes = Files.readAttributes(
                    actionFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (final NoSuchFileException _) {
            return this.miss(new RebuildReason.NoEntry());
        } catch (final IOException | SecurityException failure) {
            return this.corruptMiss("cannot read action entry: " + IoReasons.of(failure));
        }
        if (!actionAttributes.isRegularFile()) {
            return this.corruptMiss("malformed action entry");
        }
        final byte[] actionBytes;
        try (InputStream input = Files.newInputStream(actionFile)) {
            actionBytes = input.readNBytes(CacheFormat.MAX_ACTION_LINE_BYTES + 1);
        } catch (final NoSuchFileException _) {
            return this.miss(new RebuildReason.NoEntry());
        } catch (final IOException | SecurityException failure) {
            return this.corruptMiss("cannot read action entry: " + IoReasons.of(failure));
        }
        final CacheFormat.ActionLine line = CacheFormat.parseActionLine(actionBytes);
        if (line == null) {
            return this.corruptMiss("malformed action entry");
        }
        if (!line.action().toHex().equals(expectedAction)) {
            return this.corruptMiss("action entry names another key");
        }
        final Path manifestFile = CacheFormat.blobFile(this.root, line.manifest());
        final BasicFileAttributes manifestAttributes;
        try {
            manifestAttributes = Files.readAttributes(
                    manifestFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (final NoSuchFileException _) {
            return this.corruptMiss("missing result manifest");
        } catch (final IOException | SecurityException failure) {
            return this.corruptMiss("cannot read result manifest: " + IoReasons.of(failure));
        }
        if (!manifestAttributes.isRegularFile()) {
            return this.corruptMiss("missing result manifest");
        }
        if (manifestAttributes.size() != line.size()) {
            return this.corruptMiss("result manifest has " + manifestAttributes.size()
                    + " bytes, expected " + line.size());
        }
        final byte[] manifestBytes;
        try {
            manifestBytes = Files.readAllBytes(manifestFile);
        } catch (final NoSuchFileException _) {
            return this.corruptMiss("missing result manifest");
        } catch (final IOException | SecurityException failure) {
            return this.corruptMiss("cannot read result manifest: " + IoReasons.of(failure));
        }
        if (!Digest.of(manifestBytes).equals(line.manifest())) {
            return this.corruptMiss("result manifest does not match its digest");
        }
        final CacheFormat.ParsedManifest parsed = CacheFormat.parseManifest(manifestBytes);
        if (parsed == null) {
            return this.corruptMiss("malformed result manifest");
        }
        for (final SortedMap.Entry<Digest, Long> item : parsed.sizes().entrySet()) {
            final String hex = item.getKey().toHex();
            final Path blobFile = CacheFormat.blobFile(this.root, item.getKey());
            final BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(
                        blobFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (final NoSuchFileException _) {
                return this.corruptMiss("missing blob " + hex);
            } catch (final IOException | SecurityException failure) {
                return this.corruptMiss("cannot read blob " + hex + ": " + IoReasons.of(failure));
            }
            if (!attributes.isRegularFile()) {
                return this.corruptMiss("missing blob " + hex);
            }
            if (attributes.size() != item.getValue()) {
                return this.corruptMiss("blob " + hex + " has " + attributes.size()
                        + " bytes, expected " + item.getValue());
            }
            if (this.policy.verify()) {
                final byte[] bytes;
                try {
                    bytes = Files.readAllBytes(blobFile);
                } catch (final IOException | SecurityException failure) {
                    return this.corruptMiss("cannot read blob " + hex + ": " + IoReasons.of(failure));
                }
                if (!Digest.of(bytes).equals(item.getKey())) {
                    return this.corruptMiss("blob " + hex + " does not match its digest");
                }
            }
        }
        this.touchAction(actionFile, actionAttributes.lastModifiedTime().toInstant());
        this.hits.incrementAndGet();
        return new Hit(parsed.entry());
    }

    /**
     * Reads and hashes one blob, returning no value for every file-system or content failure.
     *
     * @param digest expected digest
     * @return fresh verified bytes, or {@code null}
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Override
    public byte @Nullable [] blob(@NotNull final Digest digest) {
        this.ensureOpen();
        Objects.requireNonNull(digest, "digest");
        final Path file = CacheFormat.blobFile(this.root, digest);
        try {
            final BasicFileAttributes attributes = Files.readAttributes(
                    file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile()) {
                return null;
            }
            if (attributes.size() > CacheFormat.MAX_BLOB_BYTES) {
                this.corrupt.incrementAndGet();
                return null;
            }
            final byte[] bytes = Files.readAllBytes(file);
            if (!Digest.of(bytes).equals(digest)) {
                this.corrupt.incrementAndGet();
                return null;
            }
            return bytes;
        } catch (final IOException | SecurityException _) {
            return null;
        }
    }

    /**
     * Publishes all referenced blobs, then the manifest blob, and finally the replaceable action entry.
     *
     * @param key action key
     * @param write validated entry and exact blobs
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the cache is closed
     * @throws IllegalArgumentException if the serialized result manifest exceeds the supported limit
     * @throws IOException if any cache file cannot be stored; the cache remains usable
     */
    @Override
    public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException {
        this.ensureOpen();
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(write, "write");
        final SortedMap<Digest, Long> sizes = new TreeMap<>();
        for (final Digest digest : write.digests()) {
            sizes.put(digest, (long) write.blobUnsafe(digest).length);
        }
        final byte[] manifestBytes = CacheFormat.manifestBytes(write.entry(), sizes);
        CacheFormat.requireManifestSize(manifestBytes, CacheFormat.MAX_MANIFEST_BYTES);
        for (final Digest digest : write.digests()) {
            this.storeBlob(digest, write.blobUnsafe(digest));
        }
        final Digest manifestDigest = Digest.of(manifestBytes);
        this.storeBlob(manifestDigest, manifestBytes);
        final byte[] actionBytes = CacheFormat.actionLine(
                key, manifestDigest, manifestBytes.length, epochNanos(this.clock.instant()));
        this.storeAction(CacheFormat.actionFile(this.root, key), actionBytes);
        this.puts.incrementAndGet();
    }

    /**
     * Returns a non-blocking counter snapshot, including final values after close.
     *
     * @return cache statistics
     */
    @NotNull
    @Override
    public CacheStats stats() {
        return new CacheStats(
                this.hits.get(), this.misses.get(), this.puts.get(), this.corrupt.get());
    }

    /**
     * Marks the cache closed once and performs best-effort trimming when due.
     */
    @Override
    public void close() {
        if (this.closed.compareAndSet(false, true)) {
            CacheTrimmer.trimIfDue(this.root, this.policy, this.clock, this.locks);
        }
    }

    /**
     * Stores one immutable blob, reusing it only when size and digest both match.
     *
     * @param digest expected content digest
     * @param bytes content bytes
     * @throws IOException if the blob cannot be stored
     */
    private void storeBlob(@NotNull final Digest digest,
            @NotNull final byte[] bytes) throws IOException {
        final Path target = CacheFormat.blobFile(this.root, digest);
        try {
            Files.createDirectories(target.getParent());
            if (AtomicFiles.unchanged(target, bytes.length, digest)) {
                this.touchBestEffort(target, this.clock.instant());
                return;
            }
            this.writeAtomically(target, bytes);
            this.touchBestEffort(target, this.clock.instant());
        } catch (final SecurityException failure) {
            throw accessDenied(this.relative(target), failure);
        }
    }

    /**
     * Atomically replaces one action entry.
     *
     * @param target action path
     * @param bytes complete action line
     * @throws IOException if the action cannot be stored
     */
    private void storeAction(@NotNull final Path target, @NotNull final byte[] bytes) throws IOException {
        try {
            Files.createDirectories(target.getParent());
            this.writeAtomically(target, bytes);
        } catch (final SecurityException failure) {
            throw accessDenied(this.relative(target), failure);
        }
    }

    /**
     * Writes bytes to a short sibling temporary and atomically replaces the target.
     *
     * @param target final path
     * @param bytes bytes to publish
     * @throws IOException if temporary creation, writing, closing, or moving fails
     */
    private void writeAtomically(@NotNull final Path target, @NotNull final byte[] bytes) throws IOException {
        Path temporary = null;
        try {
            final AtomicFiles.TempOutput temp = AtomicFiles.createTemp(target.getParent());
            temporary = temp.path();
            try (OutputStream output = temp.stream()) {
                output.write(bytes);
            }
            AtomicFiles.move(temporary, target);
        } catch (final IOException | RuntimeException failure) {
            if (temporary != null) {
                AtomicFiles.deleteBestEffort(temporary);
            }
            throw failure;
        }
    }

    /**
     * Refreshes a blob mtime without turning a successful content reuse into a failure.
     *
     * @param file blob file
     * @param now replacement mtime
     */
    private void touchBestEffort(@NotNull final Path file, @NotNull final Instant now) {
        try {
            Files.setLastModifiedTime(file, FileTime.from(now));
        } catch (final IOException | SecurityException _) {
            // A stale-but-valid blob remains usable and a later put or hit can refresh it.
        }
    }

    /**
     * Refreshes an action entry only after the configured touch interval.
     *
     * @param file action file
     * @param modified current action mtime
     */
    private void touchAction(@NotNull final Path file, @NotNull final Instant modified) {
        final Instant now = this.clock.instant();
        if (Duration.between(modified, now).compareTo(this.policy.touchInterval()) > 0) {
            this.touchBestEffort(file, now);
        }
    }

    /**
     * Creates and counts a normal miss.
     *
     * @param reason rebuild reason
     * @return reason-bearing miss
     */
    @NotNull
    private Lookup miss(@NotNull final RebuildReason reason) {
        this.misses.incrementAndGet();
        return new Miss(reason);
    }

    /**
     * Creates and counts a corruption miss.
     *
     * @param detail deterministic path-free detail
     * @return corruption miss
     */
    @NotNull
    private Lookup corruptMiss(@NotNull final String detail) {
        this.corrupt.incrementAndGet();
        return this.miss(new RebuildReason.CacheCorrupt(detail));
    }

    /**
     * Rejects operations after close.
     *
     * @throws IllegalStateException if the cache is closed
     */
    private void ensureOpen() {
        if (this.closed.get()) {
            throw new IllegalStateException("build cache is closed");
        }
    }

    /**
     * Returns a cache-root-relative path for a file-system failure.
     *
     * @param path path below the root
     * @return relative display text
     */
    @NotNull
    private String relative(@NotNull final Path path) {
        return this.root.relativize(path).toString();
    }

    /**
     * Converts an instant to non-negative epoch nanoseconds with saturation.
     *
     * @param instant instant to encode
     * @return zero before 1970, exact epoch nanoseconds when representable, otherwise {@link Long#MAX_VALUE}
     */
    private static long epochNanos(@NotNull final Instant instant) {
        if (instant.isBefore(Instant.EPOCH)) {
            return 0L;
        }
        try {
            return Math.addExact(
                    Math.multiplyExact(instant.getEpochSecond(), NANOS_PER_SECOND), instant.getNano());
        } catch (final ArithmeticException _) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Creates a checked access-denied failure while preserving its security cause.
     *
     * @param file relative or caller-supplied path text
     * @param cause security failure
     * @return checked access-denied failure
     */
    @NotNull
    private static AccessDeniedException accessDenied(@NotNull final String file,
            @NotNull final SecurityException cause) {
        final AccessDeniedException denied = new AccessDeniedException(file);
        denied.initCause(cause);
        return denied;
    }
}

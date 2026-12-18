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

import de.splatgames.aether.nodes.driver.internal.AtomicFiles;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Performs the bounded best-effort cache cleanup triggered by disk-cache close.
 *
 * <p>The walk visits the root and the fixed 256 version-1 fan-out directories without recursion. Work and memory are
 * linear in cache-owned files already present. Cancellation is not observed because close must release the cache
 * without another failure mode. Individual file and directory failures are ignored, allowing unrelated cache entries
 * to be cleaned. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CacheTrimmer {

    /**
     * Grace period that protects temporary files belonging to active or recently crashed writes.
     */
    @NotNull
    static final Duration TEMPORARY_GRACE = Duration.ofHours(1);

    /**
     * Maximum trim timestamp bytes read, plus one byte used to detect oversize input.
     */
    private static final int TRIM_STAMP_READ_BYTES = 65;

    /**
     * Prevents construction of the stateless trimming utility.
     */
    private CacheTrimmer() {
    }

    /**
     * Trims a cache when its cross-process interval has elapsed and the lock is immediately available.
     *
     * <p>The method never throws for file-system state. A failure to read or write the stamp or acquire the lock
     * returns a non-performed report. Failures during the walk leave the affected file in place and continue.
     *
     * @param root existing cache root
     * @param policy trimming and retention policy
     * @param clock source of the deterministic current instant
     * @param locks process-wide lock-file registry
     * @return immutable report of successful removals
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static TrimReport trimIfDue(@NotNull final Path root,
            @NotNull final CachePolicy policy,
            @NotNull final InstantSource clock,
            @NotNull final FileLockRegistry locks) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(locks, "locks");
        final Instant now = clock.instant();
        if (!isDue(root, policy, now)) {
            return new TrimReport(false, 0, 0, 0);
        }
        final FileLockRegistry.Held held;
        try {
            held = locks.tryAcquire(root.resolve(CacheFormat.LOCK_FILE));
        } catch (final IOException | SecurityException _) {
            return new TrimReport(false, 0, 0, 0);
        }
        if (held == null) {
            return new TrimReport(false, 0, 0, 0);
        }
        try (held) {
            if (!isDue(root, policy, now) || !writeStamp(root, now)) {
                return new TrimReport(false, 0, 0, 0);
            }
            final Duration cutoff = saturatingPlus(policy.unusedLimit(), policy.touchInterval());
            final ScanState state = new ScanState();
            scanRootTemporaries(root, now, state);
            for (int fanOut = 0; fanOut < 256; fanOut++) {
                final String name = String.format(Locale.ROOT, "%02x", fanOut);
                scanFanOut(root, root.resolve(CacheFormat.VERSION_DIRECTORY).resolve(name), now, cutoff, state);
            }
            removeStaleUnreferencedBlobs(now, cutoff, state);
            if (policy.maxBytes() > 0L) {
                enforceSize(policy.maxBytes(), now, cutoff, state);
            }
            return new TrimReport(
                    true, state.entriesRemoved, state.blobsRemoved, state.temporariesRemoved);
        }
    }

    /**
     * Checks the regular trim stamp against both elapsed time and bounded future skew.
     *
     * <p>A missing or non-regular stamp makes trimming due without opening that path.
     *
     * @param root cache root
     * @param policy interval and touch-skew policy
     * @param now current instant
     * @return whether a trim attempt is due
     */
    private static boolean isDue(@NotNull final Path root,
            @NotNull final CachePolicy policy,
            @NotNull final Instant now) {
        final Path stamp = root.resolve(CacheFormat.TRIM_FILE);
        try {
            final BasicFileAttributes attributes = Files.readAttributes(
                    stamp, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile()) {
                return true;
            }
        } catch (final NoSuchFileException _) {
            return true;
        } catch (final IOException | SecurityException _) {
            return true;
        }
        try (InputStream input = Files.newInputStream(stamp)) {
            final byte[] bytes = input.readNBytes(TRIM_STAMP_READ_BYTES);
            if (bytes.length > 64) {
                return true;
            }
            int length = bytes.length;
            if (length > 0 && bytes[length - 1] == '\n') {
                length--;
            }
            final String text = new String(bytes, 0, length, StandardCharsets.US_ASCII);
            final long seconds = Long.parseLong(text);
            final Instant last = Instant.ofEpochSecond(seconds);
            final Duration elapsed = Duration.between(last, now);
            return !(elapsed.compareTo(policy.trimInterval()) < 0
                    && elapsed.compareTo(policy.touchInterval().negated()) > 0);
        } catch (final NoSuchFileException _) {
            return true;
        } catch (final IOException | SecurityException | NumberFormatException | DateTimeException _) {
            return true;
        }
    }

    /**
     * Atomically records the current epoch second before walking files.
     *
     * @param root cache root
     * @param now current instant
     * @return whether the stamp was published
     */
    private static boolean writeStamp(@NotNull final Path root, @NotNull final Instant now) {
        Path temporary = null;
        try {
            final AtomicFiles.TempOutput temp = AtomicFiles.createTemp(root);
            temporary = temp.path();
            final byte[] bytes = (now.getEpochSecond() + "\n").getBytes(StandardCharsets.US_ASCII);
            try (OutputStream output = temp.stream()) {
                output.write(bytes);
            }
            AtomicFiles.move(temporary, root.resolve(CacheFormat.TRIM_FILE));
            return true;
        } catch (final IOException | SecurityException _) {
            if (temporary != null) {
                AtomicFiles.deleteBestEffort(temporary);
            }
            return false;
        }
    }

    /**
     * Removes stale owned temporary files directly below the cache root.
     *
     * @param root cache root
     * @param now current instant
     * @param state mutable scan state
     */
    private static void scanRootTemporaries(@NotNull final Path root,
            @NotNull final Instant now,
            @NotNull final ScanState state) {
        final List<String> names = listNames(root);
        for (final String name : names) {
            if (CacheFormat.classify(name) == CacheFormat.Kind.TEMPORARY) {
                scanTemporary(root.resolve(name), now, state);
            }
        }
    }

    /**
     * Scans one fixed fan-out directory in deterministic file-name order.
     *
     * @param root cache root
     * @param directory fan-out directory
     * @param now current instant
     * @param cutoff stale action and blob age
     * @param state mutable scan state
     */
    private static void scanFanOut(@NotNull final Path root,
            @NotNull final Path directory,
            @NotNull final Instant now,
            @NotNull final Duration cutoff,
            @NotNull final ScanState state) {
        final List<String> names = listNames(directory);
        for (final String name : names) {
            final Path file = directory.resolve(name);
            final CacheFormat.Kind kind = CacheFormat.classify(name);
            switch (kind) {
                case ACTION -> scanAction(root, file, name, now, cutoff, state);
                case BLOB -> scanBlob(file, name, state);
                case TEMPORARY -> scanTemporary(file, now, state);
                case OTHER -> {
                    // Files outside the owned layout are intentionally untouched.
                }
            }
        }
    }

    /**
     * Reads and sorts one directory while containing listing failures.
     *
     * @param directory directory to list
     * @return owned sorted names, or an empty list when unavailable
     */
    @NotNull
    private static List<String> listNames(@NotNull final Path directory) {
        final List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (final Path path : stream) {
                names.add(path.getFileName().toString());
            }
        } catch (final IOException | DirectoryIteratorException | UncheckedIOException | SecurityException _) {
            return names;
        }
        names.sort(String::compareTo);
        return names;
    }

    /**
     * Deletes a stale temporary or remembers the size of a protected one.
     *
     * @param file temporary file
     * @param now current instant
     * @param state mutable scan state
     */
    private static void scanTemporary(@NotNull final Path file,
            @NotNull final Instant now,
            @NotNull final ScanState state) {
        final BasicFileAttributes attributes = readAttributes(file);
        if (attributes == null) {
            return;
        }
        if (isStale(attributes.lastModifiedTime().toInstant(), now, TEMPORARY_GRACE) && delete(file)) {
            state.temporariesRemoved++;
        }
    }

    /**
     * Removes a stale action or validates and remembers a live action and its references.
     *
     * @param root cache root
     * @param file action file
     * @param name action file name
     * @param now current instant
     * @param cutoff stale age
     * @param state mutable scan state
     */
    private static void scanAction(@NotNull final Path root,
            @NotNull final Path file,
            @NotNull final String name,
            @NotNull final Instant now,
            @NotNull final Duration cutoff,
            @NotNull final ScanState state) {
        final BasicFileAttributes attributes = readAttributes(file);
        if (attributes == null) {
            if (delete(file)) {
                state.entriesRemoved++;
            }
            return;
        }
        if (isStale(attributes.lastModifiedTime().toInstant(), now, cutoff)) {
            if (delete(file)) {
                state.entriesRemoved++;
            }
            return;
        }
        final LiveEntry entry = readLiveEntry(root, file, name, attributes);
        if (entry == null) {
            if (delete(file)) {
                state.entriesRemoved++;
            }
            return;
        }
        state.liveEntries.add(entry);
        for (final Digest digest : entry.digests()) {
            state.references.merge(digest, 1, Integer::sum);
        }
    }

    /**
     * Validates a fresh regular action entry, its result manifest, and the action-file name.
     *
     * @param root cache root
     * @param file action file
     * @param name action file name
     * @param attributes action attributes
     * @return live entry, or {@code null} when any validation fails
     */
    @Nullable
    private static LiveEntry readLiveEntry(@NotNull final Path root,
            @NotNull final Path file,
            @NotNull final String name,
            @NotNull final BasicFileAttributes attributes) {
        if (!attributes.isRegularFile()) {
            return null;
        }
        try (InputStream input = Files.newInputStream(file)) {
            final byte[] actionBytes = input.readNBytes(CacheFormat.MAX_ACTION_LINE_BYTES + 1);
            final CacheFormat.ActionLine line = CacheFormat.parseActionLine(actionBytes);
            if (line == null || !line.action().toHex().equals(name.substring(0, 64))) {
                return null;
            }
            final Path manifestFile = CacheFormat.blobFile(root, line.manifest());
            final BasicFileAttributes manifestAttributes = Files.readAttributes(
                    manifestFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!manifestAttributes.isRegularFile() || manifestAttributes.size() != line.size()) {
                return null;
            }
            final byte[] manifestBytes = Files.readAllBytes(manifestFile);
            if (!Digest.of(manifestBytes).equals(line.manifest())) {
                return null;
            }
            final CacheFormat.ParsedManifest parsed = CacheFormat.parseManifest(manifestBytes);
            if (parsed == null) {
                return null;
            }
            final SortedSet<Digest> digests = new TreeSet<>(parsed.sizes().keySet());
            digests.add(line.manifest());
            return new LiveEntry(
                    file,
                    name,
                    attributes.lastModifiedTime().toInstant(),
                    attributes.size(),
                    java.util.Collections.unmodifiableSortedSet(digests));
        } catch (final IOException | SecurityException | IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * Remembers one strict blob file for reference and age passes.
     *
     * @param file blob path
     * @param name strict blob name
     * @param state mutable scan state
     */
    private static void scanBlob(@NotNull final Path file,
            @NotNull final String name,
            @NotNull final ScanState state) {
        final BasicFileAttributes attributes = readAttributes(file);
        if (attributes == null) {
            return;
        }
        final Digest digest;
        try {
            digest = Digest.parseHex(name.substring(0, 64));
        } catch (final IllegalArgumentException _) {
            return;
        }
        state.blobs.put(digest, new BlobInfo(
                digest, file, attributes.size(), attributes.lastModifiedTime().toInstant()));
    }

    /**
     * Removes stale blobs that no surviving action references.
     *
     * @param now current instant
     * @param cutoff stale age
     * @param state mutable scan state
     */
    private static void removeStaleUnreferencedBlobs(@NotNull final Instant now,
            @NotNull final Duration cutoff,
            @NotNull final ScanState state) {
        final List<Digest> remove = new ArrayList<>();
        for (final BlobInfo blob : state.blobs.values()) {
            if (!state.references.containsKey(blob.digest())
                    && isStillStale(blob.path(), now, cutoff)
                    && delete(blob.path())) {
                state.blobsRemoved++;
                remove.add(blob.digest());
            }
        }
        for (final Digest digest : remove) {
            state.blobs.remove(digest);
        }
    }

    /**
     * Evicts oldest live entries until retained live-entry bytes fit a positive cap or no removable entry remains.
     *
     * <p>Fresh unreferenced blobs and files that cannot be removed are excluded because evicting valid entries cannot
     * bring them within the cap.
     *
     * @param maxBytes positive byte cap
     * @param now trim instant for stale-blob protection
     * @param cutoff stale age cutoff for blob protection
     * @param state mutable scan state
     */
    private static void enforceSize(final long maxBytes,
            @NotNull final Instant now,
            @NotNull final Duration cutoff,
            @NotNull final ScanState state) {
        long total = 0L;
        for (final LiveEntry entry : state.liveEntries) {
            total = saturatingAdd(total, entry.size());
        }
        for (final BlobInfo blob : state.blobs.values()) {
            if (state.references.containsKey(blob.digest())) {
                total = saturatingAdd(total, blob.size());
            }
        }
        final List<LiveEntry> oldest = new ArrayList<>(state.liveEntries);
        oldest.sort(Comparator.comparing(LiveEntry::mtime).thenComparing(LiveEntry::name));
        for (final LiveEntry entry : oldest) {
            if (total <= maxBytes) {
                break;
            }
            if (!matchesScannedMtime(entry.path(), entry.mtime()) || !delete(entry.path())) {
                continue;
            }
            state.entriesRemoved++;
            total = subtractFloorZero(total, entry.size());
            for (final Digest digest : entry.digests()) {
                final Integer count = state.references.get(digest);
                if (count == null) {
                    continue;
                }
                if (count > 1) {
                    state.references.put(digest, count - 1);
                    continue;
                }
                state.references.remove(digest);
                final BlobInfo blob = state.blobs.remove(digest);
                if (blob != null) {
                    total = subtractFloorZero(total, blob.size());
                    if (isStillStale(blob.path(), now, cutoff)
                            || matchesScannedMtime(blob.path(), blob.mtime())) {
                        if (delete(blob.path())) {
                            state.blobsRemoved++;
                        } else {
                            state.blobs.put(digest, blob);
                        }
                    } else {
                        state.blobs.put(digest, blob);
                    }
                }
            }
        }
    }

    /**
     * Reads no-follow file attributes while containing per-file failures.
     *
     * @param file file to inspect
     * @return attributes, or {@code null} when unavailable
     */
    @Nullable
    private static BasicFileAttributes readAttributes(@NotNull final Path file) {
        try {
            return Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (final IOException | SecurityException _) {
            return null;
        }
    }

    /**
     * Rechecks whether an unreferenced blob remains stale immediately before deletion.
     *
     * <p>A concurrent put can reuse a blob discovered in the first pass and refresh its modification time before
     * publishing an action entry. The fresh mtime protects that publication window.
     *
     * @param file blob path
     * @param now trim instant
     * @param cutoff stale age cutoff
     * @return whether the current regular file remains stale
     */
    private static boolean isStillStale(@NotNull final Path file,
            @NotNull final Instant now,
            @NotNull final Duration cutoff) {
        final BasicFileAttributes attributes = readAttributes(file);
        return attributes != null && attributes.isRegularFile()
                && isStale(attributes.lastModifiedTime().toInstant(), now, cutoff);
    }

    /**
     * Rechecks that an action or initially fresh blob still has the modification time observed during the first pass.
     *
     * <p>Size enforcement may evict entries that were fresh when scanned, but it must not delete a file a concurrent
     * put has refreshed or replaced since that scan.
     *
     * @param file cache-owned path
     * @param scannedMtime modification time observed during the first pass
     * @return whether the current regular file still has the scanned modification time
     */
    private static boolean matchesScannedMtime(@NotNull final Path file, @NotNull final Instant scannedMtime) {
        final BasicFileAttributes attributes = readAttributes(file);
        return attributes != null && attributes.isRegularFile()
                && attributes.lastModifiedTime().toInstant().equals(scannedMtime);
    }

    /**
     * Deletes one cache-owned path without propagating file-system failures.
     *
     * @param file owned path
     * @return whether an existing path was deleted
     */
    private static boolean delete(@NotNull final Path file) {
        try {
            return Files.deleteIfExists(file);
        } catch (final IOException | SecurityException _) {
            return false;
        }
    }

    /**
     * Tests a strict age cutoff without subtracting a potentially enormous duration from an instant.
     *
     * @param mtime file modification instant
     * @param now current instant
     * @param limit non-negative age limit
     * @return whether age is strictly greater than the limit
     */
    private static boolean isStale(@NotNull final Instant mtime,
            @NotNull final Instant now,
            @NotNull final Duration limit) {
        return Duration.between(mtime, now).compareTo(limit) > 0;
    }

    /**
     * Adds two non-negative durations and saturates when {@link Duration} cannot represent the sum.
     *
     * @param first first duration
     * @param second second duration
     * @return exact sum, or {@code Long.MAX_VALUE} seconds on overflow
     */
    @NotNull
    private static Duration saturatingPlus(@NotNull final Duration first,
            @NotNull final Duration second) {
        try {
            return first.plus(second);
        } catch (final ArithmeticException _) {
            return Duration.ofSeconds(Long.MAX_VALUE);
        }
    }

    /**
     * Adds non-negative file sizes and saturates at {@link Long#MAX_VALUE}.
     *
     * @param first accumulated bytes
     * @param second next file bytes
     * @return saturated sum
     */
    private static long saturatingAdd(final long first, final long second) {
        if (second > Long.MAX_VALUE - first) {
            return Long.MAX_VALUE;
        }
        return first + second;
    }

    /**
     * Subtracts one non-negative file size without crossing below zero.
     *
     * @param total accumulated bytes
     * @param amount removed file bytes
     * @return non-negative remainder
     */
    private static long subtractFloorZero(final long total, final long amount) {
        return amount >= total ? 0L : total - amount;
    }

    /**
     * Reports whether a trim ran and how many owned files it removed.
     *
     * @param performed whether the stamp was published and the walk ran
     * @param entriesRemoved removed action entries
     * @param blobsRemoved removed content blobs, including result manifests
     * @param temporariesRemoved removed abandoned temporary files
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TrimReport(boolean performed, int entriesRemoved, int blobsRemoved, int temporariesRemoved) {
    }

    /**
     * Holds one validated action file and the physical blob digests it references.
     *
     * @param path action file
     * @param name action file name used for deterministic tie-breaking
     * @param mtime action modification instant
     * @param size action file byte size
     * @param digests immutable physical digest set including the result manifest
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LiveEntry(@NotNull Path path,
            @NotNull String name,
            @NotNull Instant mtime,
            long size,
            @NotNull SortedSet<Digest> digests) {
    }

    /**
     * Holds one strict blob file found during the first pass.
     *
     * @param digest digest encoded by the file name
     * @param path blob file
     * @param size physical byte size
     * @param mtime modification instant
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BlobInfo(@NotNull Digest digest, @NotNull Path path, long size, @NotNull Instant mtime) {
    }

    /**
     * Accumulates one trim walk without mutable local-variable reassignment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScanState {

        /**
         * Valid live action entries.
         */
        @NotNull
        private final List<LiveEntry> liveEntries = new ArrayList<>();

        /**
         * Strict blobs in digest order.
         */
        @NotNull
        private final SortedMap<Digest, BlobInfo> blobs = new TreeMap<>();

        /**
         * Number of live actions referencing each physical digest.
         */
        @NotNull
        private final Map<Digest, Integer> references = new HashMap<>();

        /**
         * Successfully removed action entries.
         */
        private int entriesRemoved;

        /**
         * Successfully removed blob files.
         */
        private int blobsRemoved;

        /**
         * Successfully removed temporary files.
         */
        private int temporariesRemoved;

        /**
         * Creates empty scan state.
         */
        private ScanState() {
        }
    }
}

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

import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic due checks, age trimming, reference retention, size eviction, and trim locking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheTrimmerTest {

    /**
     * Seconds a child JVM gets for startup or ordinary exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    /**
     * Seconds an in-process coordination or forced-child shutdown wait may take.
     */
    private static final long COORDINATION_SECONDS = 10L;

    /**
     * Fixed test clock instant with a stable epoch-second representation.
     */
    @NotNull
    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    @Test
    @DisplayName("trim stamps enforce the interval and bounded future skew")
    void checksTrimDueStamp(@NotNull @TempDir final Path root) throws IOException {
        Files.createDirectory(root.resolve(CacheFormat.VERSION_DIRECTORY));
        final Path marker = Files.writeString(root.resolve("other.txt"), "keep", StandardCharsets.UTF_8);
        final CachePolicy policy = CachePolicy.defaults();
        final Path stamp = root.resolve(CacheFormat.TRIM_FILE);

        writeStamp(stamp, NOW.minus(Duration.ofHours(1)).getEpochSecond());
        final CacheTrimmer.TrimReport recent = trim(root, policy);
        assertAll(
                () -> assertThat(recent).isEqualTo(new CacheTrimmer.TrimReport(false, 0, 0, 0)),
                () -> assertThat(marker).exists());

        Files.delete(stamp);
        final CacheTrimmer.TrimReport absent = trim(root, policy);
        assertAll(
                () -> assertThat(absent).isEqualTo(new CacheTrimmer.TrimReport(true, 0, 0, 0)),
                () -> assertThat(Files.readString(stamp, StandardCharsets.US_ASCII))
                        .isEqualTo(NOW.getEpochSecond() + "\n"));

        Files.writeString(stamp, "abc", StandardCharsets.US_ASCII);
        assertThat(trim(root, policy).performed()).isTrue();

        writeStamp(stamp, NOW.plus(Duration.ofHours(2)).getEpochSecond());
        assertThat(trim(root, policy).performed()).isTrue();

        writeStamp(stamp, NOW.plus(Duration.ofMinutes(30)).getEpochSecond());
        assertThat(trim(root, policy).performed()).isFalse();
    }

    @Test
    @DisplayName("a symbolic-link trim stamp is due when symbolic links are available")
    void treatsSymbolicLinkTrimStampsAsDue(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final Path target = Files.writeString(root.resolve("linked-stamp"),
                NOW.getEpochSecond() + "\n", StandardCharsets.US_ASCII);
        final Path stamp = root.resolve(CacheFormat.TRIM_FILE);
        try {
            Files.createSymbolicLink(stamp, target);
        } catch (final IOException | UnsupportedOperationException | SecurityException failure) {
            Assumptions.assumeTrue(
                    false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
            return;
        }

        final CacheTrimmer.TrimReport report = trim(root, CachePolicy.defaults());

        assertAll(
                () -> assertThat(report.performed()).isTrue(),
                () -> assertThat(Files.isRegularFile(stamp)).isTrue(),
                () -> assertThat(Files.isSymbolicLink(stamp)).isFalse());
    }

    @Test
    @DisplayName("the unused cutoff is strict and includes the delayed-touch interval")
    void appliesStrictCombinedCutoff(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final EntryFiles exact = writeEmptyEntry(root, actionKey("exact"), NOW.minus(Duration.ofHours(121)));
        final EntryFiles older = writeEmptyEntry(
                root, actionKey("older"), NOW.minus(Duration.ofHours(121)).minusNanos(1));
        final CacheTrimmer.TrimReport report = trim(root, CachePolicy.defaults());
        assertAll(
                () -> assertThat(report).isEqualTo(new CacheTrimmer.TrimReport(true, 1, 0, 0)),
                () -> assertThat(exact.action()).exists(),
                () -> assertThat(older.action()).doesNotExist());
    }

    @Test
    @DisplayName("referenced old blobs survive while only stale unreferenced blobs are removed")
    void retainsReferencedAndFreshBlobs(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final EntryFiles entry = writeEmptyEntry(root, actionKey("live"), NOW);
        Files.setLastModifiedTime(entry.manifest(), FileTime.from(NOW.minus(Duration.ofDays(30))));
        Files.setLastModifiedTime(CacheFormat.blobFile(root, emptyDigest()),
                FileTime.from(NOW.minus(Duration.ofDays(30))));
        final Path oldUnreferenced = writeRawBlob(root, abcDigest(), new byte[]{1});
        Files.setLastModifiedTime(oldUnreferenced, FileTime.from(NOW.minus(Duration.ofDays(30))));
        final Path freshUnreferenced = writeRawBlob(root, onesDigest(), new byte[]{2});
        Files.setLastModifiedTime(freshUnreferenced, FileTime.from(NOW.minus(Duration.ofMinutes(1))));

        final CacheTrimmer.TrimReport report = trim(root, CachePolicy.defaults());
        assertAll(
                () -> assertThat(report).isEqualTo(new CacheTrimmer.TrimReport(true, 0, 1, 0)),
                () -> assertThat(entry.manifest()).exists(),
                () -> assertThat(CacheFormat.blobFile(root, emptyDigest())).exists(),
                () -> assertThat(oldUnreferenced).doesNotExist(),
                () -> assertThat(freshUnreferenced).exists());
    }

    @Test
    @DisplayName("only strict temporary names older than the grace period are removed")
    void removesOnlyOwnedStaleTemporaries(@NotNull @TempDir final Path root) throws IOException {
        final Path fanOut = prepareRoot(root).resolve("00");
        Files.createDirectory(fanOut);
        final Path oldRoot = Files.write(root.resolve(".aether-nodes-0123456789abcdef.tmp"), new byte[]{1});
        final Path oldFanOut = Files.write(fanOut.resolve(".aether-nodes-fedcba9876543210.tmp"), new byte[]{1});
        final Path fresh = Files.write(fanOut.resolve(".aether-nodes-1111111111111111.tmp"), new byte[]{1});
        final Path malformed = Files.write(fanOut.resolve(".aether-nodes-xyz.tmp"), new byte[]{1});
        final Path notes = Files.writeString(fanOut.resolve("notes.txt"), "keep", StandardCharsets.UTF_8);
        final Path rootOther = Files.writeString(root.resolve("other.txt"), "keep", StandardCharsets.UTF_8);
        final Path v2 = root.resolve("v2").resolve("00");
        Files.createDirectories(v2);
        final Path v2Action = Files.write(v2.resolve("0".repeat(64) + "-a"), new byte[0]);
        Files.setLastModifiedTime(oldRoot, FileTime.from(NOW.minus(Duration.ofHours(2))));
        Files.setLastModifiedTime(oldFanOut, FileTime.from(NOW.minus(Duration.ofHours(2))));
        Files.setLastModifiedTime(fresh, FileTime.from(NOW.minus(Duration.ofMinutes(10))));

        final CacheTrimmer.TrimReport report = trim(root, CachePolicy.defaults());
        assertAll(
                () -> assertThat(report).isEqualTo(new CacheTrimmer.TrimReport(true, 0, 0, 2)),
                () -> assertThat(oldRoot).doesNotExist(),
                () -> assertThat(oldFanOut).doesNotExist(),
                () -> assertThat(fresh).exists(),
                () -> assertThat(malformed).exists(),
                () -> assertThat(notes).exists(),
                () -> assertThat(rootOther).exists(),
                () -> assertThat(v2Action).exists());
    }

    @Test
    @DisplayName("an action whose result manifest is missing is removed even when fresh")
    void removesFreshEntryWithMissingManifest(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final EntryFiles entry = writeEmptyEntry(root, actionKey("broken"), NOW);
        Files.delete(entry.manifest());
        final CacheTrimmer.TrimReport report = trim(root, CachePolicy.defaults());
        assertAll(
                () -> assertThat(report.entriesRemoved()).isEqualTo(1),
                () -> assertThat(entry.action()).doesNotExist());
    }

    @Test
    @DisplayName("a symbolic-link action entry is removed when symbolic links are available")
    void removesSymbolicLinkActionEntries(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final EntryFiles entry = writeEmptyEntry(root, actionKey("symbolic-link-action"), NOW);
        final Path target = root.resolve("linked-action");
        Files.move(entry.action(), target);
        try {
            Files.createSymbolicLink(entry.action(), target);
        } catch (final IOException | UnsupportedOperationException | SecurityException failure) {
            Assumptions.assumeTrue(
                    false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
            return;
        }

        final CacheTrimmer.TrimReport report = trim(root, CachePolicy.defaults());

        assertAll(
                () -> assertThat(report.entriesRemoved()).isEqualTo(1),
                () -> assertThat(entry.action()).doesNotExist());
    }

    @Test
    @DisplayName("size trimming preserves live entries when fresh unreferenced blobs exceed the cap")
    void preservesLiveEntriesWhenFreshUnreferencedBlobsExceedTheCap(@NotNull @TempDir final Path root)
            throws IOException {
        prepareRoot(root);
        final EntryFiles entry = writeEmptyEntry(root, actionKey("live-with-fresh-orphan"), NOW);
        final byte[] orphanBytes = filled(100, (byte) 'o');
        final Path orphan = writeRawBlob(root, Digest.of(orphanBytes), orphanBytes);
        Files.setLastModifiedTime(orphan, FileTime.from(NOW));
        final long liveBytes = Files.size(entry.action()) + Files.size(entry.manifest());
        final CachePolicy policy = CachePolicy.defaults().withMaxBytes(liveBytes);

        final CacheTrimmer.TrimReport report = trim(root, policy);

        assertAll(
                () -> assertThat(report.entriesRemoved()).isZero(),
                () -> assertThat(entry.action()).exists(),
                () -> assertThat(entry.manifest()).exists(),
                () -> assertThat(orphan).exists());
    }

    @Test
    @DisplayName("size trimming evicts oldest entries and retains a blob shared by surviving entries")
    void enforcesMaximumBytesWithSharedBlobs(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final byte[] aBytes = filled(100, (byte) 'a');
        final byte[] bBytes = filled(100, (byte) 'b');
        final byte[] cBytes = filled(100, (byte) 'c');
        final byte[] sharedBytes = filled(50, (byte) 's');
        final EntryFiles a = writeOutputEntry(
                root, actionKey("a"), "a.bin", aBytes, null, null, NOW.minus(Duration.ofHours(3)));
        final EntryFiles b = writeOutputEntry(
                root, actionKey("b"), "b.bin", bBytes, "shared.bin", sharedBytes,
                NOW.minus(Duration.ofHours(2)));
        final EntryFiles c = writeOutputEntry(
                root, actionKey("c"), "c.bin", cBytes, "shared.bin", sharedBytes,
                NOW.minus(Duration.ofHours(1)));
        final long total = ownedBytes(root);
        final long removeA = Files.size(a.action()) + Files.size(a.manifest()) + aBytes.length;
        final CachePolicy firstPolicy = CachePolicy.defaults().withMaxBytes(total - removeA);
        final CacheTrimmer.TrimReport first = trim(root, firstPolicy);
        final Path shared = CacheFormat.blobFile(root, Digest.of(sharedBytes));
        assertAll(
                () -> assertThat(first.entriesRemoved()).isEqualTo(1),
                () -> assertThat(a.action()).doesNotExist(),
                () -> assertThat(b.action()).exists(),
                () -> assertThat(c.action()).exists(),
                () -> assertThat(shared).exists());

        final long secondTotal = ownedBytes(root);
        final long removeB = Files.size(b.action()) + Files.size(b.manifest()) + bBytes.length;
        final CachePolicy secondPolicy = CachePolicy.defaults()
                .withTrimInterval(Duration.ZERO)
                .withMaxBytes(secondTotal - removeB);
        final CacheTrimmer.TrimReport second = trim(root, secondPolicy);
        assertAll(
                () -> assertThat(second.entriesRemoved()).isEqualTo(1),
                () -> assertThat(b.action()).doesNotExist(),
                () -> assertThat(c.action()).exists(),
                () -> assertThat(shared).exists());
    }

    @Test
    @DisplayName("size trimming breaks equal modification-time ties by action file name")
    void breaksEqualModificationTimeTiesByActionFileName(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final byte[] aBytes = filled(100, (byte) 'a');
        final byte[] bBytes = filled(100, (byte) 'b');
        final EntryFiles a = writeOutputEntry(root, actionKey("a"), "a.bin", aBytes, null, null, NOW);
        final EntryFiles b = writeOutputEntry(root, actionKey("b"), "b.bin", bBytes, null, null, NOW);
        final long total = ownedBytes(root);
        final long removeB = Files.size(b.action()) + Files.size(b.manifest()) + bBytes.length;
        final CachePolicy policy = CachePolicy.defaults().withMaxBytes(total - removeB);

        final CacheTrimmer.TrimReport report = trim(root, policy);

        assertAll(
                () -> assertThat(report.entriesRemoved()).isEqualTo(1),
                () -> assertThat(a.action()).exists(),
                () -> assertThat(b.action()).doesNotExist());
    }

    @Test
    @DisplayName("a child process holding the trim lock makes the attempt skip without changing the stamp")
    void skipsWhenLockIsBusy(@NotNull @TempDir final Path root) throws Exception {
        prepareRoot(root);
        final Path stamp = root.resolve(CacheFormat.TRIM_FILE);
        try (ChildHolder holder = ChildHolder.start(root.resolve(CacheFormat.LOCK_FILE))) {
            final CacheTrimmer.TrimReport busy = trim(root, CachePolicy.defaults());
            assertAll(
                    () -> assertThat(busy).isEqualTo(new CacheTrimmer.TrimReport(false, 0, 0, 0)),
                    () -> assertThat(stamp).doesNotExist());
        }
        assertThat(trim(root, CachePolicy.defaults()).performed()).isTrue();
    }

    @Test
    @DisplayName("concurrent trim attempts on one root perform at most once")
    void serializesConcurrentAttempts(@NotNull @TempDir final Path root) throws Exception {
        prepareRoot(root);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<CacheTrimmer.TrimReport> first = new AtomicReference<>();
        final AtomicReference<CacheTrimmer.TrimReport> second = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread firstThread = trimThread(root, start, first, failure, "trim-first");
        final Thread secondThread = trimThread(root, start, second, failure, "trim-second");
        firstThread.start();
        secondThread.start();
        start.countDown();
        firstThread.join(60_000L);
        secondThread.join(60_000L);
        assertAll(
                () -> assertThat(firstThread.isAlive()).isFalse(),
                () -> assertThat(secondThread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(List.of(first.get(), second.get()))
                        .extracting(CacheTrimmer.TrimReport::performed)
                        .containsExactlyInAnyOrder(true, false));
    }

    @Test
    @DisplayName("enormous unused and touch limits saturate without removing entries")
    void saturatesCombinedAgeLimit(@NotNull @TempDir final Path root) throws IOException {
        prepareRoot(root);
        final EntryFiles entry = writeEmptyEntry(root, actionKey("ancient"), Instant.parse("1960-01-01T00:00:00Z"));
        final CachePolicy policy = CachePolicy.defaults()
                .withUnusedLimit(Duration.ofSeconds(Long.MAX_VALUE))
                .withTouchInterval(Duration.ofSeconds(Long.MAX_VALUE));
        final CacheTrimmer.TrimReport report = trim(root, policy);
        assertAll(
                () -> assertThat(report.entriesRemoved()).isZero(),
                () -> assertThat(entry.action()).exists());
    }

    /**
     * Runs one trim against the fixed clock and shared registry.
     *
     * @param root cache root
     * @param policy trim policy
     * @return trim report
     */
    @NotNull
    private static CacheTrimmer.TrimReport trim(@NotNull final Path root, @NotNull final CachePolicy policy) {
        return CacheTrimmer.trimIfDue(root, policy, InstantSource.fixed(NOW), FileLockRegistry.shared());
    }

    /**
     * Creates the version directory and returns it.
     *
     * @param root cache root supplied by the test
     * @return version directory
     * @throws IOException if the directory cannot be created
     */
    @NotNull
    private static Path prepareRoot(@NotNull final Path root) throws IOException {
        return Files.createDirectories(root.resolve(CacheFormat.VERSION_DIRECTORY));
    }

    /**
     * Writes an epoch-second trim stamp.
     *
     * @param stamp stamp path
     * @param seconds epoch seconds
     * @throws IOException if the stamp cannot be written
     */
    private static void writeStamp(@NotNull final Path stamp, final long seconds) throws IOException {
        Files.writeString(stamp, seconds + "\n", StandardCharsets.US_ASCII);
    }

    /**
     * Builds a stable action key from short UTF-8 text.
     *
     * @param text action discriminator
     * @return content-derived action key
     */
    @NotNull
    private static ActionKey actionKey(@NotNull final String text) {
        return new ActionKey(Digest.of(text.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Writes a valid entry that references only empty diagnostics.
     *
     * @param root cache root
     * @param key action key
     * @param mtime action modification time
     * @return written action and manifest paths
     * @throws IOException if files cannot be written
     */
    @NotNull
    private static EntryFiles writeEmptyEntry(@NotNull final Path root,
            @NotNull final ActionKey key,
            @NotNull final Instant mtime) throws IOException {
        final byte[] empty = new byte[0];
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(Digest.of(empty)).build();
        return writeEntry(root, key, entry, Map.of(Digest.of(empty), empty), mtime);
    }

    /**
     * Writes an entry with one private output and an optional shared output.
     *
     * @param root cache root
     * @param key action key
     * @param privatePath private output path
     * @param privateBytes private output bytes
     * @param sharedPath optional shared output path
     * @param sharedBytes optional shared output bytes
     * @param mtime action modification time
     * @return written action and manifest paths
     * @throws IOException if files cannot be written
     */
    @NotNull
    private static EntryFiles writeOutputEntry(@NotNull final Path root,
            @NotNull final ActionKey key,
            @NotNull final String privatePath,
            @NotNull final byte @NotNull [] privateBytes,
            @org.jetbrains.annotations.Nullable final String sharedPath,
            @org.jetbrains.annotations.Nullable final byte[] sharedBytes,
            @NotNull final Instant mtime) throws IOException {
        final byte[] empty = new byte[0];
        final Digest privateDigest = Digest.of(privateBytes);
        final CacheEntry.Builder builder = CacheEntry.builder()
                .output(OutputPath.of(privatePath), privateDigest)
                .diagnosticsDigest(Digest.of(empty));
        final Map<Digest, byte[]> blobs = new TreeMap<>();
        blobs.put(privateDigest, privateBytes);
        blobs.put(Digest.of(empty), empty);
        if (sharedPath != null && sharedBytes != null) {
            final Digest sharedDigest = Digest.of(sharedBytes);
            builder.output(OutputPath.of(sharedPath), sharedDigest);
            blobs.put(sharedDigest, sharedBytes);
        }
        return writeEntry(root, key, builder.build(), blobs, mtime);
    }

    /**
     * Writes all blobs, a deterministic manifest, and its action line.
     *
     * @param root cache root
     * @param key action key
     * @param entry entry metadata
     * @param blobs exact referenced blob map
     * @param mtime action modification time
     * @return written action and manifest paths
     * @throws IOException if files cannot be written
     */
    @NotNull
    private static EntryFiles writeEntry(@NotNull final Path root,
            @NotNull final ActionKey key,
            @NotNull final CacheEntry entry,
            @NotNull final Map<Digest, byte[]> blobs,
            @NotNull final Instant mtime) throws IOException {
        final SortedMap<Digest, Long> sizes = new TreeMap<>();
        for (final Map.Entry<Digest, byte[]> blob : blobs.entrySet()) {
            sizes.put(blob.getKey(), (long) blob.getValue().length);
            writeRawBlob(root, blob.getKey(), blob.getValue());
        }
        final byte[] manifestBytes = CacheFormat.manifestBytes(entry, sizes);
        final Digest manifestDigest = Digest.of(manifestBytes);
        final Path manifest = writeRawBlob(root, manifestDigest, manifestBytes);
        final Path action = CacheFormat.actionFile(root, key);
        Files.createDirectories(action.getParent());
        Files.write(action, CacheFormat.actionLine(key, manifestDigest, manifestBytes.length, 0L));
        Files.setLastModifiedTime(action, FileTime.from(mtime));
        return new EntryFiles(action, manifest);
    }

    /**
     * Writes bytes at the strict blob path.
     *
     * @param root cache root
     * @param digest path digest
     * @param bytes file bytes
     * @return written path
     * @throws IOException if the blob cannot be written
     */
    @NotNull
    private static Path writeRawBlob(@NotNull final Path root,
            @NotNull final Digest digest,
            @NotNull final byte @NotNull [] bytes) throws IOException {
        final Path file = CacheFormat.blobFile(root, digest);
        Files.createDirectories(file.getParent());
        return Files.write(file, bytes);
    }

    /**
     * Returns an array filled with one byte.
     *
     * @param length array length
     * @param value repeated byte
     * @return new array
     */
    private static byte @NotNull [] filled(final int length, final byte value) {
        final byte[] bytes = new byte[length];
        java.util.Arrays.fill(bytes, value);
        return bytes;
    }

    /**
     * Totals strict cache-owned files below the version directory.
     *
     * @param root cache root
     * @return byte total of action, blob, and temporary files
     * @throws IOException if the test fixture cannot be listed
     */
    private static long ownedBytes(@NotNull final Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root.resolve(CacheFormat.VERSION_DIRECTORY))) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> CacheFormat.classify(path.getFileName().toString()) != CacheFormat.Kind.OTHER)
                    .mapToLong(path -> {
                        try {
                            return Files.size(path);
                        } catch (final IOException failure) {
                            throw new java.io.UncheckedIOException(failure);
                        }
                    })
                    .sum();
        }
    }

    /**
     * Starts one bounded trim thread.
     *
     * @param root cache root
     * @param start shared start latch
     * @param result report destination
     * @param failure failure destination
     * @param name thread name
     * @return unstarted thread
     */
    @NotNull
    private static Thread trimThread(@NotNull final Path root,
            @NotNull final CountDownLatch start,
            @NotNull final AtomicReference<CacheTrimmer.TrimReport> result,
            @NotNull final AtomicReference<Throwable> failure,
            @NotNull final String name) {
        return new Thread(() -> {
            try {
                assertThat(start.await(COORDINATION_SECONDS, TimeUnit.SECONDS)).as("trim start latch opens").isTrue();
                result.set(trim(root, CachePolicy.defaults()));
            } catch (final Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        }, name);
    }

    /**
     * Returns the standard SHA-256 digest of empty bytes.
     *
     * @return fixed empty digest
     */
    @NotNull
    private static Digest emptyDigest() {
        return Digest.parseHex("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    /**
     * Returns the standard SHA-256 digest of {@code abc}.
     *
     * @return fixed {@code abc} digest
     */
    @NotNull
    private static Digest abcDigest() {
        return Digest.parseHex("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    /**
     * Returns a fixed distinct digest.
     *
     * @return all-one digest
     */
    @NotNull
    private static Digest onesDigest() {
        return Digest.parseHex("1111111111111111111111111111111111111111111111111111111111111111");
    }

    /**
     * Names files written for one action fixture.
     *
     * @param action action-entry path
     * @param manifest result-manifest blob path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EntryFiles(@NotNull Path action, @NotNull Path manifest) {
    }

    /**
     * Owns a child JVM that keeps one file lock until closed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ChildHolder implements AutoCloseable {

        /**
         * Child process.
         */
        @NotNull
        private final Process process;

        /**
         * Protocol input writer used to release the child.
         */
        @NotNull
        private final BufferedWriter input;

        /**
         * Bounded output drainer.
         */
        @NotNull
        private final Thread reader;

        /**
         * Creates an owned holder after the child has reported its lock.
         */
        private ChildHolder(@NotNull final Process process,
                @NotNull final BufferedWriter input,
                @NotNull final Thread reader) {
            this.process = process;
            this.input = input;
            this.reader = reader;
        }

        /**
         * Starts a child and waits within the child-JVM bound for its first protocol line.
         *
         * @param lockFile lock file
         * @return running lock holder
         * @throws Exception if launch or the bounded handshake fails
         */
        @NotNull
        private static ChildHolder start(@NotNull final Path lockFile) throws Exception {
            final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
            final ProcessBuilder builder = new ProcessBuilder(
                    java.toString(),
                    "-cp",
                    System.getProperty("java.class.path"),
                    LockHolderMain.class.getName(),
                    lockFile.toString(),
                    "hold");
            builder.redirectErrorStream(true);
            builder.environment().put("LC_ALL", "C.UTF-8");
            final Process process = builder.start();
            final BufferedWriter input = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            final CountDownLatch ready = new CountDownLatch(1);
            final AtomicReference<String> line = new AtomicReference<>();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final Thread reader = new Thread(() -> {
                try (BufferedReader output = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    line.set(output.readLine());
                } catch (final Throwable thrown) {
                    failure.set(thrown);
                } finally {
                    ready.countDown();
                }
            }, "cache-lock-child-output");
            reader.setDaemon(true);
            reader.start();
            final boolean signalled = ready.await(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            if (!signalled || failure.get() != null || !Objects.equals(line.get(), "locked")) {
                process.destroyForcibly();
                assertThat(process.waitFor(COORDINATION_SECONDS, TimeUnit.SECONDS)).isTrue();
                reader.join(60_000L);
                throw new AssertionError("child lock holder did not report locked: " + line.get(), failure.get());
            }
            return new ChildHolder(process, input, reader);
        }

        /**
         * Releases the child and waits with bounded process and drainer deadlines.
         *
         * @throws Exception if protocol I/O or a bounded wait fails
         */
        @Override
        public void close() throws Exception {
            try {
                this.input.write("release\n");
                this.input.flush();
                assertThat(this.process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS))
                        .as("child lock holder exits within %s seconds", CHILD_JVM_SECONDS)
                        .isTrue();
                assertThat(this.process.exitValue()).isZero();
            } finally {
                this.input.close();
                if (this.process.isAlive()) {
                    this.process.destroyForcibly();
                    assertThat(this.process.waitFor(COORDINATION_SECONDS, TimeUnit.SECONDS))
                            .as("forced child lock holder exits within %s seconds", COORDINATION_SECONDS).isTrue();
                }
                this.reader.join(60_000L);
                assertThat(this.reader.isAlive()).isFalse();
            }
        }
    }
}

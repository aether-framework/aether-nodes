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
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies disk-cache publication, validation, repair, lifecycle, and deterministic time behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiskBuildCacheTest {

    /**
     * Fixed clock instant used by disk-state tests.
     */
    @NotNull
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    /**
     * Exact marker file content.
     */
    @NotNull
    private static final String README = "This directory is an Aether Nodes build cache.\n"
            + "Every file in it can be recreated; the directory is safe to delete when no build runs.\n";

    @Test
    @DisplayName("an entry round trips through the documented directory layout")
    void roundTripsAnEntryThroughTheDirectory(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("round-trip");
        final CacheWrite write = write("result");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            cache.put(key, write);
            final CacheFormat.ActionLine action = readAction(root, key);
            assertAll(
                    () -> assertThat(cache.get(key)).isEqualTo(new BuildCache.Hit(write.entry())),
                    () -> assertThat(cache.blob(write.entry().diagnosticsDigest()))
                            .isEqualTo("result".getBytes(StandardCharsets.UTF_8)),
                    () -> assertThat(Files.readString(root.resolve("README"), StandardCharsets.UTF_8))
                            .isEqualTo(README),
                    () -> assertThat(Files.isRegularFile(CacheFormat.actionFile(root, key))).isTrue(),
                    () -> assertThat(Files.isRegularFile(CacheFormat.blobFile(root, action.manifest()))).isTrue(),
                    () -> assertThat(Files.isRegularFile(
                            CacheFormat.blobFile(root, write.entry().diagnosticsDigest()))).isTrue());
        }
    }

    @Test
    @DisplayName("an absent action key misses with no-entry")
    void missesWithNoEntry(@NotNull @TempDir final Path root) throws Exception {
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            assertThat(cache.get(key("absent")))
                    .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry()));
        }
    }

    @Test
    @DisplayName("strictly malformed and oversized action entries are corruption misses")
    void rejectsMalformedActionEntries(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("malformed-action");
        final String valid = new String(CacheFormat.actionLine(
                key, Digest.of(new byte[0]), 0L, 1L), StandardCharsets.US_ASCII);
        final byte[] prefix = Arrays.copyOf(valid.getBytes(StandardCharsets.US_ASCII), 100);
        final byte[] oversized = new byte[257];
        Arrays.fill(oversized, (byte) 'x');
        final List<byte[]> malformed = List.of(
                new byte[0],
                prefix,
                valid.replace("\n", "\r\n").getBytes(StandardCharsets.US_ASCII),
                valid.substring(0, valid.length() - 1).getBytes(StandardCharsets.US_ASCII),
                valid.replace("v1 ", "v1  ").getBytes(StandardCharsets.US_ASCII),
                valid.replace(key.digest().toHex(), key.digest().toHex().toUpperCase(java.util.Locale.ROOT))
                        .getBytes(StandardCharsets.US_ASCII),
                valid.replace("v1 ", "v2 ").getBytes(StandardCharsets.US_ASCII),
                oversized);
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            for (final byte[] bytes : malformed) {
                writeActionBytes(root, key, bytes);
                assertCorrupt(cache, key, "malformed action entry");
            }
        }
    }

    @Test
    @DisplayName("an action entry naming another key is a corruption miss")
    void rejectsAnActionEntryForAnotherKey(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey requested = key("requested");
        final ActionKey named = key("named");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            writeActionBytes(root, requested, CacheFormat.actionLine(
                    named, Digest.of(new byte[0]), 0L, 0L));
            assertCorrupt(cache, requested, "action entry names another key");
        }
    }

    @Test
    @DisplayName("a symbolic-link action entry is a corruption miss when symbolic links are available")
    void rejectsSymbolicLinkActionEntries(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("symbolic-link-action");
        final CacheWrite write = write("result");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            cache.put(key, write);
            final Path action = CacheFormat.actionFile(root, key);
            final Path target = root.resolve("linked-action");
            Files.move(action, target);
            try {
                Files.createSymbolicLink(action, target);
            } catch (final IOException | UnsupportedOperationException | SecurityException failure) {
                Assumptions.assumeTrue(
                        false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
                return;
            }
            assertCorrupt(cache, key, "malformed action entry");
        }
    }

    @Test
    @DisplayName("missing, resized, changed, and malformed result manifests are corruption misses")
    void validatesResultManifests(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("manifest-damage");
        final CacheWrite write = write("result");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            cache.put(key, write);
            CacheFormat.ActionLine action = readAction(root, key);
            final Path manifest = CacheFormat.blobFile(root, action.manifest());
            final byte[] validManifest = Files.readAllBytes(manifest);

            Files.delete(manifest);
            assertCorrupt(cache, key, "missing result manifest");

            cache.put(key, write);
            action = readAction(root, key);
            writeAction(root, key, action.manifest(), action.size() + 1L, action.epochNanos());
            assertCorrupt(cache, key, "result manifest has " + validManifest.length
                    + " bytes, expected " + (validManifest.length + 1L));

            cache.put(key, write);
            action = readAction(root, key);
            final byte[] changed = Files.readAllBytes(CacheFormat.blobFile(root, action.manifest()));
            changed[0] ^= 1;
            Files.write(CacheFormat.blobFile(root, action.manifest()), changed);
            assertCorrupt(cache, key, "result manifest does not match its digest");

            final byte[] malformed = ("{\"version\":1,\"outputs\":{},\"artifacts\":{},"
                    + "\"interface\":null,\"exports\":{},\"diagnostics\":\""
                    + Digest.of(new byte[0]).toHex()
                    + "\",\"files\":{},\"environment\":{}}\n").getBytes(StandardCharsets.UTF_8);
            final Digest malformedDigest = Digest.of(malformed);
            writeBlob(root, malformedDigest, malformed);
            writeAction(root, key, malformedDigest, malformed.length, 0L);
            assertCorrupt(cache, key, "malformed result manifest");
        }
    }

    @Test
    @DisplayName("blob existence, size, and optional eager hashing are validated")
    void validatesAndRepairsBlobs(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("blob-damage");
        final CacheWrite write = write("abcdef");
        final Digest digest = write.entry().diagnosticsDigest();
        final Path blob = CacheFormat.blobFile(root, digest);
        try (BuildCache cache = disk(root, CachePolicy.defaults(), NOW)) {
            cache.put(key, write);
            Files.delete(blob);
            assertCorrupt(cache, key, "missing blob " + digest.toHex());

            cache.put(key, write);
            Files.write(blob, "abc".getBytes(StandardCharsets.UTF_8));
            assertCorrupt(cache, key, "blob " + digest.toHex() + " has 3 bytes, expected 6");

            cache.put(key, write);
            Files.write(blob, "xbcdef".getBytes(StandardCharsets.UTF_8));
            assertAll(
                    () -> assertThat(cache.get(key)).isEqualTo(new BuildCache.Hit(write.entry())),
                    () -> assertThat(cache.blob(digest)).isNull(),
                    () -> assertThat(cache.stats()).isEqualTo(new CacheStats(1L, 2L, 3L, 3L)));

            cache.put(key, write);
            assertAll(
                    () -> assertThat(cache.get(key)).isEqualTo(new BuildCache.Hit(write.entry())),
                    () -> assertThat(cache.blob(digest))
                            .isEqualTo("abcdef".getBytes(StandardCharsets.UTF_8)));
        }
        Files.write(blob, "xbcdef".getBytes(StandardCharsets.UTF_8));
        try (BuildCache verifying = disk(root, CachePolicy.defaults().withVerify(true), NOW)) {
            assertCorrupt(verifying, key, "blob " + digest.toHex() + " does not match its digest");
        }
    }

    @Test
    @DisplayName("a valid existing blob is reused and touched while same-size corruption is replaced")
    void reusesAndRepairsExistingBlobs(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("reuse");
        final CacheWrite write = write("abcdef");
        final Path blob = CacheFormat.blobFile(root, write.entry().diagnosticsDigest());
        try (BuildCache cache = disk(root, CachePolicy.defaults(), NOW)) {
            cache.put(key, write);
            final FileTime old = FileTime.from(NOW.minus(Duration.ofDays(2L)));
            Files.setLastModifiedTime(blob, old);
            final Object fileKey = Files.readAttributes(
                    blob, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
            cache.put(key, write);
            assertAll(
                    () -> assertThat(Files.getLastModifiedTime(blob)).isEqualTo(FileTime.from(NOW)),
                    () -> assertThat(Files.readAllBytes(blob))
                            .isEqualTo("abcdef".getBytes(StandardCharsets.UTF_8)),
                    () -> assertThat(Files.readAttributes(
                            blob, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey())
                            .isEqualTo(fileKey));

            Files.write(blob, "xbcdef".getBytes(StandardCharsets.UTF_8));
            cache.put(key, write);
            assertThat(Files.readAllBytes(blob)).isEqualTo("abcdef".getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    @DisplayName("duplicate blobs and unusual metadata survive a disk round trip")
    void roundTripsDeduplicatedAndUnusualMetadata(@NotNull @TempDir final Path root) throws Exception {
        final byte[] empty = new byte[0];
        final Digest digest = Digest.of(empty);
        final CacheEntry entry = CacheEntry.builder()
                .output(OutputPath.of("ä/ö.txt"), digest)
                .output(OutputPath.of("copy.txt"), digest)
                .diagnosticsDigest(digest)
                .recordedFile("\uD800", digest)
                .recordedEnvironment("ABSENT", null)
                .recordedEnvironment("EMPTY", "")
                .recordedEnvironment("SURROGATE", "\uD800")
                .build();
        final CacheWrite write = CacheWrite.of(entry, Map.of(digest, empty));
        final ActionKey key = key("metadata");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            cache.put(key, write);
            final CacheFormat.ActionLine action = readAction(root, key);
            final CacheFormat.ParsedManifest parsed = CacheFormat.parseManifest(
                    Files.readAllBytes(CacheFormat.blobFile(root, action.manifest())));
            assertAll(
                    () -> assertThat(cache.get(key)).isEqualTo(new BuildCache.Hit(entry)),
                    () -> assertThat(parsed).isNotNull(),
                    () -> assertThat(parsed.sizes()).containsOnlyKeys(digest),
                    () -> assertThat(parsed.entry().recordedEnvironment()).containsEntry("ABSENT", null),
                    () -> assertThat(parsed.entry().recordedEnvironment()).containsEntry("EMPTY", ""),
                    () -> assertThat(parsed.entry().recordedEnvironment())
                            .containsEntry("SURROGATE", "\uD800"));
        }
    }

    @Test
    @DisplayName("an occupied fan-out path fails one put without poisoning the cache")
    void remainsUsableAfterPutFailure(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey blocked = key("blocked");
        final ActionKey control = keyWithDifferentFanOut(blocked);
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            Files.write(CacheFormat.fanOutDirectory(root, blocked.digest().toHex()), new byte[] {1});
            assertThatIOException()
                    .isThrownBy(() -> cache.put(blocked, write("value")))
                    .satisfies(failure -> {
                        assertThat(IoReasons.of(failure))
                                .isEqualTo("a file exists where a directory is needed");
                        assertThat(IoReasons.of(failure)).doesNotContain(root.toAbsolutePath().toString());
                    });
            assertThat(cache.get(control)).isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry()));
        }
    }

    @Test
    @DisplayName("opening rejects a regular-file root and preserves an existing marker")
    void initializesTheRootSafely(@NotNull @TempDir final Path parent) throws Exception {
        final Path regularFile = parent.resolve("not-a-directory");
        Files.write(regularFile, new byte[] {1});
        assertThatIOException()
                .isThrownBy(() -> BuildCache.onDisk(regularFile, CachePolicy.defaults()));

        final Path root = parent.resolve("cache");
        Files.createDirectories(root);
        Files.writeString(root.resolve("README"), "owned marker", StandardCharsets.UTF_8);
        try (BuildCache _ = BuildCache.onDisk(root, CachePolicy.defaults())) {
            assertAll(
                    () -> assertThat(Files.readString(root.resolve("README"), StandardCharsets.UTF_8))
                            .isEqualTo("owned marker"),
                    () -> assertThat(Files.isDirectory(root.resolve("v1"))).isTrue());
        }
    }

    @Test
    @DisplayName("read-only existing cache directories open but reject puts on POSIX file systems")
    void handlesReadOnlyDirectories(@NotNull @TempDir final Path root) throws Exception {
        Assumptions.assumeTrue(Files.getFileAttributeView(root, PosixFileAttributeView.class) != null);
        final Path version = root.resolve("v1");
        Files.createDirectories(version);
        Files.writeString(root.resolve("README"), README, StandardCharsets.UTF_8);
        final Set<PosixFilePermission> rootPermissions = Files.getPosixFilePermissions(root);
        final Set<PosixFilePermission> versionPermissions = Files.getPosixFilePermissions(version);
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("r-x------"));
        Files.setPosixFilePermissions(version, PosixFilePermissions.fromString("r-x------"));
        BuildCache cache = null;
        try {
            Assumptions.assumeFalse(Files.isWritable(version),
                    "the POSIX permissions must make the version directory unwritable");
            cache = BuildCache.onDisk(root, CachePolicy.defaults());
            final BuildCache opened = cache;
            assertAll(
                    () -> assertThatIOException()
                            .isThrownBy(() -> opened.put(key("read-only"), write("value"))),
                    () -> assertThat(opened.get(key("absent")))
                            .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry())));
        } finally {
            if (cache != null) {
                cache.close();
            }
            Files.setPosixFilePermissions(root, rootPermissions);
            Files.setPosixFilePermissions(version, versionPermissions);
        }
    }

    @Test
    @DisplayName("close is idempotent and rejects later operations while preserving statistics")
    void obeysCloseRules(@NotNull @TempDir final Path root) throws Exception {
        final BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults());
        cache.put(key("close"), write("value"));
        cache.close();
        cache.close();
        assertAll(
                () -> assertThat(cache.stats()).isEqualTo(new CacheStats(0L, 0L, 1L, 0L)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(key("close")))
                        .withMessage("build cache is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.blob(Digest.of(new byte[0])))
                        .withMessage("build cache is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.put(key("close"), write("value")))
                        .withMessage("build cache is closed"));
    }

    @Test
    @DisplayName("epoch nanoseconds clamp before 1970 and saturate after the long range")
    void saturatesActionTimes(@NotNull @TempDir final Path parent) throws Exception {
        final Path beforeRoot = parent.resolve("before");
        final ActionKey beforeKey = key("before");
        try (BuildCache cache = disk(
                beforeRoot, CachePolicy.defaults(), Instant.parse("1960-01-01T00:00:00Z"))) {
            cache.put(beforeKey, write("before"));
            assertThat(readAction(beforeRoot, beforeKey).epochNanos()).isZero();
        }

        final Path afterRoot = parent.resolve("after");
        final ActionKey afterKey = key("after");
        try (BuildCache cache = disk(
                afterRoot, CachePolicy.defaults(), Instant.parse("2400-01-01T00:00:00Z"))) {
            cache.put(afterKey, write("after"));
            assertThat(readAction(afterRoot, afterKey).epochNanos()).isEqualTo(Long.MAX_VALUE);
        }
    }

    @Test
    @DisplayName("hits refresh old action entries but leave recent entries unchanged")
    void touchesOldActionEntries(@NotNull @TempDir final Path root) throws Exception {
        final CachePolicy policy = CachePolicy.defaults().withTouchInterval(Duration.ofHours(1L));
        final ActionKey key = key("touch");
        try (BuildCache cache = disk(root, policy, NOW)) {
            cache.put(key, write("value"));
            final Path action = CacheFormat.actionFile(root, key);
            Files.setLastModifiedTime(action, FileTime.from(NOW.minus(Duration.ofHours(2L))));
            assertThat(cache.get(key)).isInstanceOf(BuildCache.Hit.class);
            assertThat(Files.getLastModifiedTime(action)).isEqualTo(FileTime.from(NOW));

            final FileTime recent = FileTime.from(NOW.minus(Duration.ofMinutes(30L)));
            Files.setLastModifiedTime(action, recent);
            assertThat(cache.get(key)).isInstanceOf(BuildCache.Hit.class);
            assertThat(Files.getLastModifiedTime(action)).isEqualTo(recent);
        }
    }

    @Test
    @DisplayName("statistics count hits, misses, corruption, and completed puts")
    void countsStatistics(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("stats");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            cache.put(key, write("value"));
            cache.get(key);
            cache.get(key("absent"));
            final ActionKey corrupt = key("corrupt");
            writeActionBytes(root, corrupt, new byte[0]);
            cache.get(corrupt);
            assertThat(cache.stats()).isEqualTo(new CacheStats(1L, 2L, 1L, 1L));
        }
    }

    @Test
    @DisplayName("a later put for one action key replaces its entry")
    void replacesAnEntryForTheSameKey(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("replace");
        final CacheWrite first = write("first");
        final CacheWrite second = write("second");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            cache.put(key, first);
            cache.put(key, second);
            assertAll(
                    () -> assertThat(cache.get(key)).isEqualTo(new BuildCache.Hit(second.entry())),
                    () -> assertThat(cache.blob(second.entry().diagnosticsDigest()))
                            .isEqualTo("second".getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    @DisplayName("lookups turn damaged directory structure into misses instead of exceptions")
    void getNeverThrowsForDamagedDirectories(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key("damaged-directory");
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            Files.write(CacheFormat.fanOutDirectory(root, key.digest().toHex()), new byte[] {1});
            assertThat(cache.get(key)).isInstanceOf(BuildCache.Miss.class);
        }
    }

    @Test
    @DisplayName("first close trims stale action entries when trimming is due")
    void closeTrimsWhenDue(@NotNull @TempDir final Path root) throws Exception {
        final CachePolicy policy = CachePolicy.defaults()
                .withTouchInterval(Duration.ZERO)
                .withUnusedLimit(Duration.ZERO)
                .withTrimInterval(Duration.ZERO);
        final ActionKey key = key("stale-on-close");
        final BuildCache cache = disk(root, policy, NOW);
        cache.put(key, write("value"));
        final Path action = CacheFormat.actionFile(root, key);
        Files.setLastModifiedTime(action, FileTime.from(NOW.minusNanos(1L)));
        cache.close();
        assertThat(action).doesNotExist();
    }

    /**
     * Opens a disk cache with a fixed instant and the shared lock registry.
     *
     * @param root cache root
     * @param policy cache policy
     * @param instant fixed clock instant
     * @return open disk cache
     * @throws IOException if initialization fails
     */
    @NotNull
    private static BuildCache disk(@NotNull final Path root,
            @NotNull final CachePolicy policy,
            @NotNull final Instant instant) throws IOException {
        return DiskBuildCache.open(root, policy, InstantSource.fixed(instant), FileLockRegistry.shared());
    }

    /**
     * Derives one deterministic action key.
     *
     * @param text key material
     * @return action key
     */
    @NotNull
    private static ActionKey key(@NotNull final String text) {
        return new ActionKey(Digest.of(text.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Finds a deterministic key whose digest uses another fan-out directory.
     *
     * @param reference key whose fan-out must differ
     * @return key with a different two-hex prefix
     */
    @NotNull
    private static ActionKey keyWithDifferentFanOut(@NotNull final ActionKey reference) {
        for (int index = 0; index < 256; index++) {
            final ActionKey candidate = key("control-" + index);
            if (!candidate.digest().toHex().substring(0, 2)
                    .equals(reference.digest().toHex().substring(0, 2))) {
                return candidate;
            }
        }
        throw new AssertionError("could not find a distinct fan-out key");
    }

    /**
     * Creates one write whose diagnostics blob contains text.
     *
     * @param text blob content
     * @return validated cache write
     */
    @NotNull
    private static CacheWrite write(@NotNull final String text) {
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        return CacheWrite.of(
                CacheEntry.builder().diagnosticsDigest(digest).build(), Map.of(digest, bytes));
    }

    /**
     * Reads and strictly parses the action entry for a key.
     *
     * @param root cache root
     * @param key action key
     * @return parsed action line
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static CacheFormat.ActionLine readAction(@NotNull final Path root,
            @NotNull final ActionKey key) throws IOException {
        final CacheFormat.ActionLine action = CacheFormat.parseActionLine(
                Files.readAllBytes(CacheFormat.actionFile(root, key)));
        if (action == null) {
            throw new AssertionError("cache wrote a malformed action entry");
        }
        return action;
    }

    /**
     * Writes a complete action line by hand.
     *
     * @param root cache root
     * @param key action key
     * @param manifest manifest digest
     * @param size manifest size
     * @param nanos action time
     * @throws IOException if writing fails
     */
    private static void writeAction(@NotNull final Path root,
            @NotNull final ActionKey key,
            @NotNull final Digest manifest,
            final long size,
            final long nanos) throws IOException {
        writeActionBytes(root, key, CacheFormat.actionLine(key, manifest, size, nanos));
    }

    /**
     * Writes arbitrary action bytes by hand.
     *
     * @param root cache root
     * @param key action key
     * @param bytes action bytes
     * @throws IOException if writing fails
     */
    private static void writeActionBytes(@NotNull final Path root,
            @NotNull final ActionKey key,
            @NotNull final byte[] bytes) throws IOException {
        final Path action = CacheFormat.actionFile(root, key);
        Files.createDirectories(action.getParent());
        Files.write(action, bytes);
    }

    /**
     * Writes one content-addressed blob by hand.
     *
     * @param root cache root
     * @param digest blob digest
     * @param bytes blob bytes
     * @throws IOException if writing fails
     */
    private static void writeBlob(@NotNull final Path root,
            @NotNull final Digest digest,
            @NotNull final byte[] bytes) throws IOException {
        final Path blob = CacheFormat.blobFile(root, digest);
        Files.createDirectories(blob.getParent());
        Files.write(blob, bytes);
    }

    /**
     * Asserts one exact corruption miss.
     *
     * @param cache cache under test
     * @param key action key
     * @param detail expected detail
     */
    private static void assertCorrupt(@NotNull final BuildCache cache,
            @NotNull final ActionKey key,
            @NotNull final String detail) {
        assertThat(cache.get(key))
                .isEqualTo(new BuildCache.Miss(new RebuildReason.CacheCorrupt(detail)));
    }
}

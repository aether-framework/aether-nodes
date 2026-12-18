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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies same-key disk-cache publication under concurrent threads and JVMs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiskBuildCacheConcurrencyTest {

    /**
     * Seconds each child JVM gets to start, exercise the shared cache and exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    /**
     * Seconds an in-process coordination or forced-child shutdown wait may take.
     */
    private static final long COORDINATION_SECONDS = 10L;

    @Test
    @DisplayName("threads concurrently put and get one action key")
    void threadsPutTheSameKeyConcurrently(@NotNull @TempDir final Path root) throws Exception {
        final ActionKey key = key();
        final CacheWrite write = write();
        final BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults());
        final CountDownLatch start = new CountDownLatch(1);
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < 8; threadIndex++) {
            threads.add(Thread.ofPlatform().unstarted(() -> {
                try {
                    if (!start.await(COORDINATION_SECONDS, TimeUnit.SECONDS)) {
                        throw new AssertionError("worker start latch timed out");
                    }
                    for (int iteration = 0; iteration < 50; iteration++) {
                        cache.put(key, write);
                        if (!cache.get(key).equals(new BuildCache.Hit(write.entry()))) {
                            throw new AssertionError("concurrent disk lookup missed");
                        }
                    }
                } catch (final Throwable failure) {
                    failures.add(failure);
                }
            }));
        }
        try {
            for (final Thread thread : threads) {
                thread.start();
            }
            start.countDown();
            for (final Thread thread : threads) {
                thread.join(60_000L);
                assertThat(thread.isAlive()).as("worker terminated").isFalse();
            }
            assertThat(failures).isEmpty();
            assertAll(
                    () -> assertThat(cache.get(key)).isEqualTo(new BuildCache.Hit(write.entry())),
                    () -> assertThat(cache.blob(write.entry().diagnosticsDigest()))
                            .isEqualTo("shared-result".getBytes(StandardCharsets.UTF_8)));
        } finally {
            cache.close();
        }
    }

    @Test
    @DisplayName("a trim preserves a blob reused after its scan has passed")
    void preservesBlobReusedWhileTrimIsScanning(@NotNull @TempDir final Path root) throws Exception {
        final Instant now = Instant.parse("2026-06-01T12:00:00Z");
        final CachePolicy policy = CachePolicy.defaults().withTrimInterval(Duration.ZERO);
        final RaceInputs inputs = raceInputs();
        final Digest digest = inputs.write().entry().diagnosticsDigest();
        final Path blob = CacheFormat.blobFile(root, digest);
        final Path action = CacheFormat.actionFile(root, inputs.key());
        final DiskBuildCache writer = DiskBuildCache.open(
                root, policy, InstantSource.fixed(now), FileLockRegistry.shared());
        Files.createDirectories(blob.getParent());
        Files.write(blob, inputs.write().blob(digest));
        Files.setLastModifiedTime(blob, FileTime.from(now.minus(Duration.ofDays(10L))));
        Files.write(action, new byte[0]);
        Files.setLastModifiedTime(action, FileTime.from(now.minus(Duration.ofDays(10L))));
        addTrailingBlobs(blob.getParent(), now);

        final AtomicReference<CacheTrimmer.TrimReport> report = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread trimmer = Thread.ofPlatform().unstarted(() -> {
            try {
                report.set(CacheTrimmer.trimIfDue(root, policy, InstantSource.fixed(now), FileLockRegistry.shared()));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        });
        try (WatchService watchService = FileSystems.getDefault().newWatchService()) {
            action.getParent().register(watchService, StandardWatchEventKinds.ENTRY_DELETE);
            trimmer.start();
            assertThat(awaitDeletion(watchService, action.getFileName().toString()))
                    .as("trim deletes the stale marker action after scanning the blob")
                    .isTrue();
            writer.put(inputs.key(), inputs.write());
            trimmer.join(60_000L);
            assertAll(
                    () -> assertThat(trimmer.isAlive()).as("trimmer terminated").isFalse(),
                    () -> assertThat(failure.get()).isNull(),
                    () -> assertThat(report.get()).isEqualTo(new CacheTrimmer.TrimReport(true, 1, 0, 0)),
                    () -> assertThat(writer.get(inputs.key())).isEqualTo(new BuildCache.Hit(inputs.write().entry())),
                    () -> assertThat(writer.blob(digest)).isEqualTo(inputs.write().blob(digest)));
        } finally {
            if (trimmer.isAlive()) {
                trimmer.join(60_000L);
                assertThat(trimmer.isAlive()).as("trimmer terminated during cleanup").isFalse();
            }
            writer.close();
        }
    }

    @Test
    @DisplayName("processes concurrently put and get one action key")
    void processesPutTheSameKeyConcurrently(@NotNull @TempDir final Path root) throws Exception {
        final Process first = startPutter(root, 100);
        final Process second = startPutter(root, 100);
        try {
            assertAll(
                    () -> assertThat(first.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS))
                            .as("first child terminated within %s seconds", CHILD_JVM_SECONDS).isTrue(),
                    () -> assertThat(second.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS))
                            .as("second child terminated within %s seconds", CHILD_JVM_SECONDS).isTrue());
            final String firstOutput = new String(first.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            final String secondOutput = new String(second.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertAll(
                    () -> assertThat(first.exitValue()).isZero(),
                    () -> assertThat(second.exitValue()).isZero(),
                    () -> assertThat(firstOutput).contains("ok"),
                    () -> assertThat(secondOutput).contains("ok"));
        } finally {
            terminate(first);
            terminate(second);
        }
        final CacheWrite write = processWrite();
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            assertAll(
                    () -> assertThat(cache.get(processKey())).isEqualTo(new BuildCache.Hit(write.entry())),
                    () -> assertThat(cache.blob(write.entry().diagnosticsDigest()))
                            .isEqualTo("shared-process-result".getBytes(StandardCharsets.UTF_8)));
        }
    }

    /**
     * Finds same-fan-out content and action digests whose ordered names make the action a scan marker after the blob.
     *
     * @return stable inputs for the coordinated trim and put scenario
     */
    @NotNull
    private static RaceInputs raceInputs() {
        for (int contentIndex = 0; contentIndex < 50_000; contentIndex++) {
            final byte[] bytes = ("trim-race-content-" + contentIndex).getBytes(StandardCharsets.UTF_8);
            final Digest digest = Digest.of(bytes);
            final String blobHex = digest.toHex();
            if (!blobHex.startsWith("00")) {
                continue;
            }
            for (int keyIndex = 0; keyIndex < 50_000; keyIndex++) {
                final ActionKey key = new ActionKey(Digest.of(
                        ("trim-race-key-" + keyIndex).getBytes(StandardCharsets.UTF_8)));
                final String keyHex = key.digest().toHex();
                if (keyHex.startsWith("00") && keyHex.compareTo(blobHex) > 0) {
                    final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
                    return new RaceInputs(key, CacheWrite.of(entry, Map.of(digest, bytes)));
                }
            }
        }
        throw new AssertionError("could not derive ordered same-fan-out cache digests");
    }

    /**
     * Adds fresh strict blob names after the marker action so the coordinated put completes before stale-blob deletion.
     *
     * @param directory fan-out directory shared by the target blob and marker action
     * @param now fixed time that keeps the filler blobs fresh
     * @throws java.io.IOException if fixture files cannot be created
     */
    private static void addTrailingBlobs(@NotNull final Path directory,
            @NotNull final Instant now) throws java.io.IOException {
        for (int index = 0; index < 20_000; index++) {
            final Path filler = directory.resolve(String.format(Locale.ROOT, "ff%062x-d", index));
            Files.write(filler, new byte[] {1});
            Files.setLastModifiedTime(filler, FileTime.from(now));
        }
    }

    /**
     * Waits once for the trim's delete of its action marker and examines every event delivered with that wakeup.
     *
     * @param watchService directory event source
     * @param expectedName action marker file name
     * @return whether the expected delete event arrived
     * @throws InterruptedException if the test thread is interrupted
     */
    private static boolean awaitDeletion(@NotNull final WatchService watchService,
            @NotNull final String expectedName) throws InterruptedException {
        final WatchKey key = watchService.poll(60L, TimeUnit.SECONDS);
        if (key == null) {
            return false;
        }
        boolean deleted = false;
        for (final WatchEvent<?> event : key.pollEvents()) {
            if (event.kind() == StandardWatchEventKinds.ENTRY_DELETE
                    && expectedName.equals(((Path) event.context()).getFileName().toString())) {
                deleted = true;
            }
        }
        key.reset();
        return deleted;
    }

    /**
     * Starts one child putter with merged standard output and error.
     *
     * @param root shared cache root
     * @param iterations put/get iteration count
     * @return started process
     * @throws java.io.IOException if process creation fails
     */
    @NotNull
    private static Process startPutter(@NotNull final Path root, final int iterations) throws java.io.IOException {
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        final ProcessBuilder builder = new ProcessBuilder(
                java.toString(),
                "-cp",
                System.getProperty("java.class.path"),
                CachePutterMain.class.getName(),
                root.toString(),
                Integer.toString(iterations));
        builder.redirectErrorStream(true);
        builder.environment().put("LC_ALL", "C.UTF-8");
        return builder.start();
    }

    /**
     * Forcibly terminates a remaining child and bounds its shutdown wait.
     *
     * @param process child process
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void terminate(@NotNull final Process process) throws InterruptedException {
        if (process.isAlive()) {
            process.destroyForcibly();
            assertThat(process.waitFor(COORDINATION_SECONDS, TimeUnit.SECONDS))
                    .as("destroyed child terminated").isTrue();
        }
    }

    /**
     * Returns the shared action key used by the thread test.
     *
     * @return shared key
     */
    @NotNull
    private static ActionKey key() {
        return new ActionKey(Digest.of("shared-key".getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Returns the shared write used by the thread test.
     *
     * @return shared cache write
     */
    @NotNull
    private static CacheWrite write() {
        final byte[] bytes = "shared-result".getBytes(StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        return CacheWrite.of(entry, Map.of(digest, bytes));
    }

    /**
     * Returns the key used by every child process.
     *
     * @return child-process action key
     */
    @NotNull
    private static ActionKey processKey() {
        return new ActionKey(Digest.of("shared-process-key".getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Returns the write used by every child process.
     *
     * @return child-process cache write
     */
    @NotNull
    private static CacheWrite processWrite() {
        final byte[] bytes = "shared-process-result".getBytes(StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        return CacheWrite.of(entry, Map.of(digest, bytes));
    }

    /**
     * Holds one action key and byte-identical cache write for the coordinated trim race.
     *
     * @param key action key whose stale marker is removed after the target blob scan
     * @param write write that reuses and refreshes the target blob
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RaceInputs(@NotNull ActionKey key, @NotNull CacheWrite write) {
    }
}

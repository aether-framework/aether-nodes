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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the bounded process-local build cache and its synchronization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InMemoryBuildCacheTest {

    @Test
    @DisplayName("an entry and its blob round trip")
    void roundTripsAnEntry() throws Exception {
        final CacheWrite write = write("value1");
        try (BuildCache cache = BuildCache.inMemory(0L)) {
            cache.put(key("a"), write);
            assertAll(
                    () -> assertThat(cache.get(key("a"))).isEqualTo(new BuildCache.Hit(write.entry())),
                    () -> assertThat(cache.blob(write.entry().diagnosticsDigest()))
                            .isEqualTo("value1".getBytes(StandardCharsets.UTF_8)),
                    () -> assertThat(cache.stats()).isEqualTo(new CacheStats(1L, 0L, 1L, 0L)));
        }
    }

    @Test
    @DisplayName("least-recently-used entries are evicted by distinct retained bytes")
    void evictsLeastRecentlyUsedEntries() throws Exception {
        try (BuildCache cache = BuildCache.inMemory(12L)) {
            cache.put(key("a"), write("aaaaaa"));
            cache.put(key("b"), write("bbbbbb"));
            assertThat(cache.get(key("a"))).isInstanceOf(BuildCache.Hit.class);
            cache.put(key("c"), write("cccccc"));
            assertAll(
                    () -> assertThat(cache.get(key("a"))).isInstanceOf(BuildCache.Hit.class),
                    () -> assertThat(cache.get(key("b")))
                            .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry())),
                    () -> assertThat(cache.get(key("c"))).isInstanceOf(BuildCache.Hit.class));
        }
    }

    @Test
    @DisplayName("a write larger than the cap is counted and immediately evicted")
    void evictsAnOversizedWrite() throws Exception {
        try (BuildCache cache = BuildCache.inMemory(12L)) {
            cache.put(key("large"), write("01234567890123456789"));
            assertAll(
                    () -> assertThat(cache.get(key("large")))
                            .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry())),
                    () -> assertThat(cache.stats()).isEqualTo(new CacheStats(0L, 1L, 1L, 0L)));
        }
    }

    @Test
    @DisplayName("a blob shared by separated entries survives eviction of the eldest reference")
    void retainsSharedBlobsUntilTheLastReferenceIsEvicted() throws Exception {
        final CacheWrite shared = write("shared");
        try (BuildCache cache = BuildCache.inMemory(12L)) {
            cache.put(key("a"), shared);
            cache.put(key("unique"), write("unique"));
            cache.put(key("b"), shared);
            cache.put(key("new"), write("newnew"));
            assertAll(
                    () -> assertThat(cache.get(key("a")))
                            .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry())),
                    () -> assertThat(cache.get(key("unique")))
                            .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry())),
                    () -> assertThat(cache.get(key("b"))).isInstanceOf(BuildCache.Hit.class),
                    () -> assertThat(cache.blob(shared.entry().diagnosticsDigest()))
                            .isEqualTo("shared".getBytes(StandardCharsets.UTF_8)));
        }
    }

    @Test
    @DisplayName("blob reads return independent copies")
    void blobReturnsCopies() throws Exception {
        final CacheWrite write = write("value1");
        try (BuildCache cache = BuildCache.inMemory(0L)) {
            cache.put(key("a"), write);
            final byte[] first = cache.blob(write.entry().diagnosticsDigest());
            assertThat(first).isNotNull();
            first[0] = 'X';
            assertThat(cache.blob(write.entry().diagnosticsDigest()))
                    .isEqualTo("value1".getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    @DisplayName("an absent action key misses with no-entry")
    void missesWithNoEntry() {
        try (BuildCache cache = BuildCache.inMemory(0L)) {
            assertThat(cache.get(key("absent")))
                    .isEqualTo(new BuildCache.Miss(new RebuildReason.NoEntry()));
        }
    }

    @Test
    @DisplayName("negative capacities are rejected")
    void rejectsNegativeCap() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> BuildCache.inMemory(-1L))
                .withMessage("maxBytes must not be negative: -1");
    }

    @Test
    @DisplayName("close is idempotent and rejects later operations while preserving statistics")
    void obeysCloseRules() throws Exception {
        final BuildCache cache = BuildCache.inMemory(0L);
        cache.put(key("a"), write("value1"));
        cache.close();
        cache.close();
        assertAll(
                () -> assertThat(cache.stats()).isEqualTo(new CacheStats(0L, 0L, 1L, 0L)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(key("a")))
                        .withMessage("build cache is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.blob(Digest.of(new byte[0])))
                        .withMessage("build cache is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.put(key("a"), write("value1")))
                        .withMessage("build cache is closed"));
    }

    @Test
    @DisplayName("concurrent puts and gets preserve every retained key and blob")
    void concurrentPutsAndGets() throws Exception {
        final BuildCache cache = BuildCache.inMemory(0L);
        final CountDownLatch start = new CountDownLatch(1);
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < 8; threadIndex++) {
            final int worker = threadIndex;
            threads.add(Thread.ofPlatform().unstarted(() -> {
                try {
                    if (!start.await(60L, TimeUnit.SECONDS)) {
                        throw new AssertionError("worker start latch timed out");
                    }
                    for (int iteration = 0; iteration < 200; iteration++) {
                        final int index = (worker + iteration) % 16;
                        final CacheWrite write = write("value-" + index);
                        cache.put(key("key-" + index), write);
                        if (!(cache.get(key("key-" + index)) instanceof BuildCache.Hit)) {
                            throw new AssertionError("concurrent lookup missed key " + index);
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
            for (int index = 0; index < 16; index++) {
                final int keyIndex = index;
                final CacheWrite write = write("value-" + keyIndex);
                assertAll(
                        () -> assertThat(cache.get(key("key-" + keyIndex)))
                                .isEqualTo(new BuildCache.Hit(write.entry())),
                        () -> assertThat(cache.blob(write.entry().diagnosticsDigest()))
                                .isEqualTo(("value-" + keyIndex).getBytes(StandardCharsets.UTF_8)));
            }
        } finally {
            cache.close();
        }
    }

    /**
     * Derives a deterministic action key from text.
     *
     * @param text key material
     * @return action key
     */
    @NotNull
    private static ActionKey key(@NotNull final String text) {
        return new ActionKey(Digest.of(text.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Creates one write whose diagnostics blob carries the supplied text.
     *
     * @param text blob content
     * @return validated cache write
     */
    @NotNull
    private static CacheWrite write(@NotNull final String text) {
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        return CacheWrite.of(entry, Map.of(digest, bytes));
    }
}

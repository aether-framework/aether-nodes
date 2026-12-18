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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CachePolicy;
import de.splatgames.aether.nodes.driver.cache.CacheStats;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every branch of the compiled build-cache examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheSnippetsTest {

    @Test
    @DisplayName("cacheRoundTrip stores and replays compiled text on disk")
    void roundTripsCachedText(@NotNull @TempDir final Path directory) throws Exception {
        try (BuildCache cache = BuildCache.onDisk(directory, CachePolicy.defaults())) {
            assertEquals("compiled\n", CacheSnippets.cacheRoundTrip(cache));
        }
    }

    @Test
    @DisplayName("cacheRoundTrip reports a disabled-cache miss")
    void reportsCacheMiss() throws Exception {
        try (BuildCache cache = BuildCache.disabled()) {
            assertEquals("miss", CacheSnippets.cacheRoundTrip(cache));
        }
    }

    @Test
    @DisplayName("cacheRoundTrip reports a blob that disappeared after a hit")
    void reportsMissingBlob() throws Exception {
        try (BuildCache cache = new MissingBlobCache()) {
            assertEquals("missing", CacheSnippets.cacheRoundTrip(cache));
        }
    }

    @Test
    @DisplayName("contributeKeyMaterial matches a directly written target-triple field")
    void contributesTargetTriple() throws Exception {
        final String result = CacheSnippets.contributeKeyMaterial();
        final String direct = KeyWriter.start("example/compile/v1")
                .put("example/target-triple", "x86_64-unknown-linux-gnu")
                .finish()
                .digest()
                .toHex();
        assertAll(
                () -> assertEquals(64, result.length()),
                () -> assertTrue(result.matches("[0-9a-f]{64}"), result),
                () -> assertEquals(direct, result));
    }

    @Test
    @DisplayName("openStandardCache resolves its relative directory and reports empty counters")
    void opensStandardCache(@NotNull @TempDir final Path workingDirectory) throws Exception {
        assertAll(
                () -> assertEquals(
                        "CacheStats[hits=0, misses=0, puts=0, corrupt=0]",
                        CacheSnippets.openStandardCache(workingDirectory)),
                () -> assertTrue(Files.isRegularFile(
                        workingDirectory.resolve("build-cache/README"))));
    }

    /**
     * Delegates cache metadata and storage while simulating a blob removed between lookup and replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MissingBlobCache implements BuildCache {

        /**
         * In-memory cache providing all behavior except blob reads.
         */
        @NotNull
        private final BuildCache delegate = BuildCache.inMemory(0L);

        /**
         * Creates an open missing-blob cache.
         */
        private MissingBlobCache() {
        }

        /**
         * Delegates metadata lookup.
         *
         * @param key action key
         * @return delegated lookup result
         */
        @NotNull
        @Override
        public Lookup get(@NotNull final ActionKey key) {
            return this.delegate.get(key);
        }

        /**
         * Simulates content removed after the metadata hit.
         *
         * @param digest ignored expected digest
         * @return always {@code null}
         */
        @Override
        public byte @Nullable [] blob(@NotNull final Digest digest) {
            java.util.Objects.requireNonNull(digest, "digest");
            return null;
        }

        /**
         * Delegates storage.
         *
         * @param key action key
         * @param write validated write
         * @throws IOException if delegated storage fails
         */
        @Override
        public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException {
            this.delegate.put(key, write);
        }

        /**
         * Delegates statistics.
         *
         * @return delegated counter snapshot
         */
        @NotNull
        @Override
        public CacheStats stats() {
            return this.delegate.stats();
        }

        /**
         * Delegates close.
         */
        @Override
        public void close() {
            this.delegate.close();
        }
    }
}

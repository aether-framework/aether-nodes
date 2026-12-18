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
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.nio.file.Path;
import java.time.InstantSource;
import java.util.Objects;

/**
 * Stores and retrieves content-addressed unit results and their immutable byte blobs.
 *
 * <h2>Usage</h2>
 * A cache entry names every byte blob needed to replay a unit. The write validates that the metadata and blobs agree
 * before storage.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cacheRoundTrip :
 * final ActionKey key = KeyWriter.start("example/compile/v1")
 *         .put("unit", "src:main.calc")
 *         .finish();
 * final OutputPath path = OutputPath.of("main.txt");
 * final byte[] output = "compiled\n".getBytes(StandardCharsets.UTF_8);
 * final byte[] diagnostics = new byte[0];
 * final CacheEntry entry = CacheEntry.builder()
 *         .output(path, Digest.of(output))
 *         .artifact(path, OutputKind.OTHER)
 *         .diagnosticsDigest(Digest.of(diagnostics))
 *         .build();
 * cache.put(key, CacheWrite.of(entry, Map.of(
 *         Digest.of(output), output,
 *         Digest.of(diagnostics), diagnostics)));
 * if (cache.get(key) instanceof BuildCache.Hit hit) {
 *     final byte[] bytes = cache.blob(hit.entry().outputs().get(path));
 *     return bytes == null ? "missing" : new String(bytes, StandardCharsets.UTF_8);
 * }
 * return "miss";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A hit means every referenced blob existed with its recorded size when checked. Another process may trim a blob before
 * it is subsequently read, so callers treat {@code null} from {@link #blob(Digest)} after a hit as a corrupt result.
 * Cache content never causes {@link #get(ActionKey)} to throw: absent content and validation failures are represented
 * by {@link Miss}. A successful put replaces the action entry for the same key; concurrent puts of one key by threads
 * or processes all succeed and the last published action entry wins.
 *
 * <p>{@link #close()} is idempotent and has no checked failure. A call already in progress completes normally; later
 * get, blob, and put calls fail with {@code IllegalStateException("build cache is closed")}. Statistics remain
 * available after close.
 *
 * <h2>Statistics</h2>
 * Hits and misses count each lookup result. Corrupt counts each miss whose reason is
 * {@link RebuildReason.CacheCorrupt} and each blob read whose bytes do not match its digest. Puts count each call that
 * returns normally after storing a result. A disabled cache stores nothing and counts only misses; an in-memory cache
 * counts a put even when its byte cap immediately evicts the new entry.
 *
 * <h2>Thread safety</h2>
 * Implementations are thread-safe. Get, blob, put, and statistics calls may run concurrently on build job threads.
 *
 * <h2>Sharing and layout</h2>
 * A disk cache directory can be shared by processes on a local file system. Network file systems are unsupported and
 * are not detected. Version-1 content is stored below {@code v1/00} through {@code v1/ff}; action files end in
 * {@code -a}, content blobs end in {@code -d}, and trimming alone uses the root {@code lock} file. The complete
 * directory is reproducible and safe to delete when no build is running.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface BuildCache extends AutoCloseable {

    /**
     * Creates an open cache that always misses with {@link RebuildReason.CacheDisabled}.
     *
     * @return new independent disabled cache
     */
    @NotNull
    static BuildCache disabled() {
        return new DisabledBuildCache();
    }

    /**
     * Creates an open process-local least-recently-used cache.
     *
     * <p>A positive cap counts distinct blob bytes and evicts eldest entries after each put. Zero means unlimited. A
     * write larger than a positive cap is counted and then evicted immediately.
     *
     * @param maxBytes maximum retained distinct blob bytes, or zero for unlimited
     * @return new independent in-memory cache
     * @throws IllegalArgumentException if {@code maxBytes} is negative
     */
    @NotNull
    static BuildCache inMemory(@Range(from = 0, to = Long.MAX_VALUE) final long maxBytes) {
        if (maxBytes < 0L) {
            throw new IllegalArgumentException("maxBytes must not be negative: " + maxBytes);
        }
        return new InMemoryBuildCache(maxBytes);
    }

    /**
     * Opens a multi-process content-addressed cache directory.
     *
     * <p>The operation creates the root, its {@code README} marker when absent, and the {@code v1} directory. The
     * driver reports a warning and continues without a cache if opening fails.
     *
     * @param root cache root, which may not exist
     * @param policy validation and trimming policy
     * @return new open disk cache
     * @throws NullPointerException if {@code root} or {@code policy} is {@code null}
     * @throws IOException if the cache root, marker, or version directory cannot be created
     */
    @Blocking
    @NotNull
    static BuildCache onDisk(@NotNull final Path root, @NotNull final CachePolicy policy) throws IOException {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(policy, "policy");
        return DiskBuildCache.open(root, policy, InstantSource.system(), FileLockRegistry.shared());
    }

    /**
     * Looks up metadata for one action key.
     *
     * @param key action key
     * @return hit or a reason-bearing miss; cache content never causes an exception
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Blocking
    @NotNull
    Lookup get(@NotNull final ActionKey key);

    /**
     * Reads and verifies one content-addressed blob.
     *
     * @param digest expected content digest
     * @return fresh caller-owned bytes, or {@code null} when absent, unreadable, oversized, or mismatched
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Blocking
    byte @Nullable [] blob(@NotNull final Digest digest);

    /**
     * Stores one validated result and replaces an earlier action entry for the same key.
     *
     * @param key action key
     * @param write validated entry and exact blob set
     * @throws NullPointerException if {@code key} or {@code write} is {@code null}
     * @throws IllegalArgumentException if the result exceeds a storage-format limit, such as the disk manifest limit
     * @throws IllegalStateException if the cache is closed
     * @throws IOException if the result cannot be stored; the cache remains usable
     */
    @Blocking
    void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException;

    /**
     * Returns non-blocking counters accumulated since cache creation.
     *
     * @return immutable snapshot, including final values after close
     */
    @NotNull
    CacheStats stats();

    /**
     * Closes the cache and performs best-effort disk trimming when due.
     *
     * <p>The operation is idempotent and never throws a checked exception.
     */
    @Blocking
    @Override
    void close();

    /**
     * Represents the closed set of cache lookup outcomes.
     *
     * <p>Values are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Lookup permits Hit, Miss {
    }

    /**
     * Carries metadata for a validated cache hit.
     *
     * @param entry immutable cached result metadata
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Hit(@NotNull CacheEntry entry) implements Lookup {

        /**
         * Rejects an absent entry.
         *
         * @throws NullPointerException if {@code entry} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Hit {
            Objects.requireNonNull(entry, "entry");
        }
    }

    /**
     * Carries the reason a cache lookup could not be replayed.
     *
     * @param reason immutable rebuild reason
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Miss(@NotNull RebuildReason reason) implements Lookup {

        /**
         * Rejects an absent reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Miss {
            Objects.requireNonNull(reason, "reason");
        }
    }
}

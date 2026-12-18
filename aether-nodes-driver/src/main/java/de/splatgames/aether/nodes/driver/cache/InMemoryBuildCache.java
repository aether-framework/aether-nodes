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
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Implements the process-local least-recently-used cache returned by {@link BuildCache#inMemory(long)}.
 *
 * <p>One fair lock protects entry order, blob reference counts, retained bytes, and close state. Statistics use atomic
 * counters so snapshots never wait for the state lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InMemoryBuildCache implements BuildCache {

    /**
     * Maximum retained distinct blob bytes, or zero for unlimited.
     */
    private final long maxBytes;

    /**
     * Serializes state and gives already queued operations precedence over close.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock(true);

    /**
     * Action entries in access order from eldest to newest.
     */
    @NotNull
    private final LinkedHashMap<ActionKey, CacheEntry> entries = new LinkedHashMap<>(16, 0.75F, true);

    /**
     * Distinct blob bytes with entry reference counts.
     */
    @NotNull
    private final Map<Digest, Blob> blobs = new HashMap<>();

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
     * Sum of distinct blob byte lengths under the state lock.
     */
    private long bytes;

    /**
     * Close state under the state lock.
     */
    private boolean closed;

    /**
     * Creates one open process-local cache.
     *
     * @param maxBytes maximum retained distinct blob bytes, or zero for unlimited
     */
    InMemoryBuildCache(final long maxBytes) {
        this.maxBytes = maxBytes;
    }

    /**
     * Looks up and touches one entry in least-recently-used order.
     *
     * @param key action key
     * @return hit or no-entry miss
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @NotNull
    @Override
    public Lookup get(@NotNull final ActionKey key) {
        Objects.requireNonNull(key, "key");
        this.lock.lock();
        try {
            this.ensureOpen();
            final CacheEntry entry = this.entries.get(key);
            if (entry == null) {
                this.misses.incrementAndGet();
                return new Miss(new RebuildReason.NoEntry());
            }
            this.hits.incrementAndGet();
            return new Hit(entry);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns a copy of one retained blob.
     *
     * @param digest expected content digest
     * @return fresh bytes, or {@code null} when absent
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Override
    public byte @Nullable [] blob(@NotNull final Digest digest) {
        Objects.requireNonNull(digest, "digest");
        this.lock.lock();
        try {
            this.ensureOpen();
            final Blob blob = this.blobs.get(digest);
            return blob == null ? null : blob.bytes.clone();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Replaces one action entry, updates distinct blob references, and evicts eldest entries above the cap.
     *
     * @param key action key
     * @param write validated entry and exact blob set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Override
    public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(write, "write");
        this.lock.lock();
        try {
            this.ensureOpen();
            final CacheEntry previous = this.entries.remove(key);
            if (previous != null) {
                this.removeReferences(previous);
            }
            this.addReferences(write);
            this.entries.put(key, write.entry());
            this.puts.incrementAndGet();
            this.evictToLimit();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns a non-blocking snapshot of operation counters.
     *
     * @return current hits, misses, puts, and zero corruption
     */
    @NotNull
    @Override
    public CacheStats stats() {
        return new CacheStats(this.hits.get(), this.misses.get(), this.puts.get(), 0L);
    }

    /**
     * Marks the cache closed and releases retained entries and blobs.
     */
    @Override
    public void close() {
        this.lock.lock();
        try {
            if (this.closed) {
                return;
            }
            this.closed = true;
            this.entries.clear();
            this.blobs.clear();
            this.bytes = 0L;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Adds references for one write, copying only newly seen blob content.
     *
     * @param write validated write
     */
    private void addReferences(@NotNull final CacheWrite write) {
        for (final Digest digest : write.digests()) {
            final Blob existing = this.blobs.get(digest);
            if (existing == null) {
                final byte[] bytes = write.blobUnsafe(digest).clone();
                this.blobs.put(digest, new Blob(bytes));
                this.bytes += bytes.length;
            } else {
                existing.references++;
            }
        }
    }

    /**
     * Removes one entry's blob references and drops content whose count reaches zero.
     *
     * @param entry removed entry
     * @throws IllegalStateException if internal entry and blob references diverge
     */
    private void removeReferences(@NotNull final CacheEntry entry) {
        for (final Digest digest : entry.blobDigests()) {
            final Blob blob = this.blobs.get(digest);
            if (blob == null) {
                throw new IllegalStateException("in-memory cache lost referenced blob " + digest.toHex());
            }
            blob.references--;
            if (blob.references == 0) {
                this.blobs.remove(digest);
                this.bytes -= blob.bytes.length;
            }
        }
    }

    /**
     * Evicts eldest entries until the positive byte cap is met.
     */
    private void evictToLimit() {
        while (this.maxBytes > 0L && this.bytes > this.maxBytes && !this.entries.isEmpty()) {
            final Iterator<Map.Entry<ActionKey, CacheEntry>> iterator = this.entries.entrySet().iterator();
            final CacheEntry eldest = iterator.next().getValue();
            iterator.remove();
            this.removeReferences(eldest);
        }
    }

    /**
     * Rejects operations after close under the state lock.
     *
     * @throws IllegalStateException if the cache is closed
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("build cache is closed");
        }
    }

    /**
     * Holds one owned immutable content array and its positive entry-reference count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Blob {

        /**
         * Owned content bytes, never exposed directly.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Number of retained entries that reference the digest.
         */
        private int references = 1;

        /**
         * Stores one newly seen blob with one reference.
         *
         * @param bytes owned content bytes
         */
        private Blob(@NotNull final byte[] bytes) {
            this.bytes = bytes;
        }
    }
}

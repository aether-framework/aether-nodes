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

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implements {@code --no-cache} for {@link BuildCache#disabled()} while preserving per-instance close state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DisabledBuildCache implements BuildCache {

    /**
     * Counts disabled misses.
     */
    @NotNull
    private final AtomicLong misses = new AtomicLong();

    /**
     * Guards use-after-close.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates one open disabled cache.
     */
    DisabledBuildCache() {
    }

    /**
     * Returns a disabled miss and increments the miss counter.
     *
     * @param key action key
     * @return miss with {@link RebuildReason.CacheDisabled}
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @NotNull
    @Override
    public Lookup get(@NotNull final ActionKey key) {
        this.ensureOpen();
        Objects.requireNonNull(key, "key");
        this.misses.incrementAndGet();
        return new Miss(new RebuildReason.CacheDisabled());
    }

    /**
     * Returns no bytes because disabled caches retain no content.
     *
     * @param digest requested digest
     * @return always {@code null}
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Override
    public byte @Nullable [] blob(@NotNull final Digest digest) {
        this.ensureOpen();
        Objects.requireNonNull(digest, "digest");
        return null;
    }

    /**
     * Validates and discards a write without incrementing the put counter.
     *
     * @param key action key
     * @param write validated write
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the cache is closed
     */
    @Override
    public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) {
        this.ensureOpen();
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(write, "write");
    }

    /**
     * Returns the current disabled-cache counters without I/O.
     *
     * @return zero hits, puts, and corrupt values with accumulated misses
     */
    @NotNull
    @Override
    public CacheStats stats() {
        return new CacheStats(0L, this.misses.get(), 0L, 0L);
    }

    /**
     * Marks the cache closed; repeated calls are harmless.
     */
    @Override
    public void close() {
        this.closed.set(true);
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
}

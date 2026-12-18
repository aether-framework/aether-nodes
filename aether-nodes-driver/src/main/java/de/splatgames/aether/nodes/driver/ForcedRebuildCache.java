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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CacheStats;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Objects;

/**
 * Forces every action lookup to miss while retaining writes and lifecycle on an underlying cache.
 *
 * <p>The wrapper implements {@code --clean}: fresh results replace their cached predecessors, and output finishing can
 * still remove stale outputs. It is thread-safe when its delegate satisfies the {@link BuildCache} contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForcedRebuildCache implements BuildCache {

    /**
     * Stores the cache that receives blobs, puts, statistics and close.
     */
    @NotNull
    private final BuildCache delegate;

    /**
     * Creates a forced-miss view over one build-owned cache.
     *
     * @param delegate cache receiving every operation except lookup
     * @throws NullPointerException if {@code delegate} is {@code null}
     */
    ForcedRebuildCache(@NotNull final BuildCache delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Returns a forced rebuild reason without consulting the delegate.
     *
     * @param key action key, validated for null
     * @return a fresh forced miss
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Override
    public Lookup get(@NotNull final ActionKey key) {
        Objects.requireNonNull(key, "key");
        return new Miss(new RebuildReason.Forced());
    }

    /**
     * Delegates blob reads used by cache infrastructure.
     *
     * @param digest expected content digest
     * @return caller-owned bytes, or {@code null}
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalStateException if the delegate is closed
     */
    @Override
    public byte @Nullable [] blob(@NotNull final Digest digest) {
        return this.delegate.blob(digest);
    }

    /**
     * Stores a freshly compiled result in the delegate.
     *
     * @param key action key
     * @param write validated cache write
     * @throws IOException if the delegate cannot store the result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the write exceeds a delegate format limit
     * @throws IllegalStateException if the delegate is closed
     */
    @Override
    public void put(@NotNull final ActionKey key, @NotNull final CacheWrite write) throws IOException {
        this.delegate.put(key, write);
    }

    /**
     * Returns statistics from the delegate.
     *
     * @return delegate statistics snapshot
     */
    @NotNull
    @Override
    public CacheStats stats() {
        return this.delegate.stats();
    }

    /**
     * Closes the build-owned delegate.
     */
    @Override
    public void close() {
        this.delegate.close();
    }
}

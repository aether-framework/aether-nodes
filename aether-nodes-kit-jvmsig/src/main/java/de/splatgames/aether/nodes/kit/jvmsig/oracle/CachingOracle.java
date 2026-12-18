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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Memoizes present, absent, and unknown oracle answers up to a fixed entry bound.
 *
 * <p>Lookups never execute a user oracle from a map mapping function. This permits a delegate to re-enter the cache for
 * another name and avoids map-level recursive-update failures.
 *
 * <h2>Thread safety</h2>
 * <p>The concurrent memo makes the oracle thread-safe without explicit locks; races may call the deterministic
 * delegate more than once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#caching(ClassOracle, int)
 */
final class CachingOracle implements ClassOracle {

    /**
     * The largest accepted cache entry bound.
     */
    private static final int MAX_CACHE_ENTRIES = 1_000_000;

    /**
     * The deterministic oracle whose answers are memoized.
     */
    @NotNull
    private final ClassOracle delegate;

    /**
     * The nominal point at which the cache stops retaining new names.
     */
    private final int maxEntries;

    /**
     * The concurrent memo for all three answer statuses.
     */
    @NotNull
    private final ConcurrentMap<String, ClassInfo> cache = new ConcurrentHashMap<>();

    /**
     * Creates an empty bounded cache.
     *
     * @param delegate the oracle to memoize
     * @param maxEntries the entry bound
     * @throws NullPointerException if {@code delegate} is {@code null}
     * @throws IllegalArgumentException if {@code maxEntries} is outside {@code [1, 1000000]}
     */
    CachingOracle(@NotNull final ClassOracle delegate, final int maxEntries) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        if (maxEntries < 1 || maxEntries > MAX_CACHE_ENTRIES) {
            throw new IllegalArgumentException(
                    "cache size must be between 1 and 1000000: " + maxEntries);
        }
        this.maxEntries = maxEntries;
    }

    /**
     * Returns a cached answer or obtains and conditionally retains one from the delegate.
     *
     * @param internalName the exact name forwarded to the delegate
     * @return the cached answer, or the answer produced by this call
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalStateException if the delegate returns {@code null} or answers for another name
     * @throws RuntimeException if the delegate fails
     */
    @Override
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        Objects.requireNonNull(internalName, "internalName");
        final ClassInfo cached = this.cache.get(internalName);
        if (cached != null) {
            return cached;
        }

        final ClassInfo answer = requireAnswer(this.delegate, internalName, this.delegate.lookup(internalName));
        if (this.cache.size() < this.maxEntries) {
            this.cache.putIfAbsent(internalName, answer);
        }
        return answer;
    }

    /**
     * Enforces the non-null and matching-name SPI answer contract.
     *
     * @param oracle the component used in the failure message
     * @param internalName the requested name
     * @param answer the nullable component answer
     * @return the validated answer
     * @throws IllegalStateException if {@code answer} is {@code null} or names another class
     */
    @NotNull
    static ClassInfo requireAnswer(@NotNull final ClassOracle oracle,
            @NotNull final String internalName,
            @Nullable final ClassInfo answer) {
        final String oracleText = JvmNames.bounded(String.valueOf(oracle));
        if (answer == null) {
            throw new IllegalStateException("oracle " + oracleText + " returned no answer for " + internalName);
        }
        if (!answer.internalName().equals(internalName)) {
            throw new IllegalStateException(
                    "oracle " + oracleText + " answered for " + answer.internalName()
                            + " when asked for " + internalName);
        }
        return answer;
    }

    /**
     * Returns a bounded rendering of the delegate and cache bound.
     *
     * @return text such as {@code ClassOracle.caching(ClassOracle.none(), maxEntries=4096)}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        if (this.delegate instanceof final LoaderOracle loader && loader.isPlatform()) {
            return "ClassOracle.platform()";
        }
        return "ClassOracle.caching(" + JvmNames.bounded(String.valueOf(this.delegate))
                + ", maxEntries=" + this.maxEntries + ")";
    }
}

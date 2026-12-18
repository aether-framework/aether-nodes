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
import org.jetbrains.annotations.Range;

/**
 * Snapshots build-cache operation counters since one cache instance was created.
 *
 * <p>Values are immutable and thread-safe. Counting rules are specified by {@code BuildCache.stats()}.
 *
 * @param hits successful entry lookups
 * @param misses unsuccessful entry lookups
 * @param puts results stored successfully
 * @param corrupt corrupt lookups or corrupt blob reads
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CacheStats(@Range(from = 0, to = Long.MAX_VALUE) long hits,
        @Range(from = 0, to = Long.MAX_VALUE) long misses,
        @Range(from = 0, to = Long.MAX_VALUE) long puts,
        @Range(from = 0, to = Long.MAX_VALUE) long corrupt) {

    /**
     * Rejects negative counters.
     *
     * @throws IllegalArgumentException if any counter is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CacheStats {
        requireNonNegative(hits, "hits");
        requireNonNegative(misses, "misses");
        requireNonNegative(puts, "puts");
        requireNonNegative(corrupt, "corrupt");
    }

    /**
     * Rejects a negative counter with its component name.
     *
     * @param value candidate counter
     * @param name component name
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(final long value, @NotNull final String name) {
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }
}

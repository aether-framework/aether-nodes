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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one source unit within a source-map lineage.
 *
 * <p>Indices are dense in creation order, remain stable for the lifetime of their lineage and are never reused. An id
 * has no meaning outside the {@link SourceMap} that allocated it. Equality is by index, but callers must not compare
 * ids by identity: only indices from {@code 0} through {@code 1023} are represented by cached instances.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param index the non-negative unit index within one lineage
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceUnit#id()
 * @see SourceMap
 */
public record SourceId(@Range(from = 0, to = Integer.MAX_VALUE) int index) implements Comparable<SourceId> {

    /**
     * Number of low indices represented by canonical cached objects.
     */
    private static final int CACHE_SIZE = 1_024;

    /**
     * Canonical objects for the first source-unit indices.
     */
    @NotNull
    private static final SourceId[] CACHE = createCache();

    /**
     * Validates and creates an id.
     *
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SourceId {
        if (index < 0) {
            throw new IllegalArgumentException("source id index must not be negative: " + index);
        }
    }

    /**
     * Returns an id for a non-negative unit index.
     *
     * <p>Indices from {@code 0} through {@code 1023} return cached instances. Larger indices create a new value on each
     * call; equality remains structural for every index.
     *
     * @param index the non-negative unit index within one lineage
     * @return the cached or newly allocated id for {@code index}
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static SourceId of(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        if (index >= 0 && index < CACHE_SIZE) {
            return CACHE[index];
        }
        return new SourceId(index);
    }

    /**
     * Compares ids by their non-negative indices.
     *
     * @param other the id to compare
     * @return a negative value, zero or a positive value as this index is less than, equal to or greater than the other
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final SourceId other) {
        Objects.requireNonNull(other, "other");
        return Integer.compare(this.index, other.index);
    }

    /**
     * Returns the lineage-local notation for the index.
     *
     * @return a hash sign followed by the decimal index, such as {@code #3}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "#" + this.index;
    }

    /**
     * Creates the low-index cache without invoking the public factory.
     *
     * @return all ids from {@code #0} through {@code #1023}
     */
    @NotNull
    private static SourceId[] createCache() {
        final SourceId[] cache = new SourceId[CACHE_SIZE];
        for (int index = 0; index < cache.length; index++) {
            cache[index] = new SourceId(index);
        }
        return cache;
    }
}

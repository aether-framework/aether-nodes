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

package de.splatgames.aether.nodes.analysis.lattice;

import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;

/**
 * Implements a canonical finite-map representation of a pointwise semilattice.
 *
 * @param <K> the map key type
 * @param <V> the component semilattice element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PointwiseLattice<K, V> implements JoinSemilattice<Map<K, V>> {

    /**
     * Component semilattice used independently for each key.
     */
    @NotNull
    private final JoinSemilattice<V> values;

    /**
     * Creates a pointwise wrapper around a component semilattice.
     *
     * @param values the non-null component operations
     * @throws NullPointerException if {@code values} is {@code null}
     */
    PointwiseLattice(@NotNull final JoinSemilattice<V> values) {
        this.values = Objects.requireNonNull(values, "values");
    }

    /**
     * Returns the canonical everywhere-bottom function.
     *
     * @return the immutable empty map
     */
    @NotNull
    @Override
    public Map<K, V> bottom() {
        return Map.of();
    }

    /**
     * Joins every key and omits results equal to component bottom.
     *
     * <p>Entries equal to component bottom are accepted as an alternative spelling of a missing key and are omitted
     * from the canonical result.
     *
     * @param a the first finite map
     * @param b the second finite map
     * @return a fresh unmodifiable insertion-ordered canonical map
     * @throws NullPointerException if an operand, key or value is {@code null}, or a component callback returns null
     */
    @NotNull
    @Override
    public Map<K, V> join(@NotNull final Map<K, V> a, @NotNull final Map<K, V> b) {
        this.validate(a, "a");
        this.validate(b, "b");
        final V bottom = this.bottomValue();
        final LinkedHashSet<K> keys = new LinkedHashSet<>();
        keys.addAll(a.keySet());
        keys.addAll(b.keySet());
        final LinkedHashMap<K, V> result = new LinkedHashMap<>();
        for (final K key : keys) {
            final V left = a.containsKey(key) ? Objects.requireNonNull(a.get(key), "a value") : bottom;
            final V right = b.containsKey(key) ? Objects.requireNonNull(b.get(key), "b value") : bottom;
            final V joined = this.values.join(left, right);
            if (joined == null) {
                throw new NullPointerException("values.join returned null");
            }
            if (!joined.equals(bottom)) {
                result.put(key, joined);
            }
        }
        return Collections.unmodifiableSequencedMap(result);
    }

    /**
     * Tests the component ordering for every explicitly represented first-map key.
     *
     * @param a the possible lower finite function
     * @param b the possible upper finite function
     * @return whether every first-map value is below its corresponding second-map value
     * @throws NullPointerException if an operand, key or value is {@code null}, or component bottom is null
     */
    @Override
    public boolean leq(@NotNull final Map<K, V> a, @NotNull final Map<K, V> b) {
        this.validate(a, "a");
        this.validate(b, "b");
        final V bottom = this.bottomValue();
        for (final Map.Entry<K, V> entry : a.entrySet()) {
            final V upper = b.containsKey(entry.getKey())
                    ? Objects.requireNonNull(b.get(entry.getKey()), "b value") : bottom;
            if (!this.values.leq(entry.getValue(), upper)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a bounded description independent of an arbitrary component rendering.
     *
     * @return {@code Lattices.pointwise}
     */
    @NotNull
    @Override
    public String toString() {
        return "Lattices.pointwise";
    }

    /**
     * Gets and validates the component bottom.
     *
     * @return the non-null component least element
     * @throws NullPointerException if the callback returns {@code null}
     */
    @NotNull
    private V bottomValue() {
        final V bottom = this.values.bottom();
        if (bottom == null) {
            throw new NullPointerException("values.bottom returned null");
        }
        return bottom;
    }

    /**
     * Validates a finite-map operand before any component callbacks run.
     *
     * @param map the operand
     * @param name its public parameter name
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    private void validate(@NotNull final Map<K, V> map, @NotNull final String name) {
        Objects.requireNonNull(map, name);
        for (final Map.Entry<K, V> entry : map.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "key");
            Objects.requireNonNull(entry.getValue(), "value");
        }
    }
}

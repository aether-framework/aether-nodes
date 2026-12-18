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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.tree.internal.IdentityTable;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Associates values with node identities in deterministic insertion order.
 *
 * <h2>Usage</h2>
 * Equal but distinct records remain separate keys. Replacing a value preserves the key's original position; removing
 * and reinserting a key appends it. A cursor-like node value recreated during navigation cannot hit an identity table
 * and instead requires a value-keyed map.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=nodeSideTable :
 * final NodeMap<Entry, Integer> depths = NodeMap.create();
 * traversal.walk(root, (entry, path) -> {
 *     if (path.depth() > 0) {
 *         depths.put(entry, path.depth());
 *     }
 *     return WalkControl.CONTINUE;
 * });
 * return depths.freeze();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Mutation and snapshots</h2>
 * {@link #keys()} is an immutable snapshot. {@link #freeze()} returns a new compact immutable copy and leaves the
 * receiver unchanged, even when the receiver is already frozen. A callback passed to {@link #computeIfAbsent(Object,
 * Function)} or {@link #forEach(BiConsumer)} must not modify the map; structural or value mutation is detected and
 * raises {@link ConcurrentModificationException}.
 *
 * <h2>Thread safety</h2>
 * A mutable map is confined to one thread. A frozen map is immutable, safely publishable and thread-safe. Iteration is
 * insertion ordered; identity hashes affect only internal probe positions and never output order. Equality and hashing
 * remain object identity operations.
 *
 * @param <K> the node key type
 * @param <V> the non-null value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParentMap
 */
@Debug.Renderer(text = "toString()")
public final class NodeMap<K, V> {

    /**
     * Owns identity lookup, insertion order and all key/value storage.
     */
    @NotNull
    private final IdentityTable entries;

    /**
     * Prevents all state-changing operations when set.
     */
    private final boolean frozen;

    /**
     * Detects callback re-entry that changes a mutable map.
     */
    private int modCount;

    /**
     * Retains an exclusively owned table and mutability state.
     *
     * @param entries the table owned by the new map
     * @param frozen whether mutation is rejected
     */
    private NodeMap(@NotNull final IdentityTable entries, final boolean frozen) {
        this.entries = entries;
        this.frozen = frozen;
    }

    /**
     * Creates an empty mutable identity map.
     *
     * @param <K> the node key type
     * @param <V> the non-null value type
     * @return a new empty mutable map
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static <K, V> NodeMap<K, V> create() {
        return new NodeMap<>(new IdentityTable(0), false);
    }

    /**
     * Creates an empty mutable identity map with a sizing hint.
     *
     * <p>The hint affects initial storage only and does not cap later growth. Very large accepted hints do not reserve
     * their full potential heap footprint until entries are added.
     *
     * @param <K> the node key type
     * @param <V> the non-null value type
     * @param expectedSize the anticipated entry count
     * @return a new empty mutable map
     * @throws IllegalArgumentException if {@code expectedSize} is negative or greater than {@code 1 << 30}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <K, V> NodeMap<K, V> create(
            @Range(from = 0, to = 1 << 30) final int expectedSize) {
        return new NodeMap<>(new IdentityTable(expectedSize), false);
    }

    /**
     * Returns the value associated with an identical key.
     *
     * @param node the identity key
     * @return the associated value, or {@code null} when the key is absent
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public V get(@NotNull final K node) {
        Objects.requireNonNull(node, "node");
        final int order = this.entries.orderOf(node);
        // Values enter only through put or computeIfAbsent with the map's value type.
        return order == IdentityTable.ABSENT ? null : (V) this.entries.valueAt(order);
    }

    /**
     * Associates a non-null value with an identity key.
     *
     * <p>Replacement retains the key's original insertion position.
     *
     * @param node the identity key
     * @param value the non-null value
     * @return the previous value, or {@code null} for a new key
     * @throws NullPointerException if {@code node} or {@code value} is {@code null}
     * @throws IllegalStateException if the map is frozen
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public V put(@NotNull final K node, @NotNull final V value) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(value, "value");
        this.requireMutable();
        final int order = this.entries.orderOf(node);
        final V previous = order == IdentityTable.ABSENT ? null : (V) this.entries.valueAt(order);
        this.entries.add(node, value);
        this.modCount++;
        return previous;
    }

    /**
     * Returns an existing value or computes and inserts one for an absent identity key.
     *
     * <p>The function is called at most once and must not modify the map. If it does, the function's map state remains,
     * the computed value is discarded and {@link ConcurrentModificationException} is thrown.
     *
     * @param node the identity key
     * @param function the value function for an absent key
     * @return the existing or newly computed non-null value
     * @throws NullPointerException if {@code node} or {@code function} is {@code null}, or the function returns null
     * @throws IllegalStateException if the map is frozen and {@code node} is absent
     * @throws ConcurrentModificationException if the function modifies the map
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public V computeIfAbsent(@NotNull final K node,
            @NotNull final Function<? super K, ? extends V> function) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(function, "function");
        final int existing = this.entries.orderOf(node);
        if (existing != IdentityTable.ABSENT) {
            // NodeMap never stores null values.
            return (V) this.entries.valueAt(existing);
        }
        this.requireMutable();
        final int expectedModCount = this.modCount;
        final V value = function.apply(node);
        if (this.modCount != expectedModCount) {
            throw new ConcurrentModificationException("the node map was modified while computing a value");
        }
        if (value == null) {
            throw new NullPointerException(
                    "function returned null for a key of type " + node.getClass().getName());
        }
        this.entries.add(node, value);
        this.modCount++;
        return value;
    }

    /**
     * Removes an identity key and its value.
     *
     * <p>Reinserting the same key later places it at the end of insertion order.
     *
     * @param node the identity key
     * @return the removed value, or {@code null} when the key was absent
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalStateException if the map is frozen
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public V remove(@NotNull final K node) {
        Objects.requireNonNull(node, "node");
        this.requireMutable();
        final int order = this.entries.orderOf(node);
        if (order == IdentityTable.ABSENT) {
            return null;
        }
        // NodeMap never stores null values.
        final V previous = (V) this.entries.valueAt(order);
        this.entries.remove(node);
        this.modCount++;
        if ((long) this.entries.size() * 2L < this.entries.entryCount()) {
            this.entries.compact();
        }
        return previous;
    }

    /**
     * Reports whether an identical key is present.
     *
     * @param node the identity key
     * @return {@code true} when the key has a live entry
     * @throws NullPointerException if {@code node} is {@code null}
     */
    public boolean containsKey(@NotNull final K node) {
        Objects.requireNonNull(node, "node");
        return this.entries.orderOf(node) != IdentityTable.ABSENT;
    }

    /**
     * Returns the live entry count.
     *
     * @return the number of identity keys
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.entries.size();
    }

    /**
     * Reports whether no key is present.
     *
     * @return {@code true} when {@link #size()} is zero
     */
    public boolean isEmpty() {
        return this.entries.size() == 0;
    }

    /**
     * Invokes an action for live entries in insertion order.
     *
     * @param action the action receiving each identity key and value
     * @throws NullPointerException if {@code action} is {@code null}
     * @throws ConcurrentModificationException if {@code action} modifies the map
     */
    @SuppressWarnings("unchecked")
    public void forEach(@NotNull final BiConsumer<? super K, ? super V> action) {
        Objects.requireNonNull(action, "action");
        final int expectedModCount = this.modCount;
        for (int order = 0; order < this.entries.entryCount(); order++) {
            final Object key = this.entries.keyAt(order);
            if (key != null) {
                // Both parallel values were inserted through the map's typed API.
                action.accept((K) key, (V) this.entries.valueAt(order));
                if (this.modCount != expectedModCount) {
                    throw new ConcurrentModificationException("the node map was modified during iteration");
                }
            }
        }
    }

    /**
     * Copies identity keys in insertion order.
     *
     * @return an immutable snapshot unaffected by later mutation
     */
    @NotNull
    @Unmodifiable
    @SuppressWarnings("unchecked")
    public List<K> keys() {
        final List<K> result = new ArrayList<>(this.entries.size());
        for (int order = 0; order < this.entries.entryCount(); order++) {
            final Object key = this.entries.keyAt(order);
            if (key != null) {
                // Keys enter only through the map's typed API.
                result.add((K) key);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns a new compact immutable snapshot.
     *
     * @return a distinct frozen map with the same live entries and order
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public NodeMap<K, V> freeze() {
        return new NodeMap<>(this.entries.compacted(), true);
    }

    /**
     * Reports whether mutation is disabled.
     *
     * @return {@code true} for an immutable snapshot
     */
    public boolean isFrozen() {
        return this.frozen;
    }

    /**
     * Returns a bounded state summary without converting keys or values.
     *
     * @return the live size and frozen state
     */
    @NotNull
    @Override
    public String toString() {
        return "NodeMap[size=" + this.entries.size() + ", frozen=" + this.frozen + "]";
    }

    /**
     * Rejects every state-changing operation on an immutable snapshot.
     *
     * @throws IllegalStateException if the map is frozen
     */
    private void requireMutable() {
        if (this.frozen) {
            throw new IllegalStateException("the node map is frozen");
        }
    }
}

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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Stores non-null memo values under either identity or value equality.
 *
 * <p>The identity regime delegates probing and insertion order to {@link IdentityTable}. The value regime uses a
 * linked map so promotion of circular approximations has the same deterministic order in both regimes. Instances are
 * mutable and confined to their owning attribute.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoTable {

    /**
     * Selects identity rather than {@link Object#equals(Object)} key comparison.
     */
    private final boolean identityKeyed;

    /**
     * Holds identity-keyed entries when that regime is selected.
     */
    @Nullable
    private IdentityTable identityEntries;

    /**
     * Holds value-keyed entries when that regime is selected.
     */
    @Nullable
    private final LinkedHashMap<Object, Object> valueEntries;

    /**
     * Creates an empty table in one key regime.
     *
     * @param identityKeyed whether keys compare by identity
     */
    private MemoTable(final boolean identityKeyed) {
        this.identityKeyed = identityKeyed;
        this.identityEntries = identityKeyed ? new IdentityTable(0) : null;
        this.valueEntries = identityKeyed ? null : new LinkedHashMap<>();
    }

    /**
     * Creates an empty identity-keyed table.
     *
     * @return a new identity-keyed table
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static MemoTable identity() {
        return new MemoTable(true);
    }

    /**
     * Creates an empty value-keyed table.
     *
     * @return a new value-keyed table
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static MemoTable byValue() {
        return new MemoTable(false);
    }

    /**
     * Reports the selected key relation.
     *
     * @return {@code true} for identity comparison and {@code false} for value equality
     */
    @Contract(pure = true)
    boolean identityKeyed() {
        return this.identityKeyed;
    }

    /**
     * Returns a value for an equivalent key.
     *
     * @param key the key to find
     * @return the associated value, or {@code null} when absent
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    Object get(@NotNull final Object key) {
        Objects.requireNonNull(key, "key");
        if (this.identityKeyed) {
            final IdentityTable entries = this.identityEntries();
            final int order = entries.orderOf(key);
            return order == IdentityTable.ABSENT ? null : entries.valueAt(order);
        }
        return this.valueEntries().get(key);
    }

    /**
     * Reports whether an equivalent key has a live entry.
     *
     * @param key the key to find
     * @return {@code true} when the key is present
     * @throws NullPointerException if {@code key} is {@code null}
     */
    boolean containsKey(@NotNull final Object key) {
        Objects.requireNonNull(key, "key");
        return this.identityKeyed
                ? this.identityEntries().orderOf(key) != IdentityTable.ABSENT
                : this.valueEntries().containsKey(key);
    }

    /**
     * Inserts or replaces a non-null value.
     *
     * <p>Replacement preserves insertion order. Removing and reinserting a key appends it.
     *
     * @param key the key to associate
     * @param value the non-null memo value
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     */
    void put(@NotNull final Object key, @NotNull final Object value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (this.identityKeyed) {
            this.identityEntries().add(key, value);
        } else {
            this.valueEntries().put(key, value);
        }
    }

    /**
     * Removes an equivalent key when present.
     *
     * <p>The identity representation compacts when removed insertion slots outnumber live entries, keeping repeated
     * failed evaluations from growing its ordered storage without bound.
     *
     * @param key the key to remove
     * @throws NullPointerException if {@code key} is {@code null}
     */
    void remove(@NotNull final Object key) {
        Objects.requireNonNull(key, "key");
        if (this.identityKeyed) {
            final IdentityTable entries = this.identityEntries();
            if (entries.remove(key) && (long) entries.size() * 2L < entries.entryCount()) {
                entries.compact();
            }
        } else {
            this.valueEntries().remove(key);
        }
    }

    /**
     * Returns the live entry count.
     *
     * @return the number of memoized keys
     */
    int size() {
        return this.identityKeyed ? this.identityEntries().size() : this.valueEntries().size();
    }

    /**
     * Returns the number of retained insertion slots.
     *
     * <p>Identity tables include removed slots until compaction. Value-keyed tables have no removed slots, so their
     * count equals {@link #size()}.
     *
     * @return the storage entry count
     */
    int entryCount() {
        return this.identityKeyed ? this.identityEntries().entryCount() : this.valueEntries().size();
    }

    /**
     * Removes every entry while retaining the selected key regime.
     */
    void clear() {
        if (this.identityKeyed) {
            this.identityEntries = new IdentityTable(0);
        } else {
            this.valueEntries().clear();
        }
    }

    /**
     * Visits live entries in insertion order.
     *
     * @param action the callback receiving key and value
     * @throws NullPointerException if {@code action} is {@code null}
     */
    void forEach(@NotNull final BiConsumer<Object, Object> action) {
        Objects.requireNonNull(action, "action");
        if (this.identityKeyed) {
            final IdentityTable entries = this.identityEntries();
            for (int order = 0; order < entries.entryCount(); order++) {
                final Object key = entries.keyAt(order);
                if (key != null) {
                    action.accept(key, Objects.requireNonNull(entries.valueAt(order), "identity table value"));
                }
            }
        } else {
            for (final Map.Entry<Object, Object> entry : this.valueEntries().entrySet()) {
                action.accept(entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * Returns the storage selected for identity keys.
     *
     * @return the non-null identity table
     * @throws IllegalStateException if called for a value-keyed table
     */
    @NotNull
    private IdentityTable identityEntries() {
        final IdentityTable entries = this.identityEntries;
        if (entries == null) {
            throw new IllegalStateException("value-keyed memo table has no identity storage");
        }
        return entries;
    }

    /**
     * Returns the storage selected for value keys.
     *
     * @return the non-null linked map
     * @throws IllegalStateException if called for an identity-keyed table
     */
    @NotNull
    private Map<Object, Object> valueEntries() {
        final LinkedHashMap<Object, Object> entries = this.valueEntries;
        if (entries == null) {
            throw new IllegalStateException("identity-keyed memo table has no value storage");
        }
        return entries;
    }
}

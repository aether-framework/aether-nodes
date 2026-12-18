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

package de.splatgames.aether.nodes.ide;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Stores immutable language settings under dotted textual keys.
 *
 * <p>Keys are non-empty, have no leading or trailing dot and contain no empty segment. Values may be empty. Entries are
 * copied into natural key order, which is also their deterministic iteration order. Equality decides whether applying
 * settings advances an analysis host revision.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Neither the input map nor a mutable view is retained.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IdeInputs#SETTINGS
 */
public final class IdeSettings {

    /**
     * Shared empty settings value.
     */
    @NotNull
    private static final IdeSettings EMPTY = new IdeSettings(new TreeMap<>());

    /**
     * Entries in stable natural key order.
     */
    @NotNull
    private final SortedMap<String, String> values;

    /**
     * Stores a validated sorted snapshot.
     *
     * @param values the owned validated sorted map
     */
    private IdeSettings(@NotNull final SortedMap<String, String> values) {
        this.values = Collections.unmodifiableSortedMap(values);
    }

    /**
     * Returns the shared settings value with no entries.
     *
     * @return the immutable empty settings
     */
    @NotNull
    @Contract(pure = true)
    public static IdeSettings empty() {
        return EMPTY;
    }

    /**
     * Copies and validates settings entries.
     *
     * @param values the settings to copy
     * @return a new immutable settings value in natural key order
     * @throws NullPointerException if {@code values}, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key is empty, starts or ends with a dot, or contains two adjacent dots
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static IdeSettings of(@NotNull final Map<String, String> values) {
        Objects.requireNonNull(values, "values");
        final TreeMap<String, String> copy = new TreeMap<>();
        for (final Map.Entry<String, String> entry : values.entrySet()) {
            final String key = Objects.requireNonNull(entry.getKey(), "key");
            final String value = Objects.requireNonNull(entry.getValue(), "values[" + key + "]");
            validateKey(key);
            copy.put(key, value);
        }
        return new IdeSettings(copy);
    }

    /**
     * Validates one dotted settings key.
     *
     * @param key the non-null key to validate
     * @throws IllegalArgumentException if the key shape is invalid
     */
    private static void validateKey(@NotNull final String key) {
        if (key.isEmpty() || key.startsWith(".") || key.endsWith(".") || key.contains("..")) {
            throw new IllegalArgumentException("invalid settings key: " + key);
        }
    }

    /**
     * Finds a setting by exact key.
     *
     * @param key the exact case-sensitive key
     * @return the stored value, including an empty string, or {@code null} when absent
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String find(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.values.get(key);
    }

    /**
     * Returns all settings in natural key order.
     *
     * @return an unmodifiable sorted view of the immutable entries
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public SortedMap<String, @NotNull String> values() {
        return this.values;
    }

    /**
     * Compares the complete sorted settings mapping.
     *
     * @param object the value to compare
     * @return {@code true} when every key and value is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof IdeSettings other && this.values.equals(other.values));
    }

    /**
     * Hashes keys and values separately in sorted order.
     *
     * @return a deterministic order-sensitive settings hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int hash = 1;
        for (final Map.Entry<String, String> entry : this.values.entrySet()) {
            hash = 31 * hash + entry.getKey().hashCode();
            hash = 31 * hash + entry.getValue().hashCode();
        }
        return hash;
    }

    /**
     * Returns a bounded description without setting contents.
     *
     * @return the number of settings entries
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "IdeSettings[size=" + this.values.size() + "]";
    }
}

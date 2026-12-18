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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Represents a configuration table with exact, unique keys and provenance-bearing entries.
 *
 * <p>Insertion order is retained for presentation and flattening, but structural equality, sameness, and hashing ignore
 * entry order. Equality includes key and value sites; {@link #sameAs(ConfigValue)} ignores them. Keys use exact
 * {@link String#equals(Object)} identity here and are not normalized.
 *
 * <p>The following compiled example shows order-independent table equality.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configTable :
 * final TableValue server = TableValue.builder()
 *         .put("host", StringValue.of("localhost"))
 *         .put("port", IntegerValue.of(8080))
 *         .build();
 * final TableValue reordered = TableValue.builder()
 *         .put("port", IntegerValue.of(8080))
 *         .put("host", StringValue.of("localhost"))
 *         .build();
 * // server.equals(reordered) -> true
 * // server.get("port")       -> IntegerValue[value=8080]
 * }
 * <!-- @formatter:on -->
 *
 * <p>The input list is copied and the component list is unmodifiable. Values are immutable and thread-safe. Equality
 * and
 * sameness take linear space and {@code O(k log k)} time per table to sort keys; hashing is iterative and linear. These
 * walks inspect values already held by the caller and therefore have no cancellation overload.
 *
 * @param entries the insertion-ordered entries with unique non-empty exact keys
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Entry
 * @see Builder
 */
public record TableValue(@NotNull @Unmodifiable List<Entry> entries) implements ConfigValue {

    /**
     * Copies, validates, and creates a table value.
     *
     * <p>The constructor takes an insertion-order snapshot before checking keys, so validation always applies to the
     * entries stored by the value.
     *
     * @throws NullPointerException if {@code entries} or one of its elements is {@code null}
     * @throws IllegalArgumentException if two entries have the same exact key
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TableValue {
        Objects.requireNonNull(entries, "entries");
        final List<Entry> copiedEntries = new ArrayList<>(entries);
        final Set<String> keys = new HashSet<>();
        int index = 0;
        for (final Entry entry : copiedEntries) {
            final Entry checked = Objects.requireNonNull(entry, "entries[" + index + "]");
            if (!keys.add(checked.key)) {
                throw new IllegalArgumentException("duplicate table key \"" + checked.key + "\"");
            }
            index++;
        }
        entries = List.copyOf(copiedEntries);
    }

    /**
     * Finds a value by exact key using a linear scan.
     *
     * @param key the exact, case-sensitive key to find
     * @return the matching value, or {@code null} when the key is absent
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public ConfigValue get(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        for (final Entry entry : this.entries) {
            if (entry.key.equals(key)) {
                return entry.value;
            }
        }
        return null;
    }

    /**
     * Creates an empty, single-thread-confined table builder.
     *
     * @return a new builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the built-in table type name.
     *
     * @return {@code table}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "table";
    }

    /**
     * Compares exact keys and nested values while ignoring entry order and provenance sites.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} has the same exact keys and site-independent values
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        return ValueEquality.same(this, Objects.requireNonNull(other, "other"));
    }

    /**
     * Compares exact keys, nested values, and sites without recursive Java calls or insertion-order sensitivity.
     *
     * @param other the candidate value
     * @return {@code true} when {@code other} is a structurally equal table
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final TableValue table && ValueEquality.equal(this, table);
    }

    /**
     * Returns an insertion-order-independent structural hash computed iteratively.
     *
     * @return the deterministic structural hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return ValueEquality.hash(this);
    }

    /**
     * Returns a bounded rendering that does not traverse entry values.
     *
     * @return text in the form {@code TableValue[size=2]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "TableValue[size=" + this.entries.size() + "]";
    }

    /**
     * Associates an exact table key with a value and optional key and value source sites.
     *
     * <p>The key must not be empty. Values are immutable and thread-safe. Record equality includes all four components
     * and delegates nested value equality to its iterative implementation.
     *
     * @param key the non-empty exact key
     * @param value the non-null entry value
     * @param keySite the key source site, or {@code null}
     * @param valueSite the value source site, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TableValue
     */
    public record Entry(@NotNull String key,
            @NotNull ConfigValue value,
            @Nullable Span keySite,
            @Nullable Span valueSite
    ) {

        /**
         * Validates and creates a table entry.
         *
         * @throws NullPointerException if {@code key} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code key} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("table keys are not empty");
            }
        }

        /**
         * Compares the key, value, and source sites carried by two entries.
         *
         * @param other the candidate value
         * @return {@code true} when every entry component is structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof final Entry entry
                    && this.key.equals(entry.key)
                    && this.value.equals(entry.value)
                    && Objects.equals(this.keySite, entry.keySite)
                    && Objects.equals(this.valueSite, entry.valueSite);
        }

        /**
         * Returns a deterministic hash that remains structural for arbitrarily nested values.
         *
         * @return the key, value, and site hash
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            int result = this.key.hashCode();
            result = 31 * result + ValueEquality.hash(this.value);
            result = 31 * result + Objects.hashCode(this.keySite);
            return 31 * result + Objects.hashCode(this.valueSite);
        }
    }

    /**
     * Accumulates unique entries in insertion order before producing immutable tables.
     *
     * <p>The builder is confined to one thread. Duplicate and empty keys are rejected by {@code put}, so {@link
     * #build()}
     * only copies accumulated entries. Building repeatedly returns distinct equal values, and later puts cannot affect
     * an earlier result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TableValue
     */
    public static final class Builder {

        /**
         * Entries accumulated in insertion order.
         */
        @NotNull
        private final List<Entry> entries = new ArrayList<>();

        /**
         * Exact keys used only for fail-fast duplicate lookup and never for output iteration.
         */
        @NotNull
        private final Set<String> keys = new HashSet<>();

        /**
         * Creates an empty builder for {@link TableValue#builder()}.
         */
        private Builder() {
        }

        /**
         * Adds an entry without source sites.
         *
         * @param key the non-empty exact key
         * @param value the non-null value
         * @return this builder
         * @throws NullPointerException if {@code key} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code key} is empty or already present
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder put(@NotNull final String key, @NotNull final ConfigValue value) {
            return this.put(key, value, null, null);
        }

        /**
         * Adds an entry with optional key and value source sites.
         *
         * @param key the non-empty exact key
         * @param value the non-null value
         * @param keySite the key source site, or {@code null}
         * @param valueSite the value source site, or {@code null}
         * @return this builder
         * @throws NullPointerException if {@code key} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code key} is empty or already present
         */
        @Contract("_, _, _, _ -> this")
        @NotNull
        public Builder put(@NotNull final String key,
                @NotNull final ConfigValue value,
                @Nullable final Span keySite,
                @Nullable final Span valueSite
        ) {
            final Entry entry = new Entry(key, value, keySite, valueSite);
            if (!this.keys.add(key)) {
                throw new IllegalArgumentException("duplicate table key \"" + key + "\"");
            }
            this.entries.add(entry);
            return this;
        }

        /**
         * Copies the accumulated entries into a new immutable table.
         *
         * @return a new table value
         */
        @CheckReturnValue
        @Contract("-> new")
        @NotNull
        public TableValue build() {
            return new TableValue(this.entries);
        }
    }
}

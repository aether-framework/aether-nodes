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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Describes declared keys, declared sub-tables, and optional additional keys for one configuration table.
 *
 * <p>Names are retained exactly as declared and queries use exact {@link String#equals(Object)} matching. A containing
 * {@link ConfigSchema} applies its normalizer only while matching configuration paths. Key and sub-table declarations
 * share one namespace and retain declaration order. Keys may be required, defaulted, deprecated, and documented through
 * {@link KeyOption}; declared sub-tables carry no key options in this release.
 *
 * <p>A table schema has depth one plus the greatest depth of a key type, sub-table, or additional-key type. Empty
 * tables have depth one. Construction rejects a depth above 64, bounding framework composition through
 * {@link ValueType#check}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable, reusable snapshot builders confined to one thread.
 * Equality intentionally retains object identity because schemas may hold user implementations whose equality has no
 * framework meaning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigSchema
 * @see ValueTypes#table(TableSchema)
 */
public final class TableSchema {

    /**
     * Maximum permitted schema-node depth.
     */
    static final int MAX_DEPTH = 64;

    /**
     * Declarations in source order.
     */
    @NotNull
    private final List<Entry> entries;

    /**
     * Exact-name declaration index used only for lookup.
     */
    @NotNull
    private final Map<String, Entry> entriesByName;

    /**
     * Exact declared names in declaration order.
     */
    @NotNull
    private final List<String> keyNames;

    /**
     * Type accepted for undeclared names, or {@code null}.
     */
    @Nullable
    private final ValueType additionalKeys;

    /**
     * Precomputed schema-node depth.
     */
    private final int depth;

    /**
     * Copies validated declarations and computes immutable exact-name indexes.
     *
     * @param entries declarations in source order
     * @param additionalKeys additional-key type, or {@code null}
     * @throws IllegalArgumentException if the resulting schema exceeds the depth limit
     */
    private TableSchema(@NotNull final List<Entry> entries, @Nullable final ValueType additionalKeys) {
        this.entries = List.copyOf(entries);
        final Map<String, Entry> byName = new LinkedHashMap<>();
        final List<String> names = new ArrayList<>(entries.size());
        int maximumChildDepth = 0;
        for (final Entry entry : this.entries) {
            byName.put(entry.name(), entry);
            names.add(entry.name());
            maximumChildDepth = Math.max(maximumChildDepth, entry.depth());
        }
        if (additionalKeys != null) {
            maximumChildDepth = Math.max(maximumChildDepth, typeDepth(additionalKeys));
        }
        this.depth = 1 + maximumChildDepth;
        requireDepth(this.depth);
        this.entriesByName = Map.copyOf(byName);
        this.keyNames = List.copyOf(names);
        this.additionalKeys = additionalKeys;
    }

    /**
     * Starts an empty reusable table-schema builder.
     *
     * @return a new single-thread-confined builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns declared key and sub-table names in declaration order.
     *
     * @return the immutable exact-name list
     */
    @NotNull
    public @Unmodifiable List<String> keyNames() {
        return this.keyNames;
    }

    /**
     * Finds the value type of an exactly named key declaration.
     *
     * @param name the exact declared name
     * @return the key's type, or {@code null} for a sub-table or unknown name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public ValueType keyType(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry == null ? null : entry.type();
    }

    /**
     * Finds an exactly named sub-table declared through {@link Builder#table(String, Consumer)}.
     *
     * @param name the exact declared name
     * @return the nested table schema, or {@code null} for a key or unknown name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public TableSchema table(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry == null ? null : entry.table();
    }

    /**
     * Returns the type accepted for names without a declaration.
     *
     * @return the additional-key type, or {@code null} when undeclared keys are not accepted
     */
    @Nullable
    public ValueType additionalKeys() {
        return this.additionalKeys;
    }

    /**
     * Reports whether an exactly named key carries a required option.
     *
     * @param name the exact declared name
     * @return {@code true} only for a required key declaration
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean isRequired(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry != null && entry.required();
    }

    /**
     * Returns the schema default of an exactly named key.
     *
     * @param name the exact declared name
     * @return the immutable default value, or {@code null} when absent or not a key
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public ConfigValue defaultValue(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry == null ? null : entry.defaultValue();
    }

    /**
     * Reports whether an exactly named key is deprecated.
     *
     * @param name the exact declared name
     * @return {@code true} only for a deprecated key declaration
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean isDeprecated(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry != null && entry.deprecated();
    }

    /**
     * Returns the replacement path of an exactly named deprecated key.
     *
     * @param name the exact declared name
     * @return replacement path text, or {@code null} when absent, unknown, or not deprecated
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public String replacement(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry == null ? null : entry.replacement();
    }

    /**
     * Returns documentation associated with an exactly named key.
     *
     * @param name the exact declared name
     * @return documentation text, or {@code null} when absent or not a key
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public String documentation(@NotNull final String name) {
        final Entry entry = this.entriesByName.get(Objects.requireNonNull(name, "name"));
        return entry == null ? null : entry.documentation();
    }

    /**
     * Returns declarations for package-local indexing and validation.
     *
     * @return the immutable declaration list
     */
    @NotNull
    @Unmodifiable
    List<Entry> entries() {
        return this.entries;
    }

    /**
     * Returns the exact-name declaration for internal static traversal.
     *
     * @param name exact declaration spelling
     * @return the declaration, or {@code null}
     */
    @Nullable
    Entry entry(@NotNull final String name) {
        return this.entriesByName.get(name);
    }

    /**
     * Returns the precomputed schema-node depth.
     *
     * @return a value from one through 64
     */
    int depth() {
        return this.depth;
    }

    /**
     * Returns a bounded declaration-name summary.
     *
     * @return text such as {@code TableSchema[host, port]} with at most eight names
     */
    @Override
    @NotNull
    public String toString() {
        final StringBuilder result = new StringBuilder("TableSchema[");
        final int shown = Math.min(this.keyNames.size(), 8);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append(", ");
            }
            result.append(this.keyNames.get(index));
        }
        if (this.keyNames.size() > shown) {
            result.append(", ...");
        }
        return result.append(']').toString();
    }

    /**
     * Returns one type's framework-known depth or one for a user implementation.
     *
     * @param type the value type
     * @return its schema-node depth
     */
    private static int typeDepth(@NotNull final ValueType type) {
        return type instanceof final BuiltinType builtin ? builtin.depth() : 1;
    }

    /**
     * Rejects a schema-node depth beyond the fixed composition bound.
     *
     * @param depth candidate depth
     * @throws IllegalArgumentException if {@code depth} exceeds 64
     */
    static void requireDepth(final int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("schema nesting exceeds 64 levels");
        }
    }

    /**
     * Accumulates exact key and sub-table declarations before producing immutable snapshots.
     *
     * <p>The builder is confined to one thread and remains reusable after {@link #build()}. Nested table callbacks run
     * synchronously against a fresh builder; retaining that builder cannot alter the declaration added to its parent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see TableSchema#builder()
     */
    public static final class Builder {

        /**
         * Declarations accumulated in insertion order.
         */
        @NotNull
        private final List<Entry> entries = new ArrayList<>();

        /**
         * Exact names used only for duplicate detection.
         */
        @NotNull
        private final Map<String, Boolean> names = new LinkedHashMap<>();

        /**
         * Additional-key type, or {@code null}.
         */
        @Nullable
        private ValueType additionalKeys;

        /**
         * Whether the additional-key slot has already been declared.
         */
        private boolean hasAdditionalKeys;

        /**
         * Creates an empty builder for {@link TableSchema#builder()}.
         */
        private Builder() {
        }

        /**
         * Adds one typed key with distinct option kinds.
         *
         * <p>The options array is copied before its elements are validated. Required and default options may be
         * combined.
         *
         * @param name the non-empty exact declaration name
         * @param type the value type
         * @param options zero or more distinct option kinds
         * @return this builder
         * @throws NullPointerException if an argument, the options array, or an option is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or already declared, or an option kind repeats
         */
        @Contract("_, _, _ -> this")
        @NotNull
        public Builder key(@NotNull final String name,
                @NotNull final ValueType type,
                @NotNull final KeyOption... options
        ) {
            final String checkedName = requireNewName(name);
            final ValueType checkedType = Objects.requireNonNull(type, "type");
            requireDescription(checkedType, "type");
            Objects.requireNonNull(options, "options");
            final KeyOption[] copiedOptions = options.clone();
            final EnumSet<KeyOption.Kind> kinds = EnumSet.noneOf(KeyOption.Kind.class);
            boolean required = false;
            ConfigValue defaultValue = null;
            boolean deprecated = false;
            String replacement = null;
            String documentation = null;
            for (int index = 0; index < copiedOptions.length; index++) {
                final KeyOption option = Objects.requireNonNull(copiedOptions[index], "options[" + index + "]");
                if (!kinds.add(option.kind())) {
                    throw new IllegalArgumentException(
                            "option " + option.kind().name().toLowerCase(java.util.Locale.ROOT)
                                    + " already declared for key " + checkedName);
                }
                switch (option.kind()) {
                    case REQUIRED -> required = true;
                    case DEFAULT_VALUE -> defaultValue = option.value();
                    case DEPRECATED -> {
                        deprecated = true;
                        replacement = option.text();
                    }
                    case DOCUMENTATION -> documentation = option.text();
                }
            }
            this.entries.add(Entry.key(
                    checkedName, checkedType, required, defaultValue, deprecated, replacement, documentation));
            this.names.put(checkedName, Boolean.TRUE);
            return this;
        }

        /**
         * Adds one declared sub-table built immediately by a synchronous callback.
         *
         * <p>If the callback or nested build throws, no declaration is added. The name is reserved while the callback
         * runs, so a re-entrant operation cannot declare the pending name. The nested builder is snapshotted before
         * insertion, so later mutation through an escaped reference cannot affect the parent.
         *
         * @param name the non-empty exact declaration name
         * @param body the nested table declaration callback
         * @return this builder
         * @throws NullPointerException if {@code name} or {@code body} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or already declared, or nesting exceeds 64 levels
         * @throws RuntimeException if {@code body} throws
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder table(@NotNull final String name, @NotNull final Consumer<? super Builder> body) {
            final String checkedName = requireNewName(name);
            Objects.requireNonNull(body, "body");
            this.names.put(checkedName, Boolean.TRUE);
            try {
                final Builder nestedBuilder = new Builder();
                body.accept(nestedBuilder);
                final TableSchema nested = nestedBuilder.build();
                requireDepth(1 + nested.depth());
                this.entries.add(Entry.table(checkedName, nested));
                return this;
            } catch (final RuntimeException | Error exception) {
                this.names.remove(checkedName);
                throw exception;
            }
        }

        /**
         * Accepts undeclared names using one value type.
         *
         * @param type the additional-key value type
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if additional keys were already declared
         */
        @Contract("_ -> this")
        @NotNull
        public Builder additionalKeys(@NotNull final ValueType type) {
            Objects.requireNonNull(type, "type");
            requireDescription(type, "type");
            if (this.hasAdditionalKeys) {
                throw new IllegalArgumentException("additional keys already declared");
            }
            this.additionalKeys = type;
            this.hasAdditionalKeys = true;
            return this;
        }

        /**
         * Copies current declarations into a new immutable table schema.
         *
         * @return a new schema snapshot
         * @throws IllegalArgumentException if the resulting schema exceeds 64 levels
         */
        @CheckReturnValue
        @Contract("-> new")
        @NotNull
        public TableSchema build() {
            return new TableSchema(this.entries, this.additionalKeys);
        }

        /**
         * Enforces the one-line description contract at schema construction.
         *
         * @param type value type
         * @param name public parameter name
         * @throws NullPointerException if the implementation returns {@code null}
         * @throws IllegalArgumentException if the description contains a line terminator
         */
        private static void requireDescription(@NotNull final ValueType type, @NotNull final String name) {
            final String description = Objects.requireNonNull(type.describe(), name + ".describe()");
            if (description.indexOf('\n') >= 0 || description.indexOf('\r') >= 0) {
                throw new IllegalArgumentException(name + " description must be one line");
            }
        }

        /**
         * Validates a name without mutating builder state.
         *
         * @param name candidate declaration name
         * @return the validated name
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or already declared
         */
        @NotNull
        private String requireNewName(@NotNull final String name) {
            Objects.requireNonNull(name, "name");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("schema key name is empty");
            }
            if (this.names.containsKey(name)) {
                throw new IllegalArgumentException("schema name already declared: " + name);
            }
            return name;
        }
    }

    /**
     * Stores one immutable key or sub-table declaration and its pre-decoded options.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Entry {

        /**
         * Exact declaration name.
         */
        @NotNull
        private final String name;

        /**
         * Key value type, or {@code null} for a sub-table.
         */
        @Nullable
        private final ValueType type;

        /**
         * Declared sub-table, or {@code null} for a key.
         */
        @Nullable
        private final TableSchema table;

        /**
         * Whether the key is required.
         */
        private final boolean required;

        /**
         * Key default, or {@code null}.
         */
        @Nullable
        private final ConfigValue defaultValue;

        /**
         * Whether the key is deprecated.
         */
        private final boolean deprecated;

        /**
         * Deprecated replacement path, or {@code null}.
         */
        @Nullable
        private final String replacement;

        /**
         * User-facing key documentation, or {@code null}.
         */
        @Nullable
        private final String documentation;

        /**
         * Stores one already validated declaration.
         *
         * @param name exact declaration name
         * @param type key type, or {@code null}
         * @param table sub-table, or {@code null}
         * @param required required-key flag
         * @param defaultValue key default, or {@code null}
         * @param deprecated deprecation flag
         * @param replacement replacement path, or {@code null}
         * @param documentation documentation text, or {@code null}
         */
        private Entry(@NotNull final String name,
                @Nullable final ValueType type,
                @Nullable final TableSchema table,
                final boolean required,
                @Nullable final ConfigValue defaultValue,
                final boolean deprecated,
                @Nullable final String replacement,
                @Nullable final String documentation
        ) {
            this.name = name;
            this.type = type;
            this.table = table;
            this.required = required;
            this.defaultValue = defaultValue;
            this.deprecated = deprecated;
            this.replacement = replacement;
            this.documentation = documentation;
        }

        /**
         * Creates one key declaration.
         *
         * @param name exact name
         * @param type value type
         * @param required required flag
         * @param defaultValue default, or {@code null}
         * @param deprecated deprecated flag
         * @param replacement replacement, or {@code null}
         * @param documentation documentation, or {@code null}
         * @return a new immutable declaration
         */
        @NotNull
        private static Entry key(@NotNull final String name,
                @NotNull final ValueType type,
                final boolean required,
                @Nullable final ConfigValue defaultValue,
                final boolean deprecated,
                @Nullable final String replacement,
                @Nullable final String documentation
        ) {
            return new Entry(name, type, null, required, defaultValue, deprecated, replacement, documentation);
        }

        /**
         * Creates one sub-table declaration.
         *
         * @param name exact name
         * @param table nested schema
         * @return a new immutable declaration
         */
        @NotNull
        private static Entry table(@NotNull final String name, @NotNull final TableSchema table) {
            return new Entry(name, null, table, false, null, false, null, null);
        }

        /**
         * Returns the exact declaration name.
         *
         * @return the exact declaration name
         */
        @NotNull
        String name() {
            return this.name;
        }

        /**
         * Returns the declared key type.
         *
         * @return the key type, or {@code null}
         */
        @Nullable
        ValueType type() {
            return this.type;
        }

        /**
         * Returns the declared nested table.
         *
         * @return the nested table, or {@code null}
         */
        @Nullable
        TableSchema table() {
            return this.table;
        }

        /**
         * Reports whether the key is required.
         *
         * @return whether the key is required
         */
        boolean required() {
            return this.required;
        }

        /**
         * Returns the declared key default.
         *
         * @return the key default, or {@code null}
         */
        @Nullable
        ConfigValue defaultValue() {
            return this.defaultValue;
        }

        /**
         * Reports whether the key is deprecated.
         *
         * @return whether the key is deprecated
         */
        boolean deprecated() {
            return this.deprecated;
        }

        /**
         * Returns the deprecated replacement path.
         *
         * @return the replacement path, or {@code null}
         */
        @Nullable
        String replacement() {
            return this.replacement;
        }

        /**
         * Returns the key documentation text.
         *
         * @return the documentation text, or {@code null}
         */
        @Nullable
        String documentation() {
            return this.documentation;
        }

        /**
         * Returns this declaration's child depth.
         *
         * @return nested table or value-type depth
         */
        int depth() {
            return this.table == null ? typeDepth(Objects.requireNonNull(this.type)) : this.table.depth();
        }
    }
}

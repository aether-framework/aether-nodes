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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.Priority;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Validates immutable resolved configuration against one application-defined table schema.
 *
 * <h2>Usage</h2>
 * A schema declares expected values and ordinary definitions that an application may add before resolution. Validation
 * never rewrites or coerces values.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configSchema :
 * final ConfigSchema schema = ConfigSchema.builder()
 *         .table("server", table -> table
 *                 .key("host", ValueTypes.string(), KeyOption.required())
 *                 .key("port", ValueTypes.integer(1, 65_535), KeyOption.defaultValue(IntegerValue.of(8080))))
 *         .build();
 * final ResolvedConfig config = LayeredConfig.builder()
 *         .defineAll(schema.defaults())
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
 *         .build()
 *         .resolve()
 *         .configOrThrow();
 * final ValidationResult result = schema.validate(config);
 * // result.hasErrors()                 -> false
 * // config.integer("server", "port")   -> 8080
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The schema normalizer defaults to {@link KeyNormalizer#exact()}. Matching applies it once to each configuration
 * segment and once to every declared name. Keys inside a
 * {@link TableValue} first use the resolved configuration's normalizer, then the schema normalizer, while diagnostics
 * retain their original spelling. A custom normalizer must be deterministic,
 * thread-safe, and idempotent on segments already normalized by the
 * configuration. Two names of one statically reachable table that normalize alike
 * are rejected by {@link Builder#build()}; tables reachable only through user value types use deterministic
 * first-declaration matching
 * during each validation run.
 *
 * <p>Exhaustive validation reports undescribed paths as {@code AN1040}; partial validation preserves those paths in
 * {@link ValidationResult#remainder()} without that diagnostic. Missing required keys report {@code AN1041}, type
 * mismatches {@code AN1042}, invalid ranges {@code AN1043}, invalid choices {@code AN1044}, optionally reported unknown
 * values {@code AN1045}, deprecated keys {@code AN1046}, and list-size violations {@code AN1047}. Unknown keys inside a
 * table value report {@code AN1040} in both modes because one value cannot be divided into a remainder. A finite-choice
 * suggestion replaces a trusted value span; without one, validation emits equivalent help text instead.
 *
 * <p>Defaults use {@link Layer#SCHEMA_DEFAULTS}, {@link Priority#LOWEST}, and description {@code schema default}. They
 * are not applied automatically: callers pass {@link #defaults()} to
 * {@link LayeredConfig.Builder#defineAll(java.util.Collection)}.
 * A default is checked only after resolution. A required key is required even beneath an otherwise absent declared
 * sub-table; required keys below an additional table type are checked only for present dynamic instances.
 *
 * <p>Unknown-key replacement edits target {@link Definition#keySite()}. A configuration language records that site as
 * the span of the last path segment. Validation detects sites inherited while flattening a table and emits help instead
 * of an unsafe edit.
 *
 * <h2>Diagnostics and cancellation</h2>
 * Validation emits into a fork of a caller-owned {@link Diagnostics} collector and joins that fork on every path. The
 * returned diagnostic snapshot contains only the current call. Reporting policy may lower or suppress schema lints. The
 * four-argument overload polls cancellation initially and at intervals of at most 256 work units; it joins diagnostics
 * emitted so far and then propagates {@link de.splatgames.aether.nodes.control.CancelledException}. Exceptions from
 * user value types or normalizers also propagate unchanged after the join.
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe when supplied normalizers and value types satisfy their contracts. Builders
 * are reusable and confined to one thread. Validation state and lazily reached user-type indexes are per run. Work is
 * linear in resolved path segments, surviving markers, schema instances, and nested values, apart from the
 * {@code O(n log n)} remainder reconstruction. All framework walks other than bounded value-type composition are
 * iterative, and schema depth is at most 64.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TableSchema
 * @see ValidationResult
 */
public final class ConfigSchema {

    /**
     * Root table schema.
     */
    @NotNull
    private final TableSchema root;

    /**
     * Normalizer applied to schema names and configuration segments.
     */
    @NotNull
    private final KeyNormalizer normalizer;

    /**
     * Precomputed defaults in schema depth-first order.
     */
    @NotNull
    private final List<Definition> defaults;

    /**
     * Strict indexes for every table reachable through built-in types.
     */
    @NotNull
    private final IdentityHashMap<TableSchema, SchemaIndex> indexes;

    /**
     * Tables containing a required declaration at or below their static descendants.
     */
    @NotNull
    private final IdentityHashMap<TableSchema, Boolean> staticRequired;

    /**
     * Builds normalized indexes, required-declaration reachability, and defaults from one immutable root.
     *
     * @param root root table schema
     * @param normalizer schema key normalizer
     * @throws IllegalArgumentException if one table has normalized duplicate names
     * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
     */
    private ConfigSchema(@NotNull final TableSchema root, @NotNull final KeyNormalizer normalizer) {
        this.root = root;
        this.normalizer = normalizer;
        this.indexes = buildIndexes(root, normalizer);
        this.staticRequired = buildStaticPresence(root, TableSchema.Entry::required);
        this.defaults = buildDefaults(root, buildStaticPresence(root, entry -> entry.defaultValue() != null));
    }

    /**
     * Starts an empty reusable schema builder with exact name matching.
     *
     * @return a new single-thread-confined builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the root table schema.
     *
     * @return the immutable root declaration
     */
    @Contract(pure = true)
    @NotNull
    public TableSchema root() {
        return this.root;
    }

    /**
     * Returns the normalizer used to match declared names.
     *
     * @return the immutable or caller-supplied thread-safe normalizer
     */
    @Contract(pure = true)
    @NotNull
    public KeyNormalizer normalizer() {
        return this.normalizer;
    }

    /**
     * Returns ordinary low-priority definitions for every statically reachable declared key default.
     *
     * <p>Order is schema depth-first declaration order. A key's own default precedes defaults inside a directly
     * table-typed key. Because every default uses the same lowest priority, a nested default follows and wins over a
     * conflicting leaf in that key's table value. Defaults under lists, disjunction alternatives, and additional-key
     * types are not produced. The same immutable list instance is returned on every call.
     *
     * @return the shared immutable ordered definition list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Definition> defaults() {
        return this.defaults;
    }

    /**
     * Validates exhaustively with silent acceptance of unavailable values and an internally finished collector.
     *
     * @param config resolved configuration to validate
     * @return the immutable validation result
     * @throws NullPointerException if {@code config} is {@code null}
     * @throws RuntimeException if a user value type or normalizer throws
     */
    @NotNull
    public ValidationResult validate(@NotNull final ResolvedConfig config) {
        Objects.requireNonNull(config, "config");
        return this.validate(config, ValidationOptions.exhaustive());
    }

    /**
     * Validates with explicit options and an internally finished collector.
     *
     * @param config resolved configuration to validate
     * @param options validation behavior
     * @return a result containing the root collector's finished diagnostics
     * @throws NullPointerException if {@code config} or {@code options} is {@code null}
     * @throws RuntimeException if a user value type or normalizer throws
     */
    @NotNull
    public ValidationResult validate(@NotNull final ResolvedConfig config,
            @NotNull final ValidationOptions options
    ) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(options, "options");
        final Diagnostics diagnostics = Diagnostics.create();
        final ValidationResult child = this.validate(config, options, diagnostics, Cancellation.NONE);
        final DiagnosticList finished = diagnostics.finish();
        return new ValidationResult(finished, child.remainder(), child.checkedEntries());
    }

    /**
     * Validates through a fork of a caller-owned collector without external cancellation.
     *
     * @param config resolved configuration to validate
     * @param options validation behavior
     * @param diagnostics open caller-owned collector
     * @return a result whose diagnostic snapshot contains this call's emissions
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is not open
     * @throws RuntimeException if a user value type or normalizer throws
     */
    @NotNull
    public ValidationResult validate(@NotNull final ResolvedConfig config,
            @NotNull final ValidationOptions options,
            @NotNull final Diagnostics diagnostics
    ) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        return this.validate(config, options, diagnostics, Cancellation.NONE);
    }

    /**
     * Validates through a fork of a caller-owned collector with cooperative cancellation.
     *
     * <p>The fork is joined in every completion, cancellation, and exceptional path. Cancellation is not converted to a
     * result and propagates after diagnostics emitted so far have joined the caller.
     *
     * @param config resolved configuration to validate
     * @param options validation behavior
     * @param diagnostics open caller-owned collector
     * @param cancellation cooperative cancellation signal
     * @return a result whose diagnostic snapshot contains this call's emissions
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is not open
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws RuntimeException if a user value type or normalizer throws
     */
    @NotNull
    public ValidationResult validate(@NotNull final ResolvedConfig config,
            @NotNull final ValidationOptions options,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final Diagnostics fork = diagnostics.fork();
        try {
            final SchemaValidator validator = new SchemaValidator(
                    this, config, options, fork, cancellation);
            final ValidationResult result = validator.validate();
            return new ValidationResult(fork.snapshot(), result.remainder(), result.checkedEntries());
        } finally {
            diagnostics.join(fork);
        }
    }

    /**
     * Returns a bounded root-schema summary.
     *
     * @return text such as {@code ConfigSchema[TableSchema[host, port]]}
     */
    @Override
    @NotNull
    public String toString() {
        return "ConfigSchema[" + this.root + "]";
    }

    /**
     * Returns a prebuilt strict index or constructs one first-wins index for the current validation run.
     *
     * @param table table schema
     * @param dynamicIndexes per-run identity cache
     * @return the applicable normalized-name index
     */
    @NotNull
    SchemaIndex index(@NotNull final TableSchema table,
            @NotNull final IdentityHashMap<TableSchema, SchemaIndex> dynamicIndexes
    ) {
        final SchemaIndex strict = this.indexes.get(table);
        if (strict != null) {
            return strict;
        }
        SchemaIndex dynamic = dynamicIndexes.get(table);
        if (dynamic == null) {
            dynamic = SchemaIndex.lenient(table, this.normalizer);
            dynamicIndexes.put(table, dynamic);
        }
        return dynamic;
    }

    /**
     * Reports whether a table has a required declaration in its static subtree.
     *
     * @param table table schema reached through a declared table path
     * @return {@code true} when the table or a statically declared descendant has a required key
     */
    boolean hasStaticRequired(@NotNull final TableSchema table) {
        return Boolean.TRUE.equals(this.staticRequired.get(table));
    }

    /**
     * Returns a declaration's statically descended table schema.
     *
     * @param declaration key or sub-table declaration
     * @return nested table schema, or {@code null}
     */
    @Nullable
    static TableSchema staticDeclaredTable(@NotNull final TableSchema.Entry declaration) {
        if (declaration.table() != null) {
            return declaration.table();
        }
        if (declaration.type() instanceof final BuiltinType.TableType tableType) {
            return tableType.schema();
        }
        return null;
    }

    /**
     * Iteratively builds one strict normalized-name index per reachable table identity.
     *
     * @param root root schema
     * @param normalizer schema normalizer
     * @return the identity-keyed index map
     */
    @NotNull
    private static IdentityHashMap<TableSchema, SchemaIndex> buildIndexes(@NotNull final TableSchema root,
            @NotNull final KeyNormalizer normalizer
    ) {
        final IdentityHashMap<TableSchema, SchemaIndex> indexes = new IdentityHashMap<>();
        final Deque<TableReach> pending = new ArrayDeque<>();
        pending.push(new TableReach(root, null));
        while (!pending.isEmpty()) {
            final TableReach current = pending.pop();
            if (indexes.containsKey(current.table())) {
                continue;
            }
            final String pathText = current.path() == null ? "the top level" : current.path().toString();
            indexes.put(current.table(), SchemaIndex.strict(current.table(), normalizer, pathText));
            final List<TableReach> children = reachableChildren(current.table(), current.path());
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.push(children.get(index));
            }
        }
        return indexes;
    }

    /**
     * Collects table schemas directly reachable from one table through declarations and built-in composition.
     *
     * @param table source table
     * @param prefix first static path reaching the source table, or {@code null} for root
     * @return reachable tables in declaration and composition order
     */
    @NotNull
    private static List<TableReach> reachableChildren(@NotNull final TableSchema table,
            @Nullable final ConfigPath prefix
    ) {
        final List<TableReach> children = new ArrayList<>();
        for (final TableSchema.Entry entry : table.entries()) {
            final ConfigPath childPath = prefix == null ? ConfigPath.of(entry.name()) : prefix.child(entry.name());
            if (entry.table() != null) {
                children.add(new TableReach(entry.table(), childPath));
            } else {
                collectTypeTables(Objects.requireNonNull(entry.type()), childPath, children);
            }
        }
        if (table.additionalKeys() != null) {
            collectTypeTables(table.additionalKeys(), prefix, children);
        }
        return children;
    }

    /**
     * Iteratively collects tables nested in one built-in value type.
     *
     * @param type source value type
     * @param path first static path reaching the type, or {@code null}
     * @param target ordered destination
     */
    private static void collectTypeTables(@NotNull final ValueType type,
            @Nullable final ConfigPath path,
            @NotNull final List<TableReach> target
    ) {
        if (!(type instanceof BuiltinType)) {
            return;
        }
        final Deque<ValueType> pending = new ArrayDeque<>();
        pending.push(type);
        while (!pending.isEmpty()) {
            final ValueType current = pending.pop();
            if (current instanceof final BuiltinType.TableType tableType) {
                target.add(new TableReach(tableType.schema(), path));
            } else if (current instanceof final BuiltinType.ListType listType) {
                pending.push(listType.element());
            } else if (current instanceof final BuiltinType.AnyOfType anyOf) {
                final List<ValueType> alternatives = anyOf.alternatives();
                for (int index = alternatives.size() - 1; index >= 0; index--) {
                    pending.push(alternatives.get(index));
                }
            }
        }
    }

    /**
     * Iteratively identifies tables whose static subtree contains a selected declaration attribute.
     *
     * <p>Table schemas may be reused at many paths. This identity-based post-order walk visits each schema once, so
     * callers can skip expanding an optional shared subtree that has neither defaults nor required keys.
     *
     * @param root root table schema
     * @param selected reports whether one direct declaration has the selected attribute
     * @return identity map with one boolean for each statically reachable table
     */
    @NotNull
    private static IdentityHashMap<TableSchema, Boolean> buildStaticPresence(@NotNull final TableSchema root,
            @NotNull final Predicate<TableSchema.Entry> selected
    ) {
        final IdentityHashMap<TableSchema, Boolean> presence = new IdentityHashMap<>();
        final Deque<TablePropertyFrame> pending = new ArrayDeque<>();
        pending.push(new TablePropertyFrame(root, 0, false));
        while (!pending.isEmpty()) {
            final TablePropertyFrame frame = pending.pop();
            if (frame.index() >= frame.table().entries().size()) {
                presence.put(frame.table(), frame.present());
                continue;
            }
            final TableSchema.Entry entry = frame.table().entries().get(frame.index());
            boolean present = frame.present() || selected.test(entry);
            final TableSchema nested = staticDeclaredTable(entry);
            if (nested != null && !presence.containsKey(nested)) {
                pending.push(new TablePropertyFrame(frame.table(), frame.index(), present));
                pending.push(new TablePropertyFrame(nested, 0, false));
                continue;
            }
            if (nested != null && Boolean.TRUE.equals(presence.get(nested))) {
                present = true;
            }
            pending.push(new TablePropertyFrame(frame.table(), frame.index() + 1, present));
        }
        return presence;
    }

    /**
     * Iteratively builds schema-default definitions in depth-first declaration order.
     *
     * @param root root table schema
     * @param tablesWithDefaults statically reachable tables with a default at or below them
     * @return the immutable definition list
     */
    @NotNull
    private static List<Definition> buildDefaults(@NotNull final TableSchema root,
            @NotNull final IdentityHashMap<TableSchema, Boolean> tablesWithDefaults
    ) {
        final List<Definition> defaults = new ArrayList<>();
        final Deque<DefaultFrame> pending = new ArrayDeque<>();
        pending.push(new DefaultFrame(root, null, 0));
        while (!pending.isEmpty()) {
            final DefaultFrame frame = pending.pop();
            if (frame.index() >= frame.table().entries().size()) {
                continue;
            }
            pending.push(new DefaultFrame(frame.table(), frame.prefix(), frame.index() + 1));
            final TableSchema.Entry entry = frame.table().entries().get(frame.index());
            final ConfigPath path = frame.prefix() == null
                    ? ConfigPath.of(entry.name()) : frame.prefix().child(entry.name());
            if (entry.defaultValue() != null) {
                defaults.add(Definition.builder(path, entry.defaultValue())
                        .layer(Layer.SCHEMA_DEFAULTS)
                        .priority(Priority.LOWEST)
                        .description("schema default")
                        .build());
            }
            final TableSchema nested;
            if (entry.table() != null) {
                nested = entry.table();
            } else if (entry.type() instanceof final BuiltinType.TableType tableType) {
                nested = tableType.schema();
            } else {
                nested = null;
            }
            if (nested != null && Boolean.TRUE.equals(tablesWithDefaults.get(nested))) {
                pending.push(new DefaultFrame(nested, path, 0));
            }
        }
        return List.copyOf(defaults);
    }

    /**
     * Accumulates a root table declaration and schema normalizer before producing immutable snapshots.
     *
     * <p>Key, table, and additional-key methods have the same contracts as {@link TableSchema.Builder}. Name collisions
     * under the selected normalizer are checked only by {@link #build()}, so the normalizer may be selected before or
     * after declarations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ConfigSchema#builder()
     */
    public static final class Builder {

        /**
         * Delegated root-table builder.
         */
        @NotNull
        private final TableSchema.Builder root = TableSchema.builder();

        /**
         * Schema name normalizer.
         */
        @NotNull
        private KeyNormalizer normalizer = KeyNormalizer.exact();

        /**
         * Creates an empty exact-matching builder.
         */
        private Builder() {
        }

        /**
         * Adds one typed root key with distinct option kinds.
         *
         * @param name non-empty exact declaration name
         * @param type value type
         * @param options zero or more distinct option kinds
         * @return this builder
         * @throws NullPointerException if an argument, the options array, or an option is {@code null}
         * @throws IllegalArgumentException if the name or options violate {@link TableSchema.Builder#key}
         */
        @Contract("_, _, _ -> this")
        @NotNull
        public Builder key(@NotNull final String name,
                @NotNull final ValueType type,
                @NotNull final KeyOption... options
        ) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(options, "options");
            this.root.key(name, type, options);
            return this;
        }

        /**
         * Adds one declared root sub-table built immediately by a synchronous callback.
         *
         * @param name non-empty exact declaration name
         * @param body nested table declaration callback
         * @return this builder
         * @throws NullPointerException if {@code name} or {@code body} is {@code null}
         * @throws IllegalArgumentException if the name is invalid, duplicated, or nesting exceeds 64 levels
         * @throws RuntimeException if {@code body} throws
         */
        @Contract("_, _ -> this")
        @NotNull
        public Builder table(@NotNull final String name,
                @NotNull final Consumer<? super TableSchema.Builder> body
        ) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(body, "body");
            this.root.table(name, body);
            return this;
        }

        /**
         * Accepts undeclared root names using one value type.
         *
         * @param type additional-key value type
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if additional keys were already declared
         */
        @Contract("_ -> this")
        @NotNull
        public Builder additionalKeys(@NotNull final ValueType type) {
            Objects.requireNonNull(type, "type");
            this.root.additionalKeys(type);
            return this;
        }

        /**
         * Selects the normalizer applied once to declared names and incoming normalized path segments.
         *
         * @param normalizer deterministic idempotent schema normalizer
         * @return this builder
         * @throws NullPointerException if {@code normalizer} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder normalizer(@NotNull final KeyNormalizer normalizer) {
            this.normalizer = Objects.requireNonNull(normalizer, "normalizer");
            return this;
        }

        /**
         * Builds a new immutable schema, normalized indexes, and default-definition list.
         *
         * @return a new configuration schema snapshot
         * @throws IllegalArgumentException if normalized declared names collide or nesting exceeds 64 levels
         * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
         */
        @CheckReturnValue
        @Contract("-> new")
        @NotNull
        public ConfigSchema build() {
            return new ConfigSchema(this.root.build(), this.normalizer);
        }
    }

    /**
     * Associates one reachable table with the first static path that reached it.
     *
     * @param table reachable table schema
     * @param path normalized-independent declared path, or {@code null} for root
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TableReach(@NotNull TableSchema table, @Nullable ConfigPath path) {

        /**
         * Validates one traversal work item.
         *
         * @throws NullPointerException if {@code table} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private TableReach {
            Objects.requireNonNull(table, "table");
        }
    }

    /**
     * Stores one identity-based static-property traversal frame.
     *
     * @param table current table schema
     * @param index next declaration index
     * @param present whether a selected declaration has been found so far
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TablePropertyFrame(@NotNull TableSchema table, int index, boolean present) {

        /**
         * Validates one traversal work item.
         *
         * @throws NullPointerException if {@code table} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private TablePropertyFrame {
            Objects.requireNonNull(table, "table");
        }
    }

    /**
     * Stores one iterative schema-default traversal frame.
     *
     * @param table current table schema
     * @param prefix current declared path, or {@code null} for root
     * @param index next declaration index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DefaultFrame(@NotNull TableSchema table, @Nullable ConfigPath prefix, int index) {

        /**
         * Validates one default traversal frame.
         *
         * @throws NullPointerException if {@code table} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private DefaultFrame {
            Objects.requireNonNull(table, "table");
        }
    }
}

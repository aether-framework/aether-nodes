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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.internal.SymbolContracts;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stores frozen declarations in per-scope order and provides collision-resistant exact-name lookup.
 *
 * <p>The top-level hash table is keyed by {@link Name}, whose comparable keys retain tree-bin protection under a
 * same-hash name attack. Namespace, scope and context are resolved only inside one name's bucket. Frozen declaration
 * indices are positions in the per-scope arrays and therefore also act as declaration identities.
 *
 * @param <S> the declaration symbol type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DeclarationIndex<S extends Symbol> {

    /**
     * Empty exact-match result shared by misses.
     */
    private static final int[] EMPTY = new int[0];

    /**
     * First declaration index for each scope and the terminal total.
     */
    @NotNull
    private final int[] scopeStart;

    /**
     * Symbols in scope and ordinal order.
     */
    @NotNull
    private final Object[] symbols;

    /**
     * Cached names parallel to {@link #symbols}.
     */
    @NotNull
    private final Name[] names;

    /**
     * Cached namespaces parallel to {@link #symbols}.
     */
    @NotNull
    private final Namespace[] namespaces;

    /**
     * Normalized syntax contexts parallel to {@link #symbols}.
     */
    @NotNull
    private final int[] contexts;

    /**
     * Exact-name lookup values: one index or a slot map.
     */
    @NotNull
    private final Map<Name, Object> byName;

    /**
     * Captures fully frozen declaration arrays.
     *
     * @param scopeStart per-scope CSR starts
     * @param symbols symbols in CSR order
     * @param names names parallel to symbols
     * @param namespaces namespaces parallel to symbols
     * @param contexts contexts parallel to symbols
     * @param byName collision-resistant exact lookup
     */
    private DeclarationIndex(@NotNull final int[] scopeStart,
            @NotNull final Object[] symbols,
            @NotNull final Name[] names,
            @NotNull final Namespace[] namespaces,
            @NotNull final int[] contexts,
            @NotNull final Map<Name, Object> byName) {
        this.scopeStart = scopeStart;
        this.symbols = symbols;
        this.names = names;
        this.namespaces = namespaces;
        this.contexts = contexts;
        this.byName = byName;
    }

    /**
     * Returns the total accepted declaration count.
     *
     * @return the frozen declaration count
     */
    @Contract(pure = true)
    int size() {
        return this.symbols.length;
    }

    /**
     * Returns the first declaration index of a scope.
     *
     * @param scope the validated scope index
     * @return the inclusive declaration start
     */
    @Contract(pure = true)
    int start(final int scope) {
        return this.scopeStart[scope];
    }

    /**
     * Returns the exclusive declaration end of a scope.
     *
     * @param scope the validated scope index
     * @return the exclusive declaration end
     */
    @Contract(pure = true)
    int end(final int scope) {
        return this.scopeStart[scope + 1];
    }

    /**
     * Returns one declaration symbol by stable declaration index.
     *
     * @param declaration the declaration index
     * @return the accepted symbol
     */
    @NotNull
    @SuppressWarnings("unchecked")
    S symbol(final int declaration) {
        return (S) this.symbols[declaration];
    }

    /**
     * Returns one cached declaration name.
     *
     * @param declaration the declaration index
     * @return the declaration name
     */
    @NotNull
    Name name(final int declaration) {
        return this.names[declaration];
    }

    /**
     * Returns one cached declaration namespace.
     *
     * @param declaration the declaration index
     * @return the declaration namespace
     */
    @NotNull
    Namespace namespace(final int declaration) {
        return this.namespaces[declaration];
    }

    /**
     * Returns one normalized declaration context.
     *
     * @param declaration the declaration index
     * @return the normalized syntax context
     */
    int context(final int declaration) {
        return this.contexts[declaration];
    }

    /**
     * Returns exact-key declaration indices in ordinal order.
     *
     * @param scope the validated scope index
     * @param name the lookup name
     * @param namespace the lookup namespace
     * @param context the normalized syntax context
     * @return an internal immutable-by-convention index array, empty on a miss
     */
    @NotNull
    int[] matching(final int scope,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int context) {
        final Object value = this.byName.get(name);
        if (value instanceof FrozenEntry entry) {
            return entry.slot.matches(scope, namespace, context) ? new int[]{entry.declaration} : EMPTY;
        }
        if (value instanceof Map<?, ?> rawGroups) {
            @SuppressWarnings("unchecked") final Map<Slot, int[]> groups = (Map<Slot, int[]>) rawGroups;
            final int[] result = groups.get(new Slot(scope, namespace, context));
            return result == null ? EMPTY : result;
        }
        return EMPTY;
    }

    /**
     * Copies the declarations of one scope into a public immutable list.
     *
     * @param scope the validated scope index
     * @return accepted symbols in ordinal order
     */
    @NotNull
    @Unmodifiable
    List<S> declarations(final int scope) {
        final List<S> result = new ArrayList<>(this.end(scope) - this.start(scope));
        for (int declaration = this.start(scope); declaration < this.end(scope); declaration++) {
            result.add(this.symbol(declaration));
        }
        return List.copyOf(result);
    }

    /**
     * Accumulates declarations and duplicate keys before freezing them into CSR order.
     *
     * @param <S> the declaration symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Builder<S extends Symbol> {

        /**
         * Accepted declarations in builder call order.
         */
        @NotNull
        private final List<MutableEntry<S>> entries;

        /**
         * Accepted declaration count per scope.
         */
        @NotNull
        private final List<Integer> counts;

        /**
         * Exact-name mutable lookup values: one entry or a slot map.
         */
        @NotNull
        private final Map<Name, Object> byName;

        /**
         * Creates an empty declaration accumulator.
         */
        Builder() {
            this.entries = new ArrayList<>();
            this.counts = new ArrayList<>();
            this.byName = new HashMap<>();
        }

        /**
         * Adds storage for one newly created scope.
         */
        void addScope() {
            this.counts.add(0);
        }

        /**
         * Returns the accepted declaration count.
         *
         * @return the current count
         */
        @Contract(pure = true)
        int size() {
            return this.entries.size();
        }

        /**
         * Reports whether an exact declaration key would be accepted.
         *
         * @param scope the validated scope index
         * @param name the cached symbol name
         * @param namespace the cached namespace
         * @param context the normalized context
         * @return {@code true} for an overload or an unoccupied non-overload slot
         */
        boolean accepts(final int scope,
                @NotNull final Name name,
                @NotNull final Namespace namespace,
                final int context) {
            if (namespace.allowsOverloads()) {
                return true;
            }
            final List<MutableEntry<S>> existing = this.group(name, new Slot(scope, namespace, context));
            return existing == null || existing.isEmpty();
        }

        /**
         * Accepts or rejects one declaration against an exact slot.
         *
         * @param scope the validated scope index
         * @param symbol the declaration symbol
         * @param name the cached symbol name
         * @param namespace the cached namespace
         * @param context the normalized context
         * @return the declaration result
         */
        @NotNull
        Declared<S> declare(final int scope,
                @NotNull final S symbol,
                @NotNull final Name name,
                @NotNull final Namespace namespace,
                final int context) {
            final Slot slot = new Slot(scope, namespace, context);
            final List<MutableEntry<S>> existing = this.group(name, slot);
            if (!namespace.allowsOverloads() && existing != null && !existing.isEmpty()) {
                return new Declared.Duplicate<>(symbol, existing.getFirst().symbol);
            }
            final int ordinal = this.counts.get(scope);
            final MutableEntry<S> entry = new MutableEntry<>(scope, symbol, name, namespace, context, ordinal);
            this.add(name, slot, entry);
            this.entries.add(entry);
            this.counts.set(scope, ordinal + 1);
            return new Declared.Ok<>(symbol, ordinal);
        }

        /**
         * Freezes all entries into per-scope CSR order and exact-name groups.
         *
         * @param scopeCount the final number of scopes
         * @return the immutable declaration index
         */
        @NotNull
        DeclarationIndex<S> freeze(final int scopeCount) {
            final int[] starts = new int[scopeCount + 1];
            for (int scope = 0; scope < scopeCount; scope++) {
                starts[scope + 1] = starts[scope] + this.counts.get(scope);
            }
            final int[] cursors = starts.clone();
            final Object[] symbols = new Object[this.entries.size()];
            final Name[] names = new Name[this.entries.size()];
            final Namespace[] namespaces = new Namespace[this.entries.size()];
            final int[] contexts = new int[this.entries.size()];
            for (final MutableEntry<S> entry : this.entries) {
                final int index = cursors[entry.scope]++;
                symbols[index] = entry.symbol;
                names[index] = entry.name;
                namespaces[index] = entry.namespace;
                contexts[index] = entry.context;
            }
            final Map<Name, Object> frozenByName = new HashMap<>();
            for (int scope = 0; scope < scopeCount; scope++) {
                for (int declaration = starts[scope]; declaration < starts[scope + 1]; declaration++) {
                    addFrozen(frozenByName, names[declaration],
                            new Slot(scope, namespaces[declaration], contexts[declaration]), declaration);
                }
            }
            freezeGroups(frozenByName);
            return new DeclarationIndex<>(starts, symbols, names, namespaces, contexts, frozenByName);
        }

        /**
         * Finds one mutable exact-key group without iterating another name.
         *
         * @param name the direct comparable name key
         * @param slot the exact slot
         * @return the mutable group, or {@code null}
         */
        @Nullable
        @SuppressWarnings("unchecked")
        private List<MutableEntry<S>> group(@NotNull final Name name, @NotNull final Slot slot) {
            final Object value = this.byName.get(name);
            if (value instanceof MutableEntry<?> rawEntry) {
                final MutableEntry<S> entry = (MutableEntry<S>) rawEntry;
                return slot.matches(entry.scope, entry.namespace, entry.context) ? List.of(entry) : null;
            }
            if (value instanceof Map<?, ?> rawGroups) {
                return ((Map<Slot, List<MutableEntry<S>>>) rawGroups).get(slot);
            }
            return null;
        }

        /**
         * Adds one mutable entry, promoting the direct value to a slot map on the second declaration.
         *
         * @param name the comparable name key
         * @param slot the exact slot
         * @param entry the accepted entry
         */
        @SuppressWarnings("unchecked")
        private void add(@NotNull final Name name,
                @NotNull final Slot slot,
                @NotNull final MutableEntry<S> entry) {
            final Object value = this.byName.get(name);
            if (value == null) {
                this.byName.put(name, entry);
                return;
            }
            if (value instanceof MutableEntry<?> rawExisting) {
                final MutableEntry<S> existing = (MutableEntry<S>) rawExisting;
                final Map<Slot, List<MutableEntry<S>>> groups = new HashMap<>();
                groups.computeIfAbsent(
                        new Slot(existing.scope, existing.namespace, existing.context), ignored -> new ArrayList<>())
                        .add(existing);
                groups.computeIfAbsent(slot, ignored -> new ArrayList<>()).add(entry);
                this.byName.put(name, groups);
                return;
            }
            ((Map<Slot, List<MutableEntry<S>>>) value)
                    .computeIfAbsent(slot, ignored -> new ArrayList<>())
                    .add(entry);
        }
    }

    /**
     * Adds one declaration to a frozen-name index under construction.
     *
     * <p>Multi-declaration slots accumulate in resizable buffers and convert to exact arrays only after the scan. This
     * avoids copying every earlier overload as the slot grows.
     *
     * @param byName the frozen lookup under construction
     * @param name the comparable name key
     * @param slot the exact slot
     * @param declaration the declaration index
     */
    @SuppressWarnings("unchecked")
    private static void addFrozen(@NotNull final Map<Name, Object> byName,
            @NotNull final Name name,
            @NotNull final Slot slot,
            final int declaration) {
        final Object value = byName.get(name);
        if (value == null) {
            byName.put(name, new FrozenEntry(slot, declaration));
            return;
        }
        if (value instanceof FrozenEntry existing) {
            final Map<Slot, FrozenGroup> groups = new HashMap<>();
            addToFrozenGroup(groups, existing.slot, existing.declaration);
            addToFrozenGroup(groups, slot, declaration);
            byName.put(name, groups);
            return;
        }
        addToFrozenGroup((Map<Slot, FrozenGroup>) value, slot, declaration);
    }

    /**
     * Appends an index to one mutable frozen-slot group.
     *
     * @param groups groups under one name
     * @param slot the exact slot
     * @param declaration the declaration index
     */
    private static void addToFrozenGroup(@NotNull final Map<Slot, FrozenGroup> groups,
            @NotNull final Slot slot,
            final int declaration) {
        final FrozenGroup group = groups.get(slot);
        if (group == null) {
            groups.put(slot, new FrozenGroup(declaration));
        } else {
            group.add(declaration);
        }
    }

    /**
     * Converts each temporary same-name slot group to its exact immutable-by-convention index array.
     *
     * @param byName the mixed direct-entry and group map
     */
    @SuppressWarnings("unchecked")
    private static void freezeGroups(@NotNull final Map<Name, Object> byName) {
        for (final Map.Entry<Name, Object> entry : byName.entrySet()) {
            if (entry.getValue() instanceof Map<?, ?> rawGroups) {
                final Map<Slot, FrozenGroup> groups = (Map<Slot, FrozenGroup>) rawGroups;
                final Map<Slot, int[]> frozenGroups = new HashMap<>(groups.size());
                for (final Map.Entry<Slot, FrozenGroup> group : groups.entrySet()) {
                    frozenGroups.put(group.getKey(), group.getValue().freeze());
                }
                entry.setValue(frozenGroups);
            }
        }
    }

    /**
     * Accumulates declaration indices for one exact slot with amortized constant-time append.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FrozenGroup {

        /**
         * Backing indices, grown before the next append.
         */
        @NotNull
        private int[] declarations;

        /**
         * Number of occupied indices.
         */
        private int size;

        /**
         * Creates a group with its first declaration index.
         *
         * @param declaration the first declaration index
         */
        private FrozenGroup(final int declaration) {
            this.declarations = new int[]{declaration};
            this.size = 1;
        }

        /**
         * Appends one declaration index while preserving declaration order.
         *
         * @param declaration the next declaration index
         */
        private void add(final int declaration) {
            if (this.size == this.declarations.length) {
                final int required = this.size + 1;
                final int grown = this.declarations.length + (this.declarations.length >>> 1);
                this.declarations = Arrays.copyOf(this.declarations, Math.max(required, grown));
            }
            this.declarations[this.size] = declaration;
            this.size++;
        }

        /**
         * Copies the occupied declaration indices into their exact final array.
         *
         * @return indices in declaration order
         */
        @NotNull
        private int[] freeze() {
            return Arrays.copyOf(this.declarations, this.size);
        }
    }

    /**
     * Stores the first frozen declaration of a name together with its promotion metadata.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FrozenEntry {

        /**
         * Exact slot occupied by the declaration.
         */
        @NotNull
        private final Slot slot;

        /**
         * Stable declaration index.
         */
        private final int declaration;

        /**
         * Captures one direct frozen lookup value.
         *
         * @param slot the exact slot
         * @param declaration the declaration index
         */
        private FrozenEntry(@NotNull final Slot slot, final int declaration) {
            this.slot = slot;
            this.declaration = declaration;
        }
    }

    /**
     * Holds one accepted declaration before CSR freezing.
     *
     * @param <S> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableEntry<S extends Symbol> {

        /**
         * Builder scope index.
         */
        private final int scope;

        /**
         * Accepted symbol.
         */
        @NotNull
        private final S symbol;

        /**
         * Cached symbol name.
         */
        @NotNull
        private final Name name;

        /**
         * Cached namespace.
         */
        @NotNull
        private final Namespace namespace;

        /**
         * Normalized syntax context.
         */
        private final int context;

        /**
         * Per-scope declaration ordinal.
         */
        private final int ordinal;

        /**
         * Captures immutable declaration coordinates.
         *
         * @param scope the scope index
         * @param symbol the symbol
         * @param name the cached name
         * @param namespace the cached namespace
         * @param context the normalized context
         * @param ordinal the per-scope ordinal
         */
        private MutableEntry(final int scope,
                @NotNull final S symbol,
                @NotNull final Name name,
                @NotNull final Namespace namespace,
                final int context,
                final int ordinal) {
            this.scope = scope;
            this.symbol = symbol;
            this.name = name;
            this.namespace = namespace;
            this.context = context;
            this.ordinal = ordinal;
        }
    }

    /**
     * Keys one name's declarations by scope, namespace equality and normalized context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Slot {

        /**
         * Scope index.
         */
        private final int scope;

        /**
         * Namespace key.
         */
        @NotNull
        private final Namespace namespace;

        /**
         * Normalized context key.
         */
        private final int context;

        /**
         * Explicitly mixed hash retained for repeated probes.
         */
        private final int hash;

        /**
         * Creates one exact slot key.
         *
         * @param scope the scope index
         * @param namespace the namespace key
         * @param context the context key
         * @throws NullPointerException if {@code namespace} is {@code null}
         */
        private Slot(final int scope, @NotNull final Namespace namespace, final int context) {
            this.scope = scope;
            this.namespace = Objects.requireNonNull(namespace, "namespace");
            this.context = context;
            int value = scope * 0x9E3779B1;
            value ^= context * 0x85EBCA6B;
            value ^= namespace.hashCode();
            value ^= value >>> 16;
            value *= 0x7FEB352D;
            value ^= value >>> 15;
            this.hash = value;
        }

        /**
         * Tests raw declaration coordinates against the slot.
         *
         * @param candidateScope the declaration scope
         * @param candidateNamespace the declaration namespace
         * @param candidateContext the declaration context
         * @return whether every coordinate matches
         */
        private boolean matches(final int candidateScope,
                @NotNull final Namespace candidateNamespace,
                final int candidateContext) {
            return this.scope == candidateScope
                    && this.context == candidateContext
                    && SymbolContracts.sameNamespace(this.namespace, candidateNamespace);
        }

        /**
         * Compares exact slot coordinates.
         *
         * @param other the candidate value
         * @return whether the scope, namespace and context match
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Slot slot
                    && this.hash == slot.hash
                    && this.matches(slot.scope, slot.namespace, slot.context);
        }

        /**
         * Returns the explicit mixed slot hash.
         *
         * @return the retained hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
    }
}

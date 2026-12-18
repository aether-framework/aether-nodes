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

package de.splatgames.aether.nodes.analysis.scope;

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.Visibility;
import de.splatgames.aether.nodes.analysis.internal.SymbolContracts;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stores order-independent declarations in one lexical scope and resolves them through frozen parent scopes.
 *
 * <h2>Lifecycle</h2>
 * A new scope is open and confined to one thread. Declarations are accepted until {@link #freeze()} publishes an
 * immutable declaration table. Freezing is idempotent. Every lookup checks each scope it visits and rejects an open
 * scope; a lookup that finds a declaration before reaching an open ancestor succeeds without visiting that ancestor.
 * Children may be created before or after their parent is frozen, and a parent never records its children.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisScope :
 * final Scope<Var> root = Scope.root();
 * final Var length = new Var(Name.of("length"), Ns.VALUE);
 * root.declare(length);
 * root.freeze();
 * final Scope<Var> block = root.child();
 * block.declare(new Var(Name.of("width"), Ns.VALUE));
 * block.freeze();
 * final Resolution<Var> resolved = block.resolve(Name.of("length"), Ns.VALUE);
 * return resolved instanceof Resolution.Found<Var>(final Var symbol)
 *         ? symbol.name() + " " + block.visible(Ns.VALUE).size()
 *         : "missing";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Resolution</h2>
 * Declaration keys consist of a {@link Name}, an equal {@link Namespace}, and a syntax context normalized by the
 * root's {@link Hygiene}. A declaration in a nearer scope shadows matching declarations in farther scopes. Denied
 * declarations neither win nor shadow, and an overload namespace returns every accessible declaration from the first
 * scope containing accessible matches. Missing-name suggestions are computed lazily from declarations eligible for the
 * same lookup; retaining an unobserved missing result therefore retains the visited frozen scopes and any visibility
 * policy.
 *
 * <h2>Ordering and performance</h2>
 * Declaration ordinals are zero-based across accepted declarations in this scope. Results preserve nearest-scope order
 * and declaration order within each scope. Exact lookup has expected cost {@code O(depth + matches)} independent of
 * declarations with the same name in other namespaces or contexts. Visible-declaration queries scan the declarations
 * of every visited scope. Parent walks are iterative, are bounded by caller-held in-memory scopes, and do not accept
 * cancellation.
 *
 * <h2>Thread safety</h2>
 * An open instance is confined to one thread. A frozen instance is immutable and thread-safe, including when its
 * reference is handed to another thread through a data race, provided its symbols, namespaces and hygiene policy are
 * thread-safe. A visibility policy used for lookup must also be thread-safe when lookups share it.
 *
 * <p>Scopes use identity equality. Two scopes are equal only when they are the same instance.
 *
 * @param <S> the declaration symbol type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LexicalEnv
 */
@Debug.Renderer(text = "toString()")
public final class Scope<S extends Symbol> {

    /**
     * Visibility sentinel whose callback is never invoked.
     */
    @NotNull
    private static final Visibility<Symbol> ALL_VISIBLE = symbol -> null;

    /**
     * Parent scope, or {@code null} at the root.
     */
    @Nullable
    private final Scope<S> parent;

    /**
     * Zero-based depth from the root.
     */
    private final int depth;

    /**
     * Root-owned normalization policy shared by every descendant.
     */
    @NotNull
    private final Hygiene hygiene;

    /**
     * Collision-resistant top-level table keyed directly by comparable names.
     */
    @NotNull
    private final Map<Name, Object> byName;

    /**
     * Accepted entries in declaration order.
     */
    @NotNull
    private final List<Entry<S>> entries;

    /**
     * Cached immutable declaration list prepared before publication.
     */
    @Nullable
    private List<S> frozenDeclarations;

    /**
     * Publication flag written after all frozen state is prepared.
     */
    private volatile boolean frozen;

    /**
     * Creates an open scope with its immutable ancestry metadata.
     *
     * @param parent the parent scope, or {@code null} for a root
     * @param depth the zero-based depth
     * @param hygiene the shared normalization policy
     */
    private Scope(@Nullable final Scope<S> parent, final int depth, @NotNull final Hygiene hygiene) {
        this.parent = parent;
        this.depth = depth;
        this.hygiene = hygiene;
        this.byName = new HashMap<>();
        this.entries = new ArrayList<>();
        this.frozenDeclarations = null;
        this.frozen = false;
    }

    /**
     * Creates an open root scope without hygiene.
     *
     * @param <S> the declaration symbol type
     * @return a new open root using {@link Hygiene#NONE}
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static <S extends Symbol> Scope<S> root() {
        return new Scope<>(null, 0, Hygiene.NONE);
    }

    /**
     * Creates an open root scope using a normalization policy.
     *
     * @param <S> the declaration symbol type
     * @param hygiene the policy used by this scope and all descendants
     * @return a new open root
     * @throws NullPointerException if {@code hygiene} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <S extends Symbol> Scope<S> root(@NotNull final Hygiene hygiene) {
        return new Scope<>(null, 0, Objects.requireNonNull(hygiene, "hygiene"));
    }

    /**
     * Creates an open child without mutating or inspecting the parent's lifecycle state.
     *
     * @return a new open child sharing the same hygiene instance
     */
    @NotNull
    @Contract("-> new")
    public Scope<S> child() {
        return new Scope<>(this, this.depth + 1, this.hygiene);
    }

    /**
     * Declares a symbol in this scope.
     *
     * <p>The name and namespace accessors are read once. Without hygiene, the syntax-context accessor is not read. A
     * duplicate in a namespace without overloads is rejected without consuming an ordinal. Parents are not consulted.
     *
     * @param symbol the symbol to declare
     * @return an accepted declaration with its ordinal, or the first same-key declaration
     * @throws NullPointerException if {@code symbol} is {@code null}
     * @throws IllegalStateException if this scope is frozen, a symbol accessor returns {@code null}, or the hygiene
     *         policy maps the root context away from the root
     */
    @NotNull
    public Declared<S> declare(@NotNull final S symbol) {
        Objects.requireNonNull(symbol, "symbol");
        if (this.frozen) {
            throw new IllegalStateException("scope is frozen");
        }
        final Name name = SymbolContracts.requireName(symbol);
        final Namespace namespace = SymbolContracts.requireNamespace(symbol);
        final int context = SymbolContracts.normalizedSymbolContext(this.hygiene, symbol, namespace);
        final List<Entry<S>> existing = this.entriesFor(name, namespace, context);
        if (!namespace.allowsOverloads() && existing != null && !existing.isEmpty()) {
            return new Declared.Duplicate<>(symbol, existing.getFirst().symbol);
        }

        final Entry<S> entry = new Entry<>(symbol, namespace, context, this.entries.size());
        this.add(name, entry);
        this.entries.add(entry);
        return new Declared.Ok<>(symbol, entry.ordinal);
    }

    /**
     * Publishes the completed declaration table and makes lookup legal.
     *
     * @return this scope
     */
    @NotNull
    @Contract("-> this")
    public Scope<S> freeze() {
        if (!this.frozen) {
            final List<S> symbols = new ArrayList<>(this.entries.size());
            for (final Entry<S> entry : this.entries) {
                symbols.add(entry.symbol);
            }
            this.frozenDeclarations = List.copyOf(symbols);
            this.frozen = true;
        }
        return this;
    }

    /**
     * Reports whether declarations have been published.
     *
     * @return {@code true} after the first successful {@link #freeze()} call
     */
    @Contract(pure = true)
    public boolean isFrozen() {
        return this.frozen;
    }

    /**
     * Returns the lexical parent.
     *
     * @return the parent scope, or {@code null} for a root
     */
    @Nullable
    @Contract(pure = true)
    public Scope<S> parent() {
        return this.parent;
    }

    /**
     * Returns the zero-based distance from the root.
     *
     * @return zero for a root, or the parent's depth plus one
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Returns the normalization policy shared by this scope hierarchy.
     *
     * @return the exact hygiene instance supplied to the root
     */
    @NotNull
    @Contract(pure = true)
    public Hygiene hygiene() {
        return this.hygiene;
    }

    /**
     * Resolves a root-context name without applying visibility filtering.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @return the resolution result
     * @throws NullPointerException if {@code name} or {@code namespace} is {@code null}
     * @throws IllegalStateException if a visited scope is open or the hygiene policy maps the root context away from
     *         the root
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final Name name, @NotNull final Namespace namespace) {
        return this.resolve(name, namespace, SyntaxContext.ROOT);
    }

    /**
     * Resolves a name without applying visibility filtering.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @return the resolution result
     * @throws NullPointerException if {@code name} or {@code namespace} is {@code null}
     * @throws IllegalStateException if a visited scope is open or the hygiene policy maps the root context away from
     *         the root
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        return this.requireResult(this.resolveNormalized(
                name, namespace, context, allVisible(), Integer.MAX_VALUE, false, false));
    }

    /**
     * Resolves a name while filtering inaccessible declarations.
     *
     * <p>A denied declaration does not shadow an accessible declaration in an ancestor. If no accessible declaration is
     * found, the first denial in nearest-scope and declaration order is returned. A policy returning an empty denial
     * violates its contract.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @param visibility the policy evaluated in nearest-scope and declaration order
     * @return the resolution result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a visited scope is open, a denial is empty, or the hygiene policy maps the root
     *         context away from the root
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final Visibility<? super S> visibility) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(visibility, "visibility");
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        return this.requireResult(this.resolveNormalized(
                name, namespace, context, visibility, Integer.MAX_VALUE, false, false));
    }

    /**
     * Resolves a name only among declarations in this scope.
     *
     * <p>The parent is never visited or checked. Suggestions, when observed, also use only this scope.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @return the local resolution result
     * @throws NullPointerException if {@code name} or {@code namespace} is {@code null}
     * @throws IllegalStateException if this scope is open or the hygiene policy maps the root context away from the
     *         root
     */
    @NotNull
    public Resolution<S> resolveLocal(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        return this.requireResult(this.resolveNormalized(
                name, namespace, context, allVisible(), Integer.MAX_VALUE, true, false));
    }

    /**
     * Resolves a name as seen before one declaration ordinal in this scope.
     *
     * <p>Declarations in this scope with an ordinal greater than or equal to the bound are ignored. Parent scopes
     * remain unrestricted. A bound above the declaration count therefore includes every local declaration.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @param ordinalExclusive the first local declaration ordinal excluded from lookup
     * @return the resolution result
     * @throws NullPointerException if {@code name} or {@code namespace} is {@code null}
     * @throws IllegalArgumentException if {@code ordinalExclusive} is negative
     * @throws IllegalStateException if a visited scope is open or the hygiene policy maps the root context away from
     *         the root
     */
    @NotNull
    public Resolution<S> resolveBefore(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @Range(from = 0, to = Integer.MAX_VALUE) final int ordinalExclusive) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        if (ordinalExclusive < 0) {
            throw new IllegalArgumentException("ordinalExclusive must not be negative: " + ordinalExclusive);
        }
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        return this.requireResult(this.resolveNormalized(
                name, namespace, context, allVisible(), ordinalExclusive, false, false));
    }

    /**
     * Lists declarations visible in a namespace across every normalized syntax context.
     *
     * @param namespace the namespace to list
     * @return an unmodifiable nearest-scope-first list, in declaration order within each scope
     * @throws NullPointerException if {@code namespace} is {@code null}
     * @throws IllegalStateException if any scope in the chain is open
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final Namespace namespace) {
        Objects.requireNonNull(namespace, "namespace");
        return this.collectVisible(namespace, null);
    }

    /**
     * Lists declarations visible in one normalized syntax context of a namespace.
     *
     * @param namespace the namespace to list
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @return an unmodifiable nearest-scope-first list, in declaration order within each scope
     * @throws NullPointerException if {@code namespace} is {@code null}
     * @throws IllegalStateException if any scope in the chain is open or the hygiene policy maps the root context away
     *         from the root
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final Namespace namespace, final int syntaxContext) {
        Objects.requireNonNull(namespace, "namespace");
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        return this.collectVisible(namespace, context);
    }

    /**
     * Lists matching declarations in every parent of this scope.
     *
     * <p>The receiver itself is not inspected and may remain open, making the method suitable for a declaration-time
     * shadowing lint. Every parent is checked for freezing.
     *
     * @param symbol the declaration whose key identifies shadowed parent declarations
     * @return all matching parent declarations, nearest scope first and in declaration order
     * @throws NullPointerException if {@code symbol} is {@code null}
     * @throws IllegalStateException if a symbol accessor returns {@code null}, a parent is open, or the hygiene policy
     *         maps the root context away from the root
     */
    @NotNull
    @Unmodifiable
    public List<S> shadowedBy(@NotNull final S symbol) {
        Objects.requireNonNull(symbol, "symbol");
        final Name name = SymbolContracts.requireName(symbol);
        final Namespace namespace = SymbolContracts.requireNamespace(symbol);
        final int context = SymbolContracts.normalizedSymbolContext(this.hygiene, symbol, namespace);
        final List<S> result = new ArrayList<>();
        for (Scope<S> current = this.parent; current != null; current = current.parent) {
            current.requireFrozen();
            final List<Entry<S>> matches = current.entriesFor(name, namespace, context);
            if (matches != null) {
                for (final Entry<S> match : matches) {
                    result.add(match.symbol);
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Lists accepted declarations in ordinal order.
     *
     * <p>An open scope returns a fresh immutable snapshot. A frozen scope returns the same cached immutable list on
     * every call.
     *
     * @return the accepted declarations in ordinal order
     */
    @NotNull
    @Unmodifiable
    public List<S> declarations() {
        if (this.frozen) {
            return Objects.requireNonNull(this.frozenDeclarations, "frozenDeclarations");
        }
        final List<S> symbols = new ArrayList<>(this.entries.size());
        for (final Entry<S> entry : this.entries) {
            symbols.add(entry.symbol);
        }
        return List.copyOf(symbols);
    }

    /**
     * Returns a bounded lifecycle summary without rendering symbols.
     *
     * @return depth, declaration count and lifecycle state
     */
    @NotNull
    @Override
    public String toString() {
        final boolean isFrozen = this.frozen;
        return "Scope[depth=" + this.depth + ", declarations=" + this.entries.size()
                + (isFrozen ? ", frozen]" : ", open]");
    }

    /**
     * Resolves an already normalized key for a persistent lexical environment.
     *
     * @param name the validated lookup name
     * @param namespace the validated namespace
     * @param context the normalized syntax context
     * @return a found or overloaded result, or {@code null} when no declaration matches
     * @throws IllegalStateException if a visited scope is open
     */
    @Nullable
    Resolution<S> resolveNormalizedOrNull(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int context) {
        return this.resolveNormalized(
                name, namespace, context, allVisible(), Integer.MAX_VALUE, false, true);
    }

    /**
     * Lists visible declarations for an already normalized syntax context.
     *
     * @param namespace the validated namespace
     * @param context the normalized syntax context
     * @return an immutable nearest-scope-first declaration list
     * @throws IllegalStateException if a scope in the chain is open
     */
    @NotNull
    @Unmodifiable
    List<S> visibleNormalized(@NotNull final Namespace namespace, final int context) {
        return this.collectVisible(namespace, context);
    }

    /**
     * Performs the common exact lookup without normalizing the context again.
     *
     * @param name the validated lookup name
     * @param namespace the validated namespace
     * @param context the normalized syntax context
     * @param visibility the validated visibility policy
     * @param ordinalExclusive the local exclusive ordinal bound
     * @param localOnly whether only the receiver is visited
     * @param nullWhenMissing whether a complete miss returns {@code null}
     * @return a resolution, or {@code null} for a requested complete miss
     * @throws IllegalStateException if a visited scope is open or the visibility policy returns an empty denial
     */
    @Nullable
    private Resolution<S> resolveNormalized(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int context,
            @NotNull final Visibility<? super S> visibility,
            final int ordinalExclusive,
            final boolean localOnly,
            final boolean nullWhenMissing) {
        final DeniedHolder<S> firstDenied = new DeniedHolder<>();
        for (Scope<S> current = this; current != null; current = localOnly ? null : current.parent) {
            current.requireFrozen();
            final List<Entry<S>> matches = current.entriesFor(name, namespace, context);
            if (matches != null) {
                final AccessibleHolder<S> accessible = new AccessibleHolder<>();
                for (final Entry<S> match : matches) {
                    if (current == this && match.ordinal >= ordinalExclusive) {
                        continue;
                    }
                    if (visibility == ALL_VISIBLE) {
                        accessible.add(match.symbol);
                    } else {
                        final String denial = visibility.denial(match.symbol);
                        if (denial == null) {
                            accessible.add(match.symbol);
                        } else {
                            if (denial.isEmpty()) {
                                throw new IllegalStateException(
                                        "visibility " + SymbolContracts.describe(visibility)
                                                + " returned an empty denial for " + name.text());
                            }
                            firstDenied.setIfEmpty(match.symbol, denial);
                        }
                    }
                }
                if (!accessible.isEmpty()) {
                    return accessible.toResolution(namespace);
                }
            }
        }
        if (!firstDenied.isEmpty()) {
            return new Resolution.Inaccessible<>(firstDenied.symbol(), firstDenied.reason());
        }
        if (nullWhenMissing) {
            return null;
        }
        return Resolution.NotFound.lazy(name, () -> this.collectSuggestions(
                name, namespace, context, visibility, ordinalExclusive, localOnly));
    }

    /**
     * Collects and ranks declarations eligible for the failed lookup.
     *
     * @param target the unresolved name
     * @param namespace the lookup namespace
     * @param context the normalized syntax context
     * @param visibility the lookup visibility policy
     * @param ordinalExclusive the local exclusive ordinal bound
     * @param localOnly whether only the receiver participates
     * @return ranked immutable suggestions
     * @throws IllegalStateException if a captured scope is open or the visibility policy returns an empty denial
     */
    @NotNull
    private List<S> collectSuggestions(@NotNull final Name target,
            @NotNull final Namespace namespace,
            final int context,
            @NotNull final Visibility<? super S> visibility,
            final int ordinalExclusive,
            final boolean localOnly) {
        final List<S> candidates = new ArrayList<>();
        final Map<Name, Boolean> hidden = new HashMap<>();
        for (Scope<S> current = this; current != null; current = localOnly ? null : current.parent) {
            current.requireFrozen();
            final Map<Name, Boolean> foundHere = new HashMap<>();
            for (final Entry<S> entry : current.entries) {
                if (current == this && entry.ordinal >= ordinalExclusive) {
                    continue;
                }
                if (!SymbolContracts.sameNamespace(entry.namespace, namespace) || entry.context != context
                        || hidden.containsKey(entry.symbol.name())) {
                    continue;
                }
                if (visibility == ALL_VISIBLE) {
                    candidates.add(entry.symbol);
                    foundHere.put(entry.symbol.name(), Boolean.TRUE);
                } else {
                    final String denial = visibility.denial(entry.symbol);
                    if (denial == null) {
                        candidates.add(entry.symbol);
                        foundHere.put(entry.symbol.name(), Boolean.TRUE);
                    } else if (denial.isEmpty()) {
                        throw new IllegalStateException(
                                "visibility " + SymbolContracts.describe(visibility) + " returned an empty denial for "
                                        + target.text());
                    }
                }
            }
            hidden.putAll(foundHere);
        }
        return NameSuggestions.rank(target, candidates);
    }

    /**
     * Collects visible declarations with optional context filtering.
     *
     * @param namespace the namespace to list
     * @param requiredContext the required normalized context, or {@code null} for all contexts
     * @return an immutable nearest-scope-first declaration list
     */
    @NotNull
    private List<S> collectVisible(@NotNull final Namespace namespace,
            @Nullable final Integer requiredContext) {
        final List<S> result = new ArrayList<>();
        final Map<Name, Map<Integer, Boolean>> hidden = new HashMap<>();
        for (Scope<S> current = this; current != null; current = current.parent) {
            current.requireFrozen();
            final Map<Name, Map<Integer, Boolean>> foundHere = new HashMap<>();
            for (final Entry<S> entry : current.entries) {
                if (!SymbolContracts.sameNamespace(entry.namespace, namespace)
                        || requiredContext != null && entry.context != requiredContext) {
                    continue;
                }
                final Map<Integer, Boolean> hiddenContexts = hidden.get(entry.symbol.name());
                if (hiddenContexts != null && hiddenContexts.containsKey(entry.context)) {
                    continue;
                }
                result.add(entry.symbol);
                foundHere.computeIfAbsent(entry.symbol.name(), ignored -> new HashMap<>())
                        .put(entry.context, Boolean.TRUE);
            }
            for (final Map.Entry<Name, Map<Integer, Boolean>> found : foundHere.entrySet()) {
                hidden.computeIfAbsent(found.getKey(), ignored -> new HashMap<>()).putAll(found.getValue());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Requires a frozen state before any declaration data is read.
     *
     * @throws IllegalStateException if this scope remains open
     */
    private void requireFrozen() {
        if (!this.frozen) {
            throw new IllegalStateException(
                    "scope at depth " + this.depth + " is not frozen; freeze it before resolving");
        }
    }

    /**
     * Returns the exact-key entries without exposing map iteration order.
     *
     * @param name the name key
     * @param namespace the namespace key
     * @param context the normalized context key
     * @return entries in declaration order, or {@code null}
     */
    @Nullable
    private List<Entry<S>> entriesFor(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int context) {
        final Object value = this.byName.get(name);
        if (value instanceof Entry<?> rawEntry) {
            @SuppressWarnings("unchecked") final Entry<S> entry = (Entry<S>) rawEntry;
            if (SymbolContracts.sameNamespace(entry.namespace, namespace) && entry.context == context) {
                return List.of(entry);
            }
            return null;
        }
        if (value instanceof Bucket<?> rawBucket) {
            @SuppressWarnings("unchecked") final Bucket<S> bucket = (Bucket<S>) rawBucket;
            return bucket.get(namespace, context);
        }
        return null;
    }

    /**
     * Adds an accepted entry while retaining direct-name collision resistance.
     *
     * @param name the cached declaration name
     * @param entry the accepted entry
     */
    private void add(@NotNull final Name name, @NotNull final Entry<S> entry) {
        final Object value = this.byName.get(name);
        if (value == null) {
            this.byName.put(name, entry);
            return;
        }
        if (value instanceof Entry<?> rawExisting) {
            @SuppressWarnings("unchecked") final Entry<S> existing = (Entry<S>) rawExisting;
            final Bucket<S> bucket = new Bucket<>();
            bucket.add(existing);
            bucket.add(entry);
            this.byName.put(name, bucket);
            return;
        }
        @SuppressWarnings("unchecked") final Bucket<S> bucket = (Bucket<S>) value;
        bucket.add(entry);
    }

    /**
     * Converts an internal nullable result into the public non-null result type.
     *
     * @param result the internal result
     * @return the non-null result
     * @throws NullPointerException if an internal caller supplies {@code null}
     */
    @NotNull
    private Resolution<S> requireResult(@Nullable final Resolution<S> result) {
        return Objects.requireNonNull(result, "result");
    }

    /**
     * Returns the no-callback visibility sentinel with the requested symbol bound.
     *
     * @param <T> the symbol type
     * @return the shared sentinel
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T extends Symbol> Visibility<? super T> allVisible() {
        return (Visibility<? super T>) ALL_VISIBLE;
    }

    /**
     * Stores one accepted declaration and its cached lookup coordinates.
     *
     * @param <T> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Entry<T extends Symbol> {

        /**
         * Accepted symbol.
         */
        @NotNull
        private final T symbol;

        /**
         * Cached namespace read during declaration.
         */
        @NotNull
        private final Namespace namespace;

        /**
         * Cached normalized syntax context.
         */
        private final int context;

        /**
         * Zero-based accepted declaration order.
         */
        private final int ordinal;

        /**
         * Captures immutable lookup coordinates.
         *
         * @param symbol the accepted symbol
         * @param namespace the cached namespace
         * @param context the normalized context
         * @param ordinal the declaration ordinal
         */
        private Entry(@NotNull final T symbol,
                @NotNull final Namespace namespace,
                final int context,
                final int ordinal) {
            this.symbol = symbol;
            this.namespace = namespace;
            this.context = context;
            this.ordinal = ordinal;
        }
    }

    /**
     * Groups multiple declarations sharing a name by namespace and context.
     *
     * @param <T> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Bucket<T extends Symbol> {

        /**
         * Exact slots mapped to declaration-order groups.
         */
        @NotNull
        private final Map<Slot, List<Entry<T>>> groups;

        /**
         * Creates an empty per-name bucket.
         */
        private Bucket() {
            this.groups = new HashMap<>();
        }

        /**
         * Adds one entry to its exact slot.
         *
         * @param entry the accepted entry
         */
        private void add(@NotNull final Entry<T> entry) {
            this.groups.computeIfAbsent(new Slot(entry.namespace, entry.context), ignored -> new ArrayList<>())
                    .add(entry);
        }

        /**
         * Returns one exact group.
         *
         * @param namespace the namespace key
         * @param context the normalized context key
         * @return entries in declaration order, or {@code null}
         */
        @Nullable
        private List<Entry<T>> get(@NotNull final Namespace namespace, final int context) {
            return this.groups.get(new Slot(namespace, context));
        }
    }

    /**
     * Keys a per-name declaration group by namespace equality and normalized context.
     *
     * @param namespace the namespace key
     * @param context the normalized syntax context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Slot(@NotNull Namespace namespace, int context) {
    }

    /**
     * Collects accessible exact matches without allocating a candidate list for a single match.
     *
     * @param <T> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AccessibleHolder<T extends Symbol> {

        /**
         * First accessible candidate.
         */
        @Nullable
        private T first;

        /**
         * Candidates after the first, allocated only for an overload or ambiguity.
         */
        @Nullable
        private List<T> additional;

        /**
         * Creates an empty holder.
         */
        private AccessibleHolder() {
            this.first = null;
            this.additional = null;
        }

        /**
         * Records one accessible candidate.
         *
         * @param symbol the candidate
         */
        private void add(@NotNull final T symbol) {
            if (this.first == null) {
                this.first = symbol;
                return;
            }
            if (this.additional == null) {
                this.additional = new ArrayList<>();
            }
            this.additional.add(symbol);
        }

        /**
         * Reports whether no accessible candidate was recorded.
         *
         * @return {@code true} when empty
         */
        private boolean isEmpty() {
            return this.first == null;
        }

        /**
         * Builds the result kind selected by candidate count and namespace policy.
         *
         * @param namespace the lookup namespace
         * @return the non-empty resolution
         */
        @NotNull
        private Resolution<T> toResolution(@NotNull final Namespace namespace) {
            final T selected = Objects.requireNonNull(this.first, "first");
            if (this.additional == null) {
                return new Resolution.Found<>(selected);
            }
            final List<T> candidates = new ArrayList<>(this.additional.size() + 1);
            candidates.add(selected);
            candidates.addAll(this.additional);
            if (namespace.allowsOverloads()) {
                return new Resolution.Overloaded<>(candidates);
            }
            return new Resolution.Ambiguous<>(candidates);
        }
    }

    /**
     * Remembers the first visibility denial across an iterative scope walk.
     *
     * @param <T> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeniedHolder<T extends Symbol> {

        /**
         * First denied symbol.
         */
        @Nullable
        private T symbol;

        /**
         * First non-empty denial phrase.
         */
        @Nullable
        private String reason;

        /**
         * Creates an empty holder.
         */
        private DeniedHolder() {
            this.symbol = null;
            this.reason = null;
        }

        /**
         * Records a denial only when no earlier denial exists.
         *
         * @param candidate the denied symbol
         * @param denial the non-empty reason
         */
        private void setIfEmpty(@NotNull final T candidate, @NotNull final String denial) {
            if (this.symbol == null) {
                this.symbol = candidate;
                this.reason = denial;
            }
        }

        /**
         * Reports whether no denial was recorded.
         *
         * @return {@code true} when empty
         */
        private boolean isEmpty() {
            return this.symbol == null;
        }

        /**
         * Returns the recorded denied symbol.
         *
         * @return the first denied symbol
         */
        @NotNull
        private T symbol() {
            return Objects.requireNonNull(this.symbol, "symbol");
        }

        /**
         * Returns the recorded denial phrase.
         *
         * @return the first denial phrase
         */
        @NotNull
        private String reason() {
            return Objects.requireNonNull(this.reason, "reason");
        }
    }
}

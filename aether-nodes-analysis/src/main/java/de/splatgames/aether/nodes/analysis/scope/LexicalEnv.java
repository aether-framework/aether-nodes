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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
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
 * Represents an immutable declaration-before-use lexical environment.
 *
 * <h2>Persistence</h2>
 * Each {@link #with(Symbol)} call creates one immutable node pointing to the prior environment, so versions share their
 * bindings without copying them. A chain may optionally fall back to a frozen order-independent {@link Scope}. Two
 * environments compare equal only when they are the same instance; the no-hygiene empty environment is shared.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisLexicalEnv :
 * final LexicalEnv<Var> before = LexicalEnv.empty();
 * final LexicalEnv<Var> after = before.with(new Var(Name.of("length"), Ns.VALUE));
 * final Resolution<Var> resolved = after.resolve(Name.of("length"), Ns.VALUE);
 * return before.depth() + " " + after.depth() + " "
 *         + (resolved instanceof Resolution.Found<Var>(final Var symbol) ? symbol.name() : "missing");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Resolution</h2>
 * Bindings are inspected from innermost to outermost. In a namespace without overloads, the first exact key wins. In an
 * overload namespace, every matching environment binding is returned innermost first; any such binding hides matching
 * declarations in the outer scope. Missing-name suggestions are computed lazily from the same namespace and normalized
 * syntax context, retaining this immutable chain and its outer scope until first observation.
 *
 * <h2>Performance</h2>
 * Resolution is linear in environment depth plus outer-scope lookup. Visible-declaration queries scan the environment
 * and the outer scope. For more than about 64 sequential bindings, an order-independent {@link Scope} or
 * {@link Scope#resolveBefore(Name, Namespace, int, int)} usually provides a better lookup shape. Every chain walk is
 * iterative, is bounded by caller-held in-memory bindings, and does not accept cancellation.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when their symbols, hygiene policy, namespace implementations and frozen
 * outer scope inputs are thread-safe.
 *
 * @param <S> the declaration symbol type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Scope
 */
@Debug.Renderer(text = "toString()")
public final class LexicalEnv<S extends Symbol> {

    /**
     * Shared no-hygiene empty environment.
     */
    @NotNull
    private static final LexicalEnv<?> EMPTY = new LexicalEnv<>(
            new Base<>(Hygiene.NONE, null), null, null, null, null, SyntaxContext.ROOT, 0);

    /**
     * Shared chain metadata.
     */
    @NotNull
    private final Base<S> base;

    /**
     * Prior environment node, or {@code null} at the empty base.
     */
    @Nullable
    private final LexicalEnv<S> parent;

    /**
     * Binding symbol, or {@code null} at the empty base.
     */
    @Nullable
    private final S symbol;

    /**
     * Cached binding name, or {@code null} at the empty base.
     */
    @Nullable
    private final Name name;

    /**
     * Cached binding namespace, or {@code null} at the empty base.
     */
    @Nullable
    private final Namespace namespace;

    /**
     * Cached normalized syntax context.
     */
    private final int context;

    /**
     * Number of bindings from the empty base to this node.
     */
    private final int depth;

    /**
     * Creates one immutable environment node.
     *
     * @param base the shared chain metadata
     * @param parent the preceding node, or {@code null} for an empty environment
     * @param symbol the cached binding symbol, or {@code null}
     * @param name the cached binding name, or {@code null}
     * @param namespace the cached binding namespace, or {@code null}
     * @param context the cached normalized context
     * @param depth the binding count
     */
    private LexicalEnv(@NotNull final Base<S> base,
            @Nullable final LexicalEnv<S> parent,
            @Nullable final S symbol,
            @Nullable final Name name,
            @Nullable final Namespace namespace,
            final int context,
            final int depth) {
        this.base = base;
        this.parent = parent;
        this.symbol = symbol;
        this.name = name;
        this.namespace = namespace;
        this.context = context;
        this.depth = depth;
    }

    /**
     * Returns the shared empty environment without hygiene or an outer scope.
     *
     * @param <S> the declaration symbol type
     * @return the shared empty environment
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("unchecked")
    public static <S extends Symbol> LexicalEnv<S> empty() {
        return (LexicalEnv<S>) EMPTY;
    }

    /**
     * Creates an empty environment using a normalization policy.
     *
     * <p>{@link Hygiene#NONE} returns the shared result of {@link #empty()}.
     *
     * @param <S> the declaration symbol type
     * @param hygiene the policy applied to every binding and lookup
     * @return a fresh empty environment, or the shared no-hygiene environment
     * @throws NullPointerException if {@code hygiene} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static <S extends Symbol> LexicalEnv<S> empty(@NotNull final Hygiene hygiene) {
        Objects.requireNonNull(hygiene, "hygiene");
        if (hygiene == Hygiene.NONE) {
            return empty();
        }
        return new LexicalEnv<>(new Base<>(hygiene, null), null, null, null, null, SyntaxContext.ROOT, 0);
    }

    /**
     * Creates an empty environment that falls back to a frozen scope.
     *
     * <p>Only the supplied scope is checked immediately. An open ancestor is rejected later if a lookup or visible
     * query reaches it.
     *
     * @param <S> the declaration symbol type
     * @param outer the frozen fallback scope
     * @return a new empty environment over {@code outer}
     * @throws NullPointerException if {@code outer} is {@code null}
     * @throws IllegalStateException if {@code outer} is open
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <S extends Symbol> LexicalEnv<S> over(@NotNull final Scope<S> outer) {
        Objects.requireNonNull(outer, "outer");
        if (!outer.isFrozen()) {
            throw new IllegalStateException("outer scope is not frozen");
        }
        return new LexicalEnv<>(
                new Base<>(outer.hygiene(), outer), null, null, null, null, SyntaxContext.ROOT, 0);
    }

    /**
     * Adds one innermost binding and returns the new persistent environment.
     *
     * <p>The name and namespace accessors are read once. Without hygiene, the syntax-context accessor is not read. A
     * namespace without overloads shadows prior same-key bindings; an overload namespace retains them for lookup.
     *
     * @param symbol the symbol to bind
     * @return a new environment whose parent is this environment
     * @throws NullPointerException if {@code symbol} is {@code null}
     * @throws IllegalStateException if a symbol accessor returns {@code null} or the hygiene policy maps the root
     *         context away from the root
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LexicalEnv<S> with(@NotNull final S symbol) {
        Objects.requireNonNull(symbol, "symbol");
        final Name name = SymbolContracts.requireName(symbol);
        final Namespace namespace = SymbolContracts.requireNamespace(symbol);
        final int context = SymbolContracts.normalizedSymbolContext(this.base.hygiene, symbol, namespace);
        return new LexicalEnv<>(this.base, this, symbol, name, namespace, context, this.depth + 1);
    }

    /**
     * Resolves a root-context name from the innermost binding outward.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @return the resolution result
     * @throws NullPointerException if {@code name} or {@code namespace} is {@code null}
     * @throws IllegalStateException if a reached outer scope is open or the hygiene policy maps the root context away
     *         from the root
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final Name name, @NotNull final Namespace namespace) {
        return this.resolve(name, namespace, SyntaxContext.ROOT);
    }

    /**
     * Resolves a name from the innermost binding outward.
     *
     * <p>An outer scope is consulted only when no exact environment binding exists. Missing suggestions are lazy and
     * combine unshadowed environment bindings with unshadowed visible declarations from the outer scope.
     *
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @return the resolution result
     * @throws NullPointerException if {@code name} or {@code namespace} is {@code null}
     * @throws IllegalStateException if a reached outer scope is open or the hygiene policy maps the root context away
     *         from the root
     */
    @NotNull
    public Resolution<S> resolve(@NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        final int context = SymbolContracts.normalizeContext(this.base.hygiene, syntaxContext, namespace);
        final List<S> overloads = namespace.allowsOverloads() ? new ArrayList<>() : null;
        for (LexicalEnv<S> current = this; current.symbol != null; current = current.parentOrFail()) {
            if (name.equals(current.name) && SymbolContracts.sameNamespace(namespace, current.namespaceOrFail())
                    && context == current.context) {
                if (!namespace.allowsOverloads()) {
                    return new Resolution.Found<>(current.symbol);
                }
                Objects.requireNonNull(overloads, "overloads").add(current.symbol);
            }
        }
        if (overloads != null && !overloads.isEmpty()) {
            if (overloads.size() == 1) {
                return new Resolution.Found<>(overloads.getFirst());
            }
            return new Resolution.Overloaded<>(overloads);
        }
        if (this.base.outer != null) {
            final Resolution<S> outerResult = this.base.outer.resolveNormalizedOrNull(name, namespace, context);
            if (outerResult != null) {
                return outerResult;
            }
        }
        return Resolution.NotFound.lazy(name, () -> NameSuggestions.rank(
                name, this.collectVisible(namespace, context)));
    }

    /**
     * Lists visible bindings in a namespace across every normalized syntax context.
     *
     * @param namespace the namespace to list
     * @return an unmodifiable innermost-first list followed by unshadowed outer-scope declarations
     * @throws NullPointerException if {@code namespace} is {@code null}
     * @throws IllegalStateException if the outer scope chain contains an open scope
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final Namespace namespace) {
        Objects.requireNonNull(namespace, "namespace");
        return this.collectVisible(namespace, null);
    }

    /**
     * Lists visible bindings in one normalized syntax context of a namespace.
     *
     * @param namespace the namespace to list
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @return an unmodifiable innermost-first list followed by unshadowed outer-scope declarations
     * @throws NullPointerException if {@code namespace} is {@code null}
     * @throws IllegalStateException if the outer scope chain contains an open scope or the hygiene policy maps the root
     *         context away from the root
     */
    @NotNull
    @Unmodifiable
    public List<S> visible(@NotNull final Namespace namespace, final int syntaxContext) {
        Objects.requireNonNull(namespace, "namespace");
        final int context = SymbolContracts.normalizeContext(this.base.hygiene, syntaxContext, namespace);
        return this.collectVisible(namespace, context);
    }

    /**
     * Returns the number of persistent bindings.
     *
     * @return zero for an empty environment, otherwise the parent depth plus one
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Returns the chain's normalization policy.
     *
     * @return the exact policy supplied at the empty base or owned by the outer scope
     */
    @NotNull
    @Contract(pure = true)
    public Hygiene hygiene() {
        return this.base.hygiene;
    }

    /**
     * Returns the fallback scope.
     *
     * @return the frozen outer scope, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Scope<S> outer() {
        return this.base.outer;
    }

    /**
     * Returns a bounded summary containing only the innermost name and outer-scope summary.
     *
     * @return the environment depth, bounded innermost name and outer scope
     */
    @NotNull
    @Override
    public String toString() {
        final String innermost = this.name == null ? "none" : abbreviate(this.name.text());
        final String outerText = this.base.outer == null ? "none" : this.base.outer.toString();
        return "LexicalEnv[depth=" + this.depth + ", innermost=" + innermost + ", outer=" + outerText + "]";
    }

    /**
     * Collects environment and outer-scope declarations with the same shadowing semantics as lookup.
     *
     * @param namespace the namespace to list
     * @param requiredContext the normalized context, or {@code null} for all contexts
     * @return an immutable visible list
     */
    @NotNull
    private List<S> collectVisible(@NotNull final Namespace namespace,
            @Nullable final Integer requiredContext) {
        final List<S> result = new ArrayList<>();
        final Map<Name, Map<Integer, Boolean>> environmentKeys = new HashMap<>();
        final boolean overloads = namespace.allowsOverloads();
        for (LexicalEnv<S> current = this; current.symbol != null; current = current.parentOrFail()) {
            if (!SymbolContracts.sameNamespace(namespace, current.namespaceOrFail())
                    || requiredContext != null && current.context != requiredContext) {
                continue;
            }
            final Name currentName = current.nameOrFail();
            final Map<Integer, Boolean> contexts = environmentKeys.computeIfAbsent(
                    currentName, ignored -> new HashMap<>());
            if (overloads || !contexts.containsKey(current.context)) {
                result.add(current.symbol);
            }
            contexts.put(current.context, Boolean.TRUE);
        }

        if (this.base.outer != null) {
            final List<S> outerVisible = requiredContext == null
                    ? this.base.outer.visible(namespace)
                    : this.base.outer.visibleNormalized(namespace, requiredContext);
            for (final S outerSymbol : outerVisible) {
                final Name outerName = SymbolContracts.requireName(outerSymbol);
                final int outerContext = requiredContext == null
                        ? SymbolContracts.normalizedSymbolContext(
                                this.base.hygiene, outerSymbol, SymbolContracts.requireNamespace(outerSymbol))
                        : requiredContext;
                final Map<Integer, Boolean> contexts = environmentKeys.get(outerName);
                if (contexts == null || !contexts.containsKey(outerContext)) {
                    result.add(outerSymbol);
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the non-null parent of a binding node.
     *
     * @return the preceding environment node
     */
    @NotNull
    private LexicalEnv<S> parentOrFail() {
        return Objects.requireNonNull(this.parent, "parent");
    }

    /**
     * Returns the non-null cached binding name.
     *
     * @return the binding name
     */
    @NotNull
    private Name nameOrFail() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns the non-null cached binding namespace.
     *
     * @return the binding namespace
     */
    @NotNull
    private Namespace namespaceOrFail() {
        return Objects.requireNonNull(this.namespace, "namespace");
    }

    /**
     * Abbreviates text at 64 UTF-16 units without splitting a surrogate pair.
     *
     * @param text the non-null name text
     * @return the original text or a bounded ellipsis form
     */
    @NotNull
    private static String abbreviate(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(63)) && Character.isLowSurrogate(text.charAt(64))
                ? 63
                : 64;
        return text.substring(0, end) + "...";
    }

    /**
     * Holds immutable metadata shared by every node of one persistent chain.
     *
     * @param <T> the symbol type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Base<T extends Symbol> {

        /**
         * Normalization policy for every binding and lookup.
         */
        @NotNull
        private final Hygiene hygiene;

        /**
         * Optional frozen fallback scope.
         */
        @Nullable
        private final Scope<T> outer;

        /**
         * Captures chain metadata once.
         *
         * @param hygiene the normalization policy
         * @param outer the optional frozen outer scope
         */
        private Base(@NotNull final Hygiene hygiene, @Nullable final Scope<T> outer) {
            this.hygiene = hygiene;
            this.outer = outer;
        }
    }
}

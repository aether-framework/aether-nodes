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

package de.splatgames.aether.nodes.syntax.view;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Describes the syntax-node kinds accepted by one typed view and how accepted nodes are wrapped.
 *
 * <h2>Defining a view type</h2>
 * A concrete view record publishes one identity-bearing constant created with {@link #of(SyntaxKind, Function)} or
 * {@link #of(KindSet, Function)}. {@link #cast(SyntaxNode)} returns {@code null} for a rejected kind, while
 * {@link #require(SyntaxNode)} fails fast when grammar code requires the view.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=viewCast :
 * public record ConfFile(@NotNull SyntaxNode syntax) implements AstView {
 *
 *     @NotNull
 *     public static final ViewType<ConfFile> TYPE = ViewType.of(FILE, ConfFile::new);
 *
 *     @SuppressWarnings("RequireJavadocComplete")
 *     public ConfFile {
 *         AstView.requireKind(syntax, FILE);
 *     }
 * }
 *
 * public record Entry(@NotNull SyntaxNode syntax) implements Item {
 *
 *     @NotNull
 *     public static final ViewType<Entry> TYPE = ViewType.of(ENTRY, Entry::new);
 *
 *     @SuppressWarnings("RequireJavadocComplete")
 *     public Entry {
 *         AstView.requireKind(syntax, ENTRY);
 *     }
 *
 *     @Nullable
 *     public String name() {
 *         return this.tokenText(IDENT);
 *     }
 * }
 *
 * @NotNull
 * public static String viewCast() {
 *     final ConfFile file = ConfFile.TYPE.require(configTree().root());
 *     final Entry entry = file.child(Entry.TYPE);
 *     final String result = entry.tokenText(IDENT);
 *     // "debug"
 *     return result;
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Unions</h2>
 * {@link #union(ViewType, ViewType[])} combines disjoint alternatives, typically for a sealed view interface. Unions
 * are flattened when built. Acceptance remains a constant-time bitset test, while casting scans the fixed leaf list in
 * declaration order and invokes exactly one leaf wrapper.
 *
 * <h2>Identity</h2>
 * Descriptors use object identity for equality. Two descriptors that accept the same kind remain different logical
 * view types. This identity is also part of {@link ViewPtr} record equality.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A supplied wrap function must be safe for concurrent calls whenever its
 * descriptor is shared between threads. The function must return a view over the exact node it receives; that
 * relationship is trusted rather than inspected.
 *
 * @param <V> the view produced for accepted nodes
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AstView
 * @see ViewPtr
 */
@Debug.Renderer(text = "toString()")
public final class ViewType<V extends AstView> {

    /**
     * Contains every accepted node kind and establishes the one registry used by the descriptor.
     */
    @NotNull
    private final KindSet accepted;

    /**
     * Wraps accepted nodes for a leaf descriptor; unions retain {@code null}.
     */
    @Nullable
    private final Function<? super SyntaxNode, ? extends V> wrap;

    /**
     * Stores flattened leaf descriptors for a union; leaf descriptors retain {@code null}.
     */
    @Nullable
    private final ViewType<?>[] leaves;

    /**
     * Retains validated immutable state without exposing the union's owned array.
     *
     * @param accepted every accepted kind from one registry
     * @param wrap the leaf wrapper, or {@code null} for a union
     * @param leaves the owned flattened leaves, or {@code null} for a leaf
     */
    private ViewType(@NotNull final KindSet accepted,
                     @Nullable final Function<? super SyntaxNode, ? extends V> wrap,
                     @Nullable final ViewType<?>[] leaves) {
        this.accepted = accepted;
        this.wrap = wrap;
        this.leaves = leaves;
    }

    /**
     * Creates a descriptor for one node kind.
     *
     * <p>The wrapper is invoked only after the node kind has been accepted. It must return a non-null view over the
     * node passed to it.
     *
     * @param <V> the produced view type
     * @param kind the sole accepted node kind
     * @param wrap the function that creates a view over an accepted node
     * @return a new identity-bearing descriptor
     * @throws NullPointerException if {@code kind} or {@code wrap} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <V extends AstView> ViewType<V> of(@NotNull final SyntaxKind kind,
            @NotNull final Function<? super SyntaxNode, ? extends V> wrap) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(wrap, "wrap");
        requireNodeKind(kind);
        return new ViewType<>(KindSet.of(kind), wrap, null);
    }

    /**
     * Creates a descriptor for a non-empty set of node kinds.
     *
     * <p>The immutable set is retained rather than copied. Its ascending-id order determines which invalid member is
     * named if the set contains a token or trivia kind. The wrapper must return a non-null view over the exact node it
     * receives.
     *
     * @param <V> the produced view type
     * @param kinds the non-empty set of accepted node kinds from one registry
     * @param wrap the function that creates a view over an accepted node
     * @return a new identity-bearing descriptor
     * @throws NullPointerException if {@code kinds} or {@code wrap} is {@code null}
     * @throws IllegalArgumentException if {@code kinds} is empty or contains a non-node kind
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <V extends AstView> ViewType<V> of(@NotNull final KindSet kinds,
            @NotNull final Function<? super SyntaxNode, ? extends V> wrap) {
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(wrap, "wrap");
        if (kinds.isEmpty()) {
            throw new IllegalArgumentException("a view type must accept at least one node kind");
        }
        for (final SyntaxKind kind : kinds.toList()) {
            requireNodeKind(kind);
        }
        return new ViewType<>(kinds, wrap, null);
    }

    /**
     * Creates a descriptor whose accepted kinds are the disjoint union of one or more alternatives.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=viewUnion :
     * public sealed interface Item extends AstView permits Section, Entry {
     *
     *     @NotNull
     *     ViewType<Item> TYPE = ViewType.union(Section.TYPE, Entry.TYPE);
     * }
     *
     * @NotNull
     * public static @Unmodifiable List<String> viewUnion() {
     *     final ConfFile file = new ConfFile(configTree().root());
     *     final List<String> result = file.children(Item.TYPE).stream()
     *             .map(item -> switch (item) {
     *                 case Section section -> "section " + section.header().name();
     *                 case Entry entry -> "entry " + entry.name();
     *             })
     *             .toList();
     *     // ["section server", "entry debug"]
     *     return result;
     * }
     * }
     * <!-- @formatter:on -->
     *
     * <p>Alternatives must use one registry and may not accept the same kind. A cross-registry failure names the
     * offending alternative, both accepted kind sets, and the required repair. Nested unions are flattened, preserving
     * declaration order, so casting never recurses. A one-alternative union is valid and widens the view type.
     *
     * <p>A view record never reads a union constant from a static initializer. Such a read can expose a temporarily
     * {@code null} alternative during class initialization; the resulting exception names the alternative index and
     * this rule.
     *
     * @param <V> the common view supertype
     * @param first the required first alternative
     * @param rest additional alternatives in declaration order
     * @return a new identity-bearing union descriptor
     * @throws NullPointerException if {@code first}, {@code rest}, or an element of {@code rest} is {@code null}
     * @throws IllegalArgumentException if alternatives use different registries or accept an overlapping kind; a
     *                                  cross-registry message identifies both accepted kind sets and requires one
     *                                  shared registry
     */
    @NotNull
    @SafeVarargs
    @Contract(value = "_, _ -> new", pure = true)
    public static <V extends AstView> ViewType<V> union(@NotNull final ViewType<? extends V> first,
            @NotNull final ViewType<? extends V>... rest) {
        final ViewType<? extends V> checkedFirst = requireAlternative(first, 0);
        Objects.requireNonNull(rest, "rest");

        final List<ViewType<?>> alternatives = new ArrayList<>(rest.length + 1);
        alternatives.add(checkedFirst);
        final KindSet firstAccepted = checkedFirst.accepted;
        KindSet accepted = firstAccepted;
        for (int restIndex = 0; restIndex < rest.length; restIndex++) {
            final int alternativeIndex = restIndex + 1;
            final ViewType<? extends V> alternative = requireAlternative(rest[restIndex], alternativeIndex);
            requireSameRegistry(firstAccepted, alternative, alternativeIndex);
            final SyntaxKind overlap = firstOverlap(accepted, alternative.accepted);
            if (overlap != null) {
                final int previousIndex = indexAccepting(alternatives, overlap);
                throw new IllegalArgumentException("union alternatives " + previousIndex + " and "
                        + alternativeIndex + " both accept " + overlap.qualifiedName());
            }
            alternatives.add(alternative);
            accepted = accepted.union(alternative.accepted);
        }

        final List<ViewType<?>> leaves = new ArrayList<>();
        for (final ViewType<?> alternative : alternatives) {
            alternative.appendLeaves(leaves);
        }
        return new ViewType<>(accepted, null, leaves.toArray(ViewType<?>[]::new));
    }

    /**
     * Reports whether a kind belongs to the descriptor's registry and accepted set.
     *
     * <p>A kind from another registry returns {@code false}, even when its dense id collides with an accepted id. The
     * operation performs a constant-time registry and bitset test.
     *
     * @param kind the kind to test
     * @return {@code true} exactly for an accepted kind from the same registry
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public boolean accepts(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        return this.accepted.registry().equals(kind.registry()) && this.accepted.containsId(kind.id());
    }

    /**
     * Wraps an accepted node or returns {@code null} for a rejected node.
     *
     * <p>A node from another kind registry is rejected rather than throwing. A leaf descriptor performs one wrapper
     * call. A union scans its flattened leaf descriptors in declaration order, bounded by the alternative count fixed
     * when the union was created.
     *
     * @param node the node to test and possibly wrap
     * @return the wrapped view, or {@code null} when the node kind is not accepted
     * @throws NullPointerException if {@code node} is {@code null} or the selected wrap function returns {@code null}
     * @throws IllegalStateException if internal union state does not contain a leaf for an accepted kind
     */
    @Nullable
    @Contract(pure = true)
    public V cast(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        if (!this.accepts(node.kind())) {
            return null;
        }
        if (this.leaves == null) {
            return this.applyLeaf(node);
        }
        for (final ViewType<?> leaf : this.leaves) {
            if (leaf.accepted.containsId(node.kind().id())) {
                return castLeaf(leaf, node, this);
            }
        }
        throw new IllegalStateException("accepted kind has no union leaf: " + node.kind().qualifiedName());
    }

    /**
     * Wraps an accepted node element and rejects token elements with {@code null}.
     *
     * <p>The node overload is used when {@code element} is a {@link SyntaxNode}; every other permitted syntax element
     * is a token and returns {@code null}.
     *
     * @param element the node or token to test
     * @return the wrapped node view, or {@code null} for a rejected node or any token
     * @throws NullPointerException if {@code element} is {@code null} or a selected wrap function returns {@code null}
     * @throws IllegalStateException if internal union state does not contain a leaf for an accepted kind
     */
    @Nullable
    @Contract(pure = true)
    public V cast(@NotNull final SyntaxElement element) {
        Objects.requireNonNull(element, "element");
        return element instanceof SyntaxNode node ? this.cast(node) : null;
    }

    /**
     * Wraps a node whose kind is required to be accepted.
     *
     * @param node the node to test and wrap
     * @return the non-null wrapped view
     * @throws NullPointerException if {@code node} is {@code null} or the selected wrap function returns {@code null}
     * @throws IllegalStateException if the node kind is not accepted
     */
    @NotNull
    @Contract(pure = true)
    public V require(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        final V result = this.cast(node);
        if (result == null) {
            throw new IllegalStateException("expected a node accepted by " + this.accepted + ", got " + node);
        }
        return result;
    }

    /**
     * Returns a bounded ascending-id summary of accepted kind names.
     *
     * @return a summary such as {@code ViewType{SECTION, ENTRY}}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "ViewType" + this.accepted;
    }

    /**
     * Applies a leaf descriptor's wrapper and preserves the distinction between rejection and a broken wrapper.
     *
     * @param node the already accepted node
     * @return the non-null wrapped view
     * @throws NullPointerException if the wrapper returns {@code null}
     * @throws IllegalStateException if internal union construction selected a union as a leaf
     */
    @NotNull
    private V applyLeaf(@NotNull final SyntaxNode node) {
        final Function<? super SyntaxNode, ? extends V> function = this.wrap;
        if (function == null) {
            throw new IllegalStateException("union descriptor cannot be used as a leaf");
        }
        final V result = function.apply(node);
        if (result == null) {
            throw new NullPointerException("the wrap function of " + this + " returned null for " + node);
        }
        return result;
    }

    /**
     * Adds a leaf directly or expands the already-flattened leaves of a nested union.
     *
     * @param destination the construction-time leaf list
     */
    private void appendLeaves(@NotNull final List<ViewType<?>> destination) {
        if (this.leaves == null) {
            destination.add(this);
        } else {
            Collections.addAll(destination, this.leaves);
        }
    }

    /**
     * Validates one alternative and gives class-initialization cycles an actionable failure.
     *
     * @param <V> the common view supertype
     * @param alternative the possibly null alternative
     * @param index its zero-based index in the union call
     * @return the non-null alternative
     * @throws NullPointerException if {@code alternative} is {@code null}
     */
    @NotNull
    private static <V extends AstView> ViewType<? extends V> requireAlternative(
            @Nullable final ViewType<? extends V> alternative, final int index) {
        if (alternative == null) {
            throw new NullPointerException("union alternative " + index
                    + " is null: a view type constant is null while its class is initializing, so a view record must "
                    + "not read a union constant from a static initializer");
        }
        return alternative;
    }

    /**
     * Rejects a token or trivia kind because an {@link AstView} always wraps a node.
     *
     * @param kind the kind to validate
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     */
    private static void requireNodeKind(@NotNull final SyntaxKind kind) {
        if (!kind.isNode()) {
            throw new IllegalArgumentException(
                    "node kind required for a view, got " + kind.qualifiedName());
        }
    }

    /**
     * Requires one alternative to use the registry established by alternative zero.
     *
     * <p>The message renders the exact fixed accepted-kind sets of the conflicting alternative and alternative zero,
     * so it identifies the conflict deterministically and tells callers to use one registry.
     *
     * @param firstAccepted the kinds accepted by alternative zero and their required registry
     * @param alternative the alternative to validate
     * @param index its zero-based index in the union call
     * @throws IllegalArgumentException if the alternative belongs to another registry
     */
    private static void requireSameRegistry(@NotNull final KindSet firstAccepted,
                                            @NotNull final ViewType<?> alternative,
                                            final int index) {
        if (!firstAccepted.registry().equals(alternative.accepted.registry())) {
            throw new IllegalArgumentException("union alternative " + index + " accepts "
                    + alternative.accepted + ", but alternative 0 accepts " + firstAccepted
                    + "; all union alternatives must use kinds from one registry");
        }
    }

    /**
     * Finds the lowest-id kind accepted by both sets after their registries have been validated.
     *
     * @param accumulated the kinds accepted by preceding alternatives
     * @param candidate the kinds accepted by the next alternative
     * @return the first overlapping kind in ascending id order, or {@code null}
     */
    @Nullable
    private static SyntaxKind firstOverlap(@NotNull final KindSet accumulated,
                                           @NotNull final KindSet candidate) {
        for (final SyntaxKind kind : candidate.toList()) {
            if (accumulated.containsId(kind.id())) {
                return kind;
            }
        }
        return null;
    }

    /**
     * Locates the preceding top-level alternative that accepts an overlapping kind.
     *
     * @param alternatives the validated alternatives in declaration order
     * @param kind the overlapping kind from their shared registry
     * @return the zero-based index of the first accepting alternative
     * @throws IllegalStateException if construction invariants have been violated
     */
    private static int indexAccepting(@NotNull final List<ViewType<?>> alternatives,
                                      @NotNull final SyntaxKind kind) {
        for (int index = 0; index < alternatives.size(); index++) {
            if (alternatives.get(index).accepted.containsId(kind.id())) {
                return index;
            }
        }
        throw new IllegalStateException("overlap has no preceding alternative: " + kind.qualifiedName());
    }

    /**
     * Applies a flattened leaf and narrows the result according to the union factory's generic constraint.
     *
     * @param <V> the union's common view type
     * @param leaf the selected leaf descriptor
     * @param node the accepted node
     * @param owner the union whose failure message identifies the requested type
     * @return the non-null wrapped view
     * @throws NullPointerException if the leaf wrapper returns {@code null}
     * @throws IllegalStateException if construction retained a union as a leaf
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <V extends AstView> V castLeaf(@NotNull final ViewType<?> leaf,
                                                  @NotNull final SyntaxNode node,
                                                  @NotNull final ViewType<V> owner) {
        final Function<? super SyntaxNode, ?> function = leaf.wrap;
        if (function == null) {
            throw new IllegalStateException("union descriptor retained a non-leaf alternative");
        }
        final Object result = function.apply(node);
        if (result == null) {
            throw new NullPointerException("the wrap function of " + owner + " returned null for " + node);
        }
        return (V) result;
    }
}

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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Provides typed access to one positioned node in a lossless syntax tree.
 *
 * <h2>Defining views</h2>
 * A view is a user-defined record whose only component is named {@code syntax} and has type {@link SyntaxNode}. The
 * record implements {@code AstView}, defines a {@link ViewType} constant, and writes grammar-specific accessors by
 * composing the default methods. Keeping exactly one component gives views the value equality of their red syntax
 * nodes, so equal views can be used as map keys.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=viewChildren :
 * public record Section(@NotNull SyntaxNode syntax) implements Item {
 *
 *     @NotNull
 *     public static final ViewType<Section> TYPE = ViewType.of(SECTION, Section::new);
 *
 *     @SuppressWarnings("RequireJavadocComplete")
 *     public Section {
 *         AstView.requireKind(syntax, SECTION);
 *     }
 *
 *     @Nullable
 *     public Header header() {
 *         return this.child(Header.TYPE);
 *     }
 *
 *     @NotNull
 *     public @Unmodifiable List<Entry> entries() {
 *         return this.children(Entry.TYPE);
 *     }
 * }
 *
 * @NotNull
 * public static @Unmodifiable List<String> viewChildren() {
 *     final ConfFile file = new ConfFile(configTree().root());
 *     final List<String> result = file.children(Item.TYPE).stream()
 *             .map(view -> view.kind().name())
 *             .toList();
 *     // ["SECTION", "ENTRY"]
 *     return result;
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Missing and malformed structure</h2>
 * Accessors inspect direct children only. A missing child or token is represented by {@code null}; a repeated child
 * accessor returns an empty unmodifiable list. Error nodes participate like any other node only when their kind is
 * accepted by the requested type. These operations do not report diagnostics and do not throw for malformed trees.
 *
 * <h2>Compatibility</h2>
 * Language-defined records implement the contract directly. Methods added after the initial release are therefore
 * default methods; implementations are never required to add a method merely to remain binary compatible.
 *
 * <h2>Thread safety</h2>
 * Default methods hold no state. A single-component record over the immutable {@link SyntaxNode} is immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ViewType
 * @see ViewPtr
 */
@Debug.Renderer(text = "syntax().toString()")
public interface AstView {

    /**
     * Returns the positioned node wrapped by the view.
     *
     * <p>An implementation returns the record's sole component without substitution. In particular, a wrap function
     * must not return a view over a node other than the node it received.
     *
     * @return the non-null wrapped syntax node
     */
    @NotNull
    @Contract(pure = true)
    SyntaxNode syntax();

    /**
     * Returns the registered kind of the wrapped node.
     *
     * @return the wrapped node kind
     */
    @NotNull
    @Contract(pure = true)
    default SyntaxKind kind() {
        return this.syntax().kind();
    }

    /**
     * Returns the wrapped node's semantic range with boundary trivia excluded.
     *
     * <p>The range is half-open and measured in zero-based UTF-16 code units. A node with no descendant token has an
     * empty range at its complete start.
     *
     * @return the semantic range
     */
    @NotNull
    @Contract(pure = true)
    default TextRange range() {
        return this.syntax().range();
    }

    /**
     * Materializes the wrapped node's semantic text with boundary trivia excluded.
     *
     * <p>The operation has the same iterative linear cost as {@link SyntaxNode#text()} and does not cache the result.
     * A token-less node returns the empty string.
     *
     * @return the semantic text
     */
    @NotNull
    @Contract(pure = true)
    default String text() {
        return this.syntax().text();
    }

    /**
     * Returns the first direct node child accepted by a view type.
     *
     * <p>Tokens are never candidates. Direct elements are inspected in document order, and only the selected node is
     * wrapped. The operation is linear in the wrapped node's direct element count.
     *
     * @param <V> the requested child-view type
     * @param type the descriptor that selects and wraps the child
     * @return the first matching view, or {@code null} when no direct node child matches
     * @throws NullPointerException if {@code type} is {@code null} or its selected wrap function returns
     * {@code null}
     */
    @Nullable
    @Contract(pure = true)
    default <V extends AstView> V child(@NotNull final ViewType<V> type) {
        Objects.requireNonNull(type, "type");
        final SyntaxNode node = this.syntax();
        for (int elementIndex = 0; elementIndex < node.elementCount(); elementIndex++) {
            final SyntaxElement element = node.element(elementIndex);
            if (element instanceof SyntaxNode child && type.accepts(child.kind())) {
                return type.cast(child);
            }
        }
        return null;
    }

    /**
     * Returns one matching direct node child by its index among accepted children.
     *
     * <p>The index is zero-based after tokens and rejected nodes have been skipped. Only the selected node is wrapped;
     * requesting index zero is equivalent to {@link #child(ViewType)}. The operation is linear in the wrapped node's
     * direct element count.
     *
     * @param <V> the requested child-view type
     * @param type the descriptor that selects and wraps children
     * @param index the zero-based index among accepted direct node children
     * @return the indexed matching view, or {@code null} when fewer matching children exist
     * @throws NullPointerException if {@code type} is {@code null} or its selected wrap function returns
     * {@code null}
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @Nullable
    @Contract(pure = true)
    default <V extends AstView> V nthChild(@NotNull final ViewType<V> type,
                                           @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.requireNonNull(type, "type");
        if (index < 0) {
            throw new IllegalArgumentException("child index must be non-negative, got " + index);
        }
        final SyntaxNode node = this.syntax();
        int matchIndex = 0;
        for (int elementIndex = 0; elementIndex < node.elementCount(); elementIndex++) {
            final SyntaxElement element = node.element(elementIndex);
            if (element instanceof SyntaxNode child && type.accepts(child.kind())) {
                if (matchIndex == index) {
                    return type.cast(child);
                }
                matchIndex++;
            }
        }
        return null;
    }

    /**
     * Materializes every direct node child accepted by a view type.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=viewChildren :
     * public record Section(@NotNull SyntaxNode syntax) implements Item {
     *
     *     @NotNull
     *     public static final ViewType<Section> TYPE = ViewType.of(SECTION, Section::new);
     *
     *     @SuppressWarnings("RequireJavadocComplete")
     *     public Section {
     *         AstView.requireKind(syntax, SECTION);
     *     }
     *
     *     @Nullable
     *     public Header header() {
     *         return this.child(Header.TYPE);
     *     }
     *
     *     @NotNull
     *     public @Unmodifiable List<Entry> entries() {
     *         return this.children(Entry.TYPE);
     *     }
     * }
     *
     * @NotNull
     * public static @Unmodifiable List<String> viewChildren() {
     *     final ConfFile file = new ConfFile(configTree().root());
     *     final List<String> result = file.children(Item.TYPE).stream()
     *             .map(view -> view.kind().name())
     *             .toList();
     *     // ["SECTION", "ENTRY"]
     *     return result;
     * }
     * }
     * <!-- @formatter:on -->
     *
     * <p>Tokens and rejected nodes are skipped. Matching children retain document order and are each passed exactly
     * once to {@link ViewType#cast(SyntaxNode)}. A selected wrapper returning {@code null} causes that method's
     * {@link NullPointerException} rather than inserting a {@code null} list element. The returned list is a fresh
     * unmodifiable snapshot and is empty when no direct node child matches. The operation is linear in the wrapped
     * node's direct element count.
     *
     * @param <V> the requested child-view type
     * @param type the descriptor that selects and wraps children
     * @return a new unmodifiable list of matching direct child views in document order
     * @throws NullPointerException if {@code type} is {@code null} or a selected wrap function returns
     * {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    default <V extends AstView> @Unmodifiable List<V> children(@NotNull final ViewType<V> type) {
        Objects.requireNonNull(type, "type");
        final SyntaxNode node = this.syntax();
        final List<V> result = new ArrayList<>();
        for (int elementIndex = 0; elementIndex < node.elementCount(); elementIndex++) {
            final SyntaxElement element = node.element(elementIndex);
            if (element instanceof SyntaxNode child && type.accepts(child.kind())) {
                result.add(type.cast(child));
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the first direct token child with the requested kind.
     *
     * <p>The search delegates to {@link SyntaxNode#token(SyntaxKind)} and therefore compares kind identity.
     *
     * @param kind the requested token kind
     * @return the first matching direct token, or {@code null} when absent
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    default SyntaxToken token(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        return this.syntax().token(kind);
    }

    /**
     * Returns the first direct token child contained in a kind set.
     *
     * <p>A set from another registry matches no token and returns {@code null}.
     *
     * @param kinds the accepted token kinds
     * @return the first matching direct token, or {@code null} when absent
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    default SyntaxToken token(@NotNull final KindSet kinds) {
        Objects.requireNonNull(kinds, "kinds");
        return this.syntax().token(kinds);
    }

    /**
     * Returns the text of the first direct token child with the requested kind.
     *
     * <p>An absent token returns {@code null}. A present zero-width token returns the empty string, preserving the
     * distinction between absence and an empty spelling.
     *
     * @param kind the requested token kind
     * @return the matching token text, which may be empty, or {@code null} when absent
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    default String tokenText(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        final SyntaxToken token = this.syntax().token(kind);
        return token == null ? null : token.text();
    }

    /**
     * Validates the kind wrapped by a view record's compact constructor.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=viewRequireKind :
     * public record Header(@NotNull SyntaxNode syntax) implements AstView {
     *
     *     @NotNull
     *     public static final ViewType<Header> TYPE = ViewType.of(HEADER, Header::new);
     *
     *     @SuppressWarnings("RequireJavadocComplete")
     *     public Header {
     *         AstView.requireKind(syntax, HEADER);
     *     }
     *
     *     @Nullable
     *     public String name() {
     *         return this.tokenText(IDENT);
     *     }
     * }
     *
     * public static void viewRequireKind() {
     *     final SyntaxNode section = configTree().root().child(SECTION);
     *     new Header(section.child(HEADER));
     * }
     * }
     * <!-- @formatter:on -->
     *
     * <p>Kind identity is used rather than a name or dense id, so kinds from different registries never match. The
     * returned node is the original instance and supports assignment form in a compact constructor.
     *
     * @param node the node supplied to the view record
     * @param kind the one kind accepted by that record
     * @return {@code node} unchanged when its kind matches
     * @throws NullPointerException if {@code node} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if the node has another kind
     */
    @NotNull
    @Contract(value = "_, _ -> param1", pure = true)
    static SyntaxNode requireKind(@NotNull final SyntaxNode node, @NotNull final SyntaxKind kind) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(kind, "kind");
        if (!node.kind().equals(kind)) {
            throw new IllegalArgumentException(
                    "expected " + kind.qualifiedName() + " view node, got " + node);
        }
        return node;
    }
}

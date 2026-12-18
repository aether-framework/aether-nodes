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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxNodePtr;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies a typed view by a syntax-node pointer and the descriptor that wraps a resolved node.
 *
 * <h2>Usage</h2>
 * A pointer can resolve in another tree with the same positioned text shape. Resolution first applies the
 * {@link SyntaxNodePtr} search and then wraps the result through the retained {@link ViewType}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=viewPointer :
 * final ConfFile first = new ConfFile(configTree().root());
 * final Entry entry = first.child(Entry.TYPE);
 * final ViewPtr<Entry> pointer = ViewPtr.of(entry, Entry.TYPE);
 * final ConfFile second = new ConfFile(configTree().root());
 * final String result = pointer.resolve(second.syntax().tree()).name();
 * // "debug"
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <p>A pointer is not edit-aware. After a structural change it can fail to resolve or identify a different node that
 * acquired the same kind and semantic range.
 *
 * <h2>Equality and compatibility</h2>
 * Record equality compares the syntax-node pointer structurally and the view descriptor by identity. Two pointers
 * using separately created descriptors are unequal even when those descriptors accept the same kinds. The hash code
 * derives solely from the structural syntax-node pointer, so it is deterministic and separately created descriptors
 * can share a hash code. The generated string representation is one line and bounded because both components have
 * bounded representations. The two-component record shape is frozen; no component is added in a later release.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe. Resolution is safe concurrently when the retained descriptor's wrap
 * function is safe for concurrent calls.
 *
 * @param <V> the resolved view type
 * @param ptr the kind-and-semantic-range pointer used for resolution
 * @param type the identity-bearing descriptor used to wrap a resolved node
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxNodePtr
 * @see ViewType
 */
public record ViewPtr<V extends AstView>(@NotNull SyntaxNodePtr ptr, @NotNull ViewType<V> type) {

    /**
     * Validates non-null components and requires the descriptor to accept the pointer kind.
     *
     * @throws NullPointerException if {@code ptr} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} does not accept {@code ptr}'s kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ViewPtr {
        Objects.requireNonNull(ptr, "ptr");
        Objects.requireNonNull(type, "type");
        if (!type.accepts(ptr.kind())) {
            throw new IllegalArgumentException(
                    "a view pointer of " + type + " cannot point at " + ptr.kind().qualifiedName());
        }
    }

    /**
     * Captures a view's node kind and semantic range together with its descriptor.
     *
     * @param <V> the view type
     * @param view the positioned view to describe
     * @param type the descriptor that must accept the view's node kind
     * @return a new typed pointer independent of the source tree's identity
     * @throws NullPointerException if {@code view} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} does not accept the view's node kind
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <V extends AstView> ViewPtr<V> of(@NotNull final V view, @NotNull final ViewType<V> type) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(type, "type");
        return new ViewPtr<>(SyntaxNodePtr.of(view.syntax()), type);
    }

    /**
     * Compares the syntax-node pointer structurally and the view descriptor by identity.
     *
     * @param other the object to compare
     * @return {@code true} when both pointers are equal and retain the same descriptor instance
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final ViewPtr<?> that
                && this.ptr.equals(that.ptr)
                && this.type == that.type;
    }

    /**
     * Returns a deterministic hash derived solely from the structural syntax-node pointer.
     *
     * <p>Descriptor identity remains part of equality but is deliberately excluded from this hash. Consequently,
     * pointers with different descriptors can share a hash code.
     *
     * @return the deterministic syntax-node-pointer hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.ptr.hashCode();
    }

    /**
     * Resolves the outermost matching node in document order and wraps it as the retained type.
     *
     * <p>The search inherits {@link SyntaxNodePtr#resolve(SyntaxTree)} semantics and has linear worst-case cost in the
     * tree's node count. It is iterative and does not consume call-stack depth.
     *
     * @param tree the tree to search
     * @return the wrapped matching node, or {@code null} when no node has the pointer's kind and semantic range
     * @throws NullPointerException if {@code tree} is {@code null} or the descriptor's wrap function returns
     * {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public V resolve(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        final SyntaxNode node = this.ptr.resolve(tree);
        return node == null ? null : this.type.cast(node);
    }
}

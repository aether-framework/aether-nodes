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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Binds one immutable green root to an optional source unit and exposes its positioned root cursor.
 *
 * <h2>Attachment and identity</h2>
 * A detached tree has no source unit, so its elements expose ranges but cannot produce source spans. Calling
 * {@link #withUnit(SourceId)} creates another tree sharing the green root. Trees deliberately retain identity equality;
 * cursors from distinct tree objects are never equal even when both trees share the same green root and source unit.
 *
 * <h2>Text</h2>
 * {@link #text()} reproduces all token text and trivia in one iterative pass. It is linear in the returned number of
 * UTF-16 code units and does not cache the result. {@link #textLength()} is constant-time. Cancellable whole-tree work
 * can use {@link SyntaxTraversal#elements()} with a cancellation policy.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=redNavigate :
 * final GreenNode green = GreenNode.of(
 *         FILE,
 *         List.of(GreenToken.of(IDENT, "name")));
 * final SyntaxTree tree = SyntaxTree.detached(green);
 * final SyntaxToken name = tree.root().token(IDENT);
 * final List<Object> result = List.of(name.text(), name.range(), name.fullRange());
 * // ["name", TextRange[start=0, end=4], TextRange[start=0, end=4]]
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. {@link #root()} returns the same safely published cursor on every call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxNode
 * @see de.splatgames.aether.nodes.syntax.green.GreenNode
 */
public final class SyntaxTree {

    /**
     * Position-independent root shared by every cursor of the tree.
     */
    @NotNull
    private final GreenNode green;

    /**
     * Source unit attached to the root, or {@code null} for a detached tree.
     */
    @Nullable
    private final SourceId unit;

    /**
     * Eagerly created root cursor used as the entry point for navigation.
     */
    @NotNull
    private final SyntaxNode root;

    /**
     * Creates a tree and its root cursor without exposing a partially initialized instance.
     *
     * @param green the position-independent root
     * @param unit the attached source unit, or {@code null} for a detached tree
     * @throws NullPointerException if {@code green} is {@code null}
     */
    private SyntaxTree(@NotNull final GreenNode green, @Nullable final SourceId unit) {
        this.green = Objects.requireNonNull(green, "green");
        this.unit = unit;
        this.root = new SyntaxNode(this, null, this.green, 0, -1);
    }

    /**
     * Creates a tree over a green root, optionally attached to a source unit.
     *
     * <p>Passing {@code null} as the unit has the same effect as {@link #detached(GreenNode)}.
     *
     * @param root the position-independent root node
     * @param unit the source unit, or {@code null} to keep the tree detached
     * @return a new tree sharing {@code root}
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static SyntaxTree of(@NotNull final GreenNode root, @Nullable final SourceId unit) {
        return new SyntaxTree(Objects.requireNonNull(root, "root"), unit);
    }

    /**
     * Creates a tree whose elements have ranges but no source spans.
     *
     * @param root the position-independent root node
     * @return a new detached tree sharing {@code root}
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SyntaxTree detached(@NotNull final GreenNode root) {
        return new SyntaxTree(Objects.requireNonNull(root, "root"), null);
    }

    /**
     * Returns the position-independent root shared by the tree.
     *
     * @return the green root
     */
    @NotNull
    @Contract(pure = true)
    public GreenNode green() {
        return this.green;
    }

    /**
     * Returns the positioned entry point for navigation.
     *
     * @return the root cursor, whose parent is {@code null} and parent index is {@code -1}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxNode root() {
        return this.root;
    }

    /**
     * Returns the source unit attached to the tree.
     *
     * @return the source unit, or {@code null} when detached
     */
    @Nullable
    @Contract(pure = true)
    public SourceId unit() {
        return this.unit;
    }

    /**
     * Creates another tree over the same green root with the requested source attachment.
     *
     * <p>The returned tree has a distinct identity, so none of its cursors compare equal to cursors of the receiver.
     *
     * @param unit the source unit, or {@code null} to detach the result
     * @return a new tree sharing the green root
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxTree withUnit(@Nullable final SourceId unit) {
        return new SyntaxTree(this.green, unit);
    }

    /**
     * Materializes exact full text including every trivia piece.
     *
     * <p>The operation is iterative and linear in the returned UTF-16 length. The result is not cached.
     *
     * @return the lossless text represented by the root
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.green.text();
    }

    /**
     * Returns the exact full-text length in UTF-16 code units without traversing the tree.
     *
     * @return the non-negative full-text length
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int textLength() {
        return this.green.textLength();
    }

    /**
     * Returns a bounded description containing attachment, root kind and text length but no tree text.
     *
     * @return a one-line bounded description
     */
    @NotNull
    @Override
    public String toString() {
        final String attachment = this.unit == null ? "detached" : this.unit.toString();
        return "SyntaxTree[unit=" + attachment + ", root=" + this.green.kind().name()
                + ", length=" + this.textLength() + "]";
    }
}

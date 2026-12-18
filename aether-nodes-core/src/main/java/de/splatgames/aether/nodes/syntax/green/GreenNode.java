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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.internal.ChildList;
import de.splatgames.aether.nodes.syntax.green.internal.GreenHash;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Stores an immutable syntax-node kind and its position-independent children.
 *
 * <p>Children remain in document order. Full text is their exact concatenation, and each child's offset is relative to
 * the node start. Factories defensively copy incoming lists and never intern; {@link GreenCache#node(SyntaxKind, List)}
 * can share eligible small nodes. Ordinary equality remains identity, while
 * {@link #isEquivalentTo(GreenElement)} compares structure.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The child view is unmodifiable and cannot expose the retained array.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GreenElement
 * @see GreenBuilder
 */
@Debug.Renderer(text = "toString()", childrenArray = "children().toArray()", hasChildren = "childCount() > 0")
public final class GreenNode implements GreenElement {

    /**
     * Selects a precomputed offset table for nodes whose preceding-child scan would no longer be small.
     */
    private static final int WIDE_NODE_THRESHOLD = 8;

    /**
     * Stores the validated node kind.
     */
    @NotNull
    private final SyntaxKind kind;

    /**
     * Stores the checked concatenated child text length.
     */
    private final int textLength;

    /**
     * Packs the 24-bit structural hash and immutable error/shareability flags.
     */
    private final int flagsAndHash;

    /**
     * Owns the immutable children in document order.
     */
    @NotNull
    private final GreenElement[] children;

    /**
     * Stores relative child starts for wide nodes and remains absent for narrow nodes.
     */
    @Nullable
    private final int[] offsets;

    /**
     * Creates a node around an owned array and computes all immutable metadata.
     *
     * @param kind the validated node kind
     * @param children the owned child array
     * @param shareable whether cache-created parents may intern above the node
     * @throws NullPointerException if {@code kind}, {@code children} or an element is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node or the full text length exceeds
     *         {@link Integer#MAX_VALUE}
     */
    GreenNode(@NotNull final SyntaxKind kind, @NotNull final GreenElement[] children, final boolean shareable) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.children = Objects.requireNonNull(children, "children");
        requireNodeKind(this.kind);
        final int[] computedOffsets = this.children.length >= WIDE_NODE_THRESHOLD
                ? new int[this.children.length] : null;
        int length = 0;
        for (int index = 0; index < this.children.length; index++) {
            final GreenElement child = Objects.requireNonNull(this.children[index], "children[" + index + "]");
            if (computedOffsets != null) {
                computedOffsets[index] = length;
            }
            try {
                length = Math.addExact(length, child.textLength());
            } catch (final ArithmeticException exception) {
                throw lengthOverflow(exception);
            }
        }
        this.textLength = length;
        this.offsets = computedOffsets;
        int flags = this.kind.isError() ? GreenHash.FLAG_CONTAINS_ERROR : 0;
        flags |= GreenElements.errorFlag(this.children, 0, this.children.length);
        if (shareable) {
            flags |= GreenHash.FLAG_SHAREABLE;
        }
        this.flagsAndHash = GreenHash.pack(
                GreenElements.nodeHash(this.kind, this.children, 0, this.children.length), flags);
    }

    /**
     * Creates a non-interned node after defensively copying the complete child list.
     *
     * @param kind the node kind
     * @param children children in document order, possibly empty
     * @return a new node identity
     * @throws NullPointerException if {@code kind}, {@code children} or an element is {@code null}; an element message
     *         names its index
     * @throws IllegalArgumentException if {@code kind} is not a node or the full text length exceeds
     *         {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static GreenNode of(@NotNull final SyntaxKind kind,
                               @NotNull final List<? extends GreenElement> children) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(children, "children");
        requireNodeKind(kind);
        return new GreenNode(kind, copyChildren(children, "children"), false);
    }

    /**
     * Returns the fixed number of children.
     *
     * @return the child count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int childCount() {
        return this.children.length;
    }

    /**
     * Returns one child identity in document order.
     *
     * @param index the zero-based child index
     * @return the retained child
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..childCount()-1}
     */
    @NotNull
    @Contract(pure = true)
    public GreenElement child(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        return this.children[Objects.checkIndex(index, this.children.length)];
    }

    /**
     * Returns an unmodifiable random-access view over the retained children without copying them.
     *
     * <p>A fresh small view object is allocated for each call. Structural list equality compares child identities
     * because green elements themselves retain identity equality.
     *
     * @return the fixed child sequence in document order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<GreenElement> children() {
        return new ChildList(this.children);
    }

    /**
     * Returns a child's start relative to the node start in UTF-16 code units.
     *
     * <p>The first child starts at zero. Narrow nodes sum preceding child lengths; wide nodes read an offset
     * computed at construction.
     *
     * @param index the zero-based child index
     * @return the sum of full text lengths of preceding children
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..childCount()-1}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int childOffset(
            @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.checkIndex(index, this.children.length);
        if (this.offsets != null) {
            return this.offsets[index];
        }
        int result = 0;
        for (int childIndex = 0; childIndex < index; childIndex++) {
            result += this.children[childIndex].textLength();
        }
        return result;
    }

    /**
     * Copies the node with one child identity replaced, without interning the result.
     *
     * @param index the child index to replace
     * @param replacement the replacement element
     * @return a new node identity even when {@code replacement} is the current child
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..childCount()-1}
     * @throws IllegalArgumentException if the replacement makes full text exceed {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public GreenNode withChild(final int index, @NotNull final GreenElement replacement) {
        Objects.checkIndex(index, this.children.length);
        Objects.requireNonNull(replacement, "replacement");
        final GreenElement[] copy = this.children.clone();
        copy[index] = replacement;
        return new GreenNode(this.kind, copy, false);
    }

    /**
     * Copies the node with a half-open child range replaced by a defensively copied sequence.
     *
     * <p>An empty range inserts, an empty replacement deletes, and an empty range at {@link #childCount()} appends.
     * The result always has a new identity and is not interned.
     *
     * @param from the inclusive first replaced child index
     * @param to the exclusive last replaced child index
     * @param replacement replacement children in document order
     * @return a new node identity
     * @throws NullPointerException if {@code replacement} or an element is {@code null}
     * @throws IndexOutOfBoundsException if {@code from} and {@code to} do not describe a valid half-open range
     * @throws IllegalArgumentException if the resulting child count or text length exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public GreenNode withChildren(final int from, final int to,
                                  @NotNull final List<? extends GreenElement> replacement) {
        Objects.requireNonNull(replacement, "replacement");
        Objects.checkFromToIndex(from, to, this.children.length);
        final long count = (long) this.children.length - (to - from) + replacement.size();
        if (count > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("green child count exceeds Integer.MAX_VALUE");
        }
        final GreenElement[] result = new GreenElement[(int) count];
        System.arraycopy(this.children, 0, result, 0, from);
        for (int index = 0; index < replacement.size(); index++) {
            result[from + index] = Objects.requireNonNull(
                    replacement.get(index), "replacement[" + index + "]");
        }
        System.arraycopy(this.children, to, result, from + replacement.size(), this.children.length - to);
        return new GreenNode(this.kind, result, false);
    }

    /**
     * Returns the retained registered node kind.
     *
     * @return the node kind
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.kind;
    }

    /**
     * Returns the checked concatenated child-text length.
     *
     * @return the full subtree length in UTF-16 code units
     */
    @Override
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int textLength() {
        return this.textLength;
    }

    /**
     * Reports whether the own kind or any descendant kind is an error kind.
     *
     * @return {@code true} when the subtree contains an error category
     */
    @Override
    @Contract(pure = true)
    public boolean containsError() {
        return (GreenHash.flagsOf(this.flagsAndHash) & GreenHash.FLAG_CONTAINS_ERROR) != 0;
    }

    /**
     * Materializes exact descendant token text in document order.
     *
     * @return the lossless subtree text
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text() {
        final StringBuilder result = new StringBuilder(this.textLength);
        this.writeText(result);
        return result.toString();
    }

    /**
     * Appends exact descendant token text iteratively without changing existing destination contents.
     *
     * @param out the mutable destination
     * @throws NullPointerException if {@code out} is {@code null}
     */
    @Override
    @Contract(mutates = "param1")
    public void writeText(@NotNull final StringBuilder out) {
        GreenElements.writeText(Objects.requireNonNull(out, "out"), this);
    }

    /**
     * Compares exact token and node structure independently of interning.
     *
     * @param other the element to compare
     * @return {@code true} when both structures are equivalent
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean isEquivalentTo(@NotNull final GreenElement other) {
        return GreenElements.isEquivalentTo(this, Objects.requireNonNull(other, "other"));
    }

    /**
     * Returns one bounded single-line representation without traversing descendants.
     *
     * @return kind name, full text length and child count
     */
    @NotNull
    @Override
    public String toString() {
        return this.kind.name() + " len=" + this.textLength + " children=" + this.children.length;
    }

    /**
     * Returns the stored 24-bit structural hash for package-level dispatch.
     *
     * @return the non-negative stored hash
     */
    @Contract(pure = true)
    int storedHash() {
        return GreenHash.hashOf(this.flagsAndHash);
    }

    /**
     * Reports whether the node may participate as a child in further node interning.
     *
     * @return {@code true} for a cache-interned eligible node
     */
    @Contract(pure = true)
    boolean shareable() {
        return (GreenHash.flagsOf(this.flagsAndHash) & GreenHash.FLAG_SHAREABLE) != 0;
    }

    /**
     * Tests the kind and ordered child identities used by the node interner.
     *
     * @param kind the candidate kind identity
     * @param candidate the candidate child buffer
     * @param from the inclusive candidate start
     * @param to the exclusive candidate end
     * @return {@code true} when kind, arity and every child identity match
     */
    @Contract(pure = true)
    boolean matches(@NotNull final SyntaxKind kind, @NotNull final GreenElement[] candidate,
                    final int from, final int to) {
        if (this.kind != kind || this.children.length != to - from) {
            return false;
        }
        for (int index = 0; index < this.children.length; index++) {
            if (this.children[index] != candidate[from + index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Enforces the node category with the stable public error message.
     *
     * @param kind the non-null candidate kind
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     */
    static void requireNodeKind(@NotNull final SyntaxKind kind) {
        if (!kind.isNode()) {
            throw new IllegalArgumentException("node kind required, got " + kind.qualifiedName());
        }
    }

    /**
     * Copies a list while rejecting null elements with a caller-selected indexed name.
     *
     * @param source source children in document order
     * @param name the parameter name used in null-element messages
     * @return a new owned array
     * @throws NullPointerException if an element is {@code null}
     */
    @NotNull
    static GreenElement[] copyChildren(@NotNull final List<? extends GreenElement> source,
                                       @NotNull final String name) {
        final GreenElement[] result = new GreenElement[source.size()];
        for (int index = 0; index < result.length; index++) {
            result[index] = Objects.requireNonNull(source.get(index), name + "[" + index + "]");
        }
        return result;
    }

    /**
     * Copies a validated array slice into a node-owned array.
     *
     * @param source the source child buffer
     * @param from the inclusive source start
     * @param to the exclusive source end
     * @return a fresh owned array
     */
    @NotNull
    static GreenElement[] copyChildren(@NotNull final GreenElement[] source, final int from, final int to) {
        return Arrays.copyOfRange(source, from, to);
    }

    /**
     * Creates the stable public overflow exception while retaining the arithmetic cause.
     *
     * @param cause the checked-addition failure
     * @return the public contract exception
     */
    @NotNull
    private static IllegalArgumentException lengthOverflow(@NotNull final ArithmeticException cause) {
        return new IllegalArgumentException("green text length exceeds Integer.MAX_VALUE", cause);
    }
}

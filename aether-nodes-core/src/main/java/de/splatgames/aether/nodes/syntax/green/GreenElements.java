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
import de.splatgames.aether.nodes.syntax.green.internal.GreenHash;
import de.splatgames.aether.nodes.syntax.green.internal.TriviaPieces;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Centralizes sealed green-element dispatch and non-recursive structural operations.
 *
 * <p>A Java interface cannot hide package-level metadata accessors. Keeping the sealed switches here ensures direct and
 * interned construction use the same hash definition and all input-shaped walks remain iterative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GreenElements {

    /**
     * Prevents construction of the package operation container.
     */
    private GreenElements() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the stored 24-bit structural hash through one exhaustive sealed dispatch.
     *
     * @param element the green element
     * @return the stored non-negative hash
     */
    @Contract(pure = true)
    static int structuralHash(@NotNull final GreenElement element) {
        return switch (element) {
            case GreenNode node -> node.storedHash();
            case GreenToken token -> token.storedHash();
        };
    }

    /**
     * Reports cache shareability through one exhaustive sealed dispatch.
     *
     * @param element the green element
     * @return {@code true} when a cache produced an eligible element
     */
    @Contract(pure = true)
    static boolean isShareable(@NotNull final GreenElement element) {
        return switch (element) {
            case GreenNode node -> node.shareable();
            case GreenToken token -> token.shareable();
        };
    }

    /**
     * Folds a node kind, arity and ordered child structural hashes.
     *
     * @param kind the node kind
     * @param children the child buffer
     * @param from the inclusive first child
     * @param to the exclusive last child
     * @return the full structural hash before 24-bit packing
     */
    @Contract(pure = true)
    static int nodeHash(@NotNull final SyntaxKind kind, @NotNull final GreenElement[] children,
                        final int from, final int to) {
        int result = GreenHash.mix(kind.id(), to - from);
        for (int index = from; index < to; index++) {
            result = GreenHash.mix(result, GreenHash.expand(structuralHash(children[index])));
        }
        return result;
    }

    /**
     * Folds a token kind, exact token text and both ordered trivia-list hashes.
     *
     * @param kind the token kind
     * @param tokenText the exact token text
     * @param leading canonical leading trivia
     * @param trailing canonical trailing trivia
     * @return the full structural hash before 24-bit packing
     */
    @Contract(pure = true)
    static int tokenHash(@NotNull final SyntaxKind kind, @NotNull final String tokenText,
                         @NotNull final TriviaPieces leading, @NotNull final TriviaPieces trailing) {
        return GreenHash.mix(
                GreenHash.mix(GreenHash.mix(kind.id(), tokenText.hashCode()), leading.hash()), trailing.hash());
    }

    /**
     * Folds descendant error flags over a child-buffer slice.
     *
     * @param children the child buffer
     * @param from the inclusive first child
     * @param to the exclusive last child
     * @return {@link GreenHash#FLAG_CONTAINS_ERROR} when any child contains an error, otherwise zero
     */
    @Contract(pure = true)
    static int errorFlag(@NotNull final GreenElement[] children, final int from, final int to) {
        for (int index = from; index < to; index++) {
            if (children[index].containsError()) {
                return GreenHash.FLAG_CONTAINS_ERROR;
            }
        }
        return 0;
    }

    /**
     * Appends a complete subtree in document order with an explicit heap stack.
     *
     * @param out the mutable destination
     * @param element the subtree root
     * @throws NullPointerException if either argument is {@code null}
     */
    static void writeText(@NotNull final StringBuilder out, @NotNull final GreenElement element) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(element, "element");
        final ArrayDeque<GreenElement> stack = new ArrayDeque<>();
        stack.addLast(element);
        while (!stack.isEmpty()) {
            final GreenElement current = stack.removeLast();
            switch (current) {
                case GreenToken token -> {
                    token.leadingPieces().writeText(out);
                    out.append(token.tokenText());
                    token.trailingPieces().writeText(out);
                }
                case GreenNode node -> {
                    for (int index = node.childCount() - 1; index >= 0; index--) {
                        stack.addLast(node.child(index));
                    }
                }
            }
        }
    }

    /**
     * Compares two complete green structures with parallel explicit stacks.
     *
     * @param first the first subtree
     * @param second the second subtree
     * @return {@code true} when kind identities, shapes and all exact text match
     * @throws NullPointerException if either argument is {@code null}
     */
    @Contract(pure = true)
    static boolean isEquivalentTo(@NotNull final GreenElement first, @NotNull final GreenElement second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        if (first == second) {
            return true;
        }
        final ArrayDeque<GreenElement> firstStack = new ArrayDeque<>();
        final ArrayDeque<GreenElement> secondStack = new ArrayDeque<>();
        firstStack.addLast(first);
        secondStack.addLast(second);
        while (!firstStack.isEmpty()) {
            final GreenElement left = firstStack.removeLast();
            final GreenElement right = secondStack.removeLast();
            if (left == right) {
                continue;
            }
            if (left.kind() != right.kind() || left.textLength() != right.textLength()
                    || structuralHash(left) != structuralHash(right)) {
                return false;
            }
            if (left instanceof GreenToken leftToken) {
                if (!(right instanceof GreenToken rightToken)
                        || !leftToken.tokenText().equals(rightToken.tokenText())
                        || !leftToken.leadingPieces().isEquivalentTo(rightToken.leadingPieces())
                        || !leftToken.trailingPieces().isEquivalentTo(rightToken.trailingPieces())) {
                    return false;
                }
            } else if (right instanceof GreenNode rightNode) {
                final GreenNode leftNode = (GreenNode) left;
                if (leftNode.childCount() != rightNode.childCount()) {
                    return false;
                }
                for (int index = leftNode.childCount() - 1; index >= 0; index--) {
                    firstStack.addLast(leftNode.child(index));
                    secondStack.addLast(rightNode.child(index));
                }
            } else {
                return false;
            }
        }
        return secondStack.isEmpty();
    }
}

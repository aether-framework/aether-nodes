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
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.syntax.green.internal.TextExcerpt;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Centralizes algorithms shared by node and token cursors without publishing a common implementation type.
 *
 * <p>The operations use explicit stacks or parent loops because syntax depth is unbounded. Cursor creation always
 * retains the owning tree and exact parent position, including for zero-width interned elements.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RedElements {

    /**
     * Maximum semantic UTF-16 units collected before the formatter decides whether to add an ellipsis.
     */
    private static final int EXCERPT_PROBE_UNITS = 33;

    /**
     * Maximum semantic UTF-16 units displayed by a cursor string.
     */
    private static final int EXCERPT_UNITS = 32;

    /**
     * Error text used when a source span is requested from a detached tree.
     */
    @NotNull
    private static final String DETACHED_MESSAGE =
            "tree is detached; attach a source unit with SyntaxTree.of(root, unit) or withUnit(unit)";

    /**
     * Prevents construction of the cursor algorithm container.
     */
    private RedElements() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates the correctly typed cursor for one green child.
     *
     * @param tree the owning tree
     * @param parent the positioned parent
     * @param green the green child
     * @param offset the child's absolute full start
     * @param index the child index in {@code parent}
     * @return a fresh node or token cursor
     * @throws NullPointerException if {@code tree}, {@code parent} or {@code green} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    static SyntaxElement create(@NotNull final SyntaxTree tree, @NotNull final SyntaxNode parent,
                                @NotNull final GreenElement green, final int offset, final int index) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(green, "green");
        return switch (green) {
            case GreenNode node -> new SyntaxNode(tree, parent, node, offset, index);
            case GreenToken token -> new SyntaxToken(tree, parent, token, offset, index);
        };
    }

    /**
     * Constructs a complete range from a cursor's stored offset and green width.
     *
     * @param element the positioned element
     * @return the complete half-open range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static TextRange fullRange(@NotNull final SyntaxElement element) {
        final int start = offset(element);
        return TextRange.of(start, Math.addExact(start, element.green().textLength()));
    }

    /**
     * Computes a semantic range by excluding boundary trivia.
     *
     * @param element the positioned element
     * @return the semantic half-open range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static TextRange range(@NotNull final SyntaxElement element) {
        return switch (element) {
            case SyntaxToken token -> {
                final int start = Math.addExact(offset(token), token.green().leadingLength());
                yield TextRange.of(start, Math.addExact(start, token.green().tokenText().length()));
            }
            case SyntaxNode node -> {
                final SyntaxToken first = firstToken(node);
                if (first == null) {
                    yield TextRange.empty(offset(node));
                }
                final SyntaxToken last = lastToken(node);
                yield TextRange.of(first.range().start(), Objects.requireNonNull(last, "last").range().end());
            }
        };
    }

    /**
     * Pairs an element's semantic range with its attached source unit.
     *
     * @param element the positioned element
     * @return the attached semantic span
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Span span(@NotNull final SyntaxElement element) {
        return Span.of(requireUnit(element), element.range());
    }

    /**
     * Pairs an element's complete range with its attached source unit.
     *
     * @param element the positioned element
     * @return the attached complete span
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Span fullSpan(@NotNull final SyntaxElement element) {
        return Span.of(requireUnit(element), element.fullRange());
    }

    /**
     * Resolves the attached source unit or reports that spans are unavailable.
     *
     * @param element the positioned element
     * @return the attached source unit
     * @throws IllegalStateException if the tree is detached
     */
    @NotNull
    private static SourceId requireUnit(@NotNull final SyntaxElement element) {
        final SourceId unit = element.tree().unit();
        if (unit == null) {
            throw new IllegalStateException(DETACHED_MESSAGE);
        }
        return unit;
    }

    /**
     * Materializes semantic text while excluding boundary trivia.
     *
     * @param element the positioned element
     * @return the semantic text
     */
    @NotNull
    static String text(@NotNull final SyntaxElement element) {
        if (element instanceof SyntaxToken token) {
            return token.green().tokenText();
        }
        final SyntaxNode node = (SyntaxNode) element;
        final TextRange range = node.range();
        final StringBuilder result = new StringBuilder(range.length());
        appendNodeText(result, node, Integer.MAX_VALUE);
        return result.toString();
    }

    /**
     * Compares a node's semantic text without materializing a concatenated string.
     *
     * @param node the node whose text is compared
     * @param expected the exact expected UTF-16 sequence
     * @return whether lengths and every UTF-16 code unit match
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    static boolean textEquals(@NotNull final SyntaxNode node, @NotNull final CharSequence expected) {
        Objects.requireNonNull(expected, "expected");
        final SyntaxToken first = firstToken(node);
        if (first == null) {
            return expected.isEmpty();
        }
        final SyntaxToken last = Objects.requireNonNull(lastToken(node), "last");
        int index = 0;
        SyntaxToken token = first;
        while (true) {
            if (token.equals(first)) {
                index = match(token.green().tokenText(), expected, index);
                if (index < 0) {
                    return false;
                }
            } else {
                index = matchTrivia(token.green().leadingTrivia(), expected, index);
                if (index < 0) {
                    return false;
                }
                index = match(token.green().tokenText(), expected, index);
                if (index < 0) {
                    return false;
                }
            }
            if (token.equals(last)) {
                return index == expected.length();
            }
            index = matchTrivia(token.green().trailingTrivia(), expected, index);
            if (index < 0) {
                return false;
            }
            token = Objects.requireNonNull(nextToken(token), "nextToken");
        }
    }

    /**
     * Compares one contiguous text piece at a known expected offset.
     *
     * @param actual the represented text piece
     * @param expected the complete expected sequence
     * @param index the next expected offset
     * @return the offset after the piece, or {@code -1} after the first mismatch
     */
    private static int match(@NotNull final String actual, @NotNull final CharSequence expected, final int index) {
        if ((long) index + actual.length() > expected.length()) {
            return -1;
        }
        for (int offset = 0; offset < actual.length(); offset++) {
            if (actual.charAt(offset) != expected.charAt(index + offset)) {
                return -1;
            }
        }
        return index + actual.length();
    }

    /**
     * Compares trivia text in document order without concatenation.
     *
     * @param trivia the trivia pieces
     * @param expected the complete expected sequence
     * @param index the next expected offset
     * @return the offset after all pieces, or {@code -1} after the first mismatch
     */
    private static int matchTrivia(@NotNull final List<GreenTrivia> trivia,
                                   @NotNull final CharSequence expected, final int index) {
        int next = index;
        for (final GreenTrivia piece : trivia) {
            next = match(piece.text(), expected, next);
            if (next < 0) {
                return -1;
            }
        }
        return next;
    }

    /**
     * Appends at most a requested number of semantic UTF-16 units from a node.
     *
     * @param out the destination
     * @param node the node supplying semantic text
     * @param maximum the maximum resulting destination length
     */
    private static void appendNodeText(@NotNull final StringBuilder out, @NotNull final SyntaxNode node,
                                       final int maximum) {
        final SyntaxToken first = firstToken(node);
        if (first == null || out.length() >= maximum) {
            return;
        }
        final SyntaxToken last = Objects.requireNonNull(lastToken(node), "last");
        SyntaxToken token = first;
        while (true) {
            if (token.equals(first)) {
                appendLimited(out, token.green().tokenText(), maximum);
            } else {
                appendTriviaLimited(out, token.green().leadingTrivia(), maximum);
                appendLimited(out, token.green().tokenText(), maximum);
            }
            if (token.equals(last) || out.length() >= maximum) {
                return;
            }
            appendTriviaLimited(out, token.green().trailingTrivia(), maximum);
            if (out.length() >= maximum) {
                return;
            }
            token = Objects.requireNonNull(nextToken(token), "nextToken");
        }
    }

    /**
     * Appends trivia text until the destination reaches its bound.
     *
     * @param out the destination
     * @param trivia the pieces in document order
     * @param maximum the maximum resulting destination length
     */
    private static void appendTriviaLimited(@NotNull final StringBuilder out,
                                            @NotNull final List<GreenTrivia> trivia, final int maximum) {
        for (final GreenTrivia piece : trivia) {
            appendLimited(out, piece.text(), maximum);
            if (out.length() >= maximum) {
                return;
            }
        }
    }

    /**
     * Appends a bounded prefix without creating a substring.
     *
     * @param out the destination
     * @param text the source text
     * @param maximum the maximum resulting destination length
     */
    private static void appendLimited(@NotNull final StringBuilder out, @NotNull final String text,
                                      final int maximum) {
        final int remaining = maximum - out.length();
        if (remaining > 0) {
            out.append(text, 0, Math.min(text.length(), remaining));
        }
    }

    /**
     * Finds the first descendant token in document order with an explicit work stack.
     *
     * @param node the search root
     * @return the first token, or {@code null} when the subtree has none
     */
    @Nullable
    static SyntaxToken firstToken(@NotNull final SyntaxNode node) {
        return edgeToken(node, true);
    }

    /**
     * Finds the last descendant token in document order with an explicit work stack.
     *
     * @param node the search root
     * @return the last token, or {@code null} when the subtree has none
     */
    @Nullable
    static SyntaxToken lastToken(@NotNull final SyntaxNode node) {
        return edgeToken(node, false);
    }

    /**
     * Searches one document-order edge while retaining only the unfinished ancestor path.
     *
     * @param node the search root
     * @param first whether the first rather than last token is requested
     * @return the edge token, or {@code null} when the subtree has none
     */
    @Nullable
    private static SyntaxToken edgeToken(@NotNull final SyntaxNode node, final boolean first) {
        final Deque<TokenSearchFrame> frames = new ArrayDeque<>();
        frames.push(new TokenSearchFrame(node, first));
        while (!frames.isEmpty()) {
            final TokenSearchFrame frame = frames.peek();
            if (!frame.hasNext()) {
                frames.pop();
                continue;
            }
            final SyntaxElement element = frame.next();
            if (element instanceof SyntaxToken token) {
                return token;
            }
            frames.push(new TokenSearchFrame((SyntaxNode) element, first));
        }
        return null;
    }

    /**
     * Returns the adjacent direct sibling without filtering by element type.
     *
     * @param element the positioned element
     * @param delta {@code 1} for following or {@code -1} for preceding
     * @return the adjacent element, or {@code null} outside the parent sequence
     */
    @Nullable
    static SyntaxElement sibling(@NotNull final SyntaxElement element, final int delta) {
        final SyntaxNode parent = element.parent();
        if (parent == null) {
            return null;
        }
        final int target = element.indexInParent() + delta;
        return target >= 0 && target < parent.elementCount() ? parent.element(target) : null;
    }

    /**
     * Finds the next token in whole-tree document order while skipping token-less subtrees.
     *
     * @param token the starting token
     * @return the next token, or {@code null} at the end of the tree
     */
    @Nullable
    static SyntaxToken nextToken(@NotNull final SyntaxToken token) {
        SyntaxElement current = token;
        SyntaxNode parent = current.parent();
        while (parent != null) {
            for (int index = current.indexInParent() + 1; index < parent.elementCount(); index++) {
                final SyntaxElement sibling = parent.element(index);
                final SyntaxToken found = sibling instanceof SyntaxToken direct
                        ? direct : firstToken((SyntaxNode) sibling);
                if (found != null) {
                    return found;
                }
            }
            current = parent;
            parent = current.parent();
        }
        return null;
    }

    /**
     * Finds the previous token in whole-tree document order while skipping token-less subtrees.
     *
     * @param token the starting token
     * @return the previous token, or {@code null} at the beginning of the tree
     */
    @Nullable
    static SyntaxToken previousToken(@NotNull final SyntaxToken token) {
        SyntaxElement current = token;
        SyntaxNode parent = current.parent();
        while (parent != null) {
            for (int index = current.indexInParent() - 1; index >= 0; index--) {
                final SyntaxElement sibling = parent.element(index);
                final SyntaxToken found = sibling instanceof SyntaxToken direct
                        ? direct : lastToken((SyntaxNode) sibling);
                if (found != null) {
                    return found;
                }
            }
            current = parent;
            parent = current.parent();
        }
        return null;
    }

    /**
     * Rebuilds the green ancestor path around one replacement.
     *
     * @param element the cursor being replaced
     * @param replacement the new green value
     * @return a new detached tree
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalArgumentException if a root replacement is not a node
     */
    @NotNull
    static SyntaxTree replaceWith(@NotNull final SyntaxElement element,
                                  @NotNull final GreenElement replacement) {
        Objects.requireNonNull(replacement, "replacement");
        SyntaxElement cursor = element;
        GreenElement rebuilt = replacement;
        SyntaxNode parent = cursor.parent();
        if (parent == null && replacement instanceof GreenToken) {
            throw new IllegalArgumentException("cannot replace root kind " + element.kind().name()
                    + " with token kind " + replacement.kind().name() + "; a tree root must be a node");
        }
        while (parent != null) {
            rebuilt = parent.green().withChild(cursor.indexInParent(), rebuilt);
            cursor = parent;
            parent = cursor.parent();
        }
        return SyntaxTree.detached((GreenNode) rebuilt);
    }

    /**
     * Compares exact red positions, extending zero-width positions through their parent chains.
     *
     * @param first the first cursor
     * @param object the candidate cursor
     * @return whether both values identify the same red position
     */
    // Tree and green identity are intentionally part of red position equality.
    @SuppressWarnings("ReferenceEquality")
    static boolean equals(@NotNull final SyntaxElement first, @Nullable final Object object) {
        if (first == object) {
            return true;
        }
        if (!(object instanceof SyntaxElement second)) {
            return false;
        }
        SyntaxElement left = first;
        SyntaxElement right = second;
        while (true) {
            if (left.tree() != right.tree() || left.green() != right.green()
                    || offset(left) != offset(right) || left.indexInParent() != right.indexInParent()) {
                return false;
            }
            if (left.green().textLength() != 0) {
                return true;
            }
            final SyntaxNode leftParent = left.parent();
            final SyntaxNode rightParent = right.parent();
            if (leftParent == null || rightParent == null) {
                return leftParent == null && rightParent == null;
            }
            left = leftParent;
            right = rightParent;
        }
    }

    /**
     * Produces an identity-free deterministic hash consistent with red equality.
     *
     * @param element the positioned element
     * @return the deterministic red-position hash
     */
    static int hashCode(@NotNull final SyntaxElement element) {
        int result = element.kind().id();
        result = 31 * result + offset(element);
        result = 31 * result + element.indexInParent();
        result = 31 * result + element.green().textLength();
        if (element.green().textLength() == 0) {
            result = 31 * result + depth(element);
        }
        return result;
    }

    /**
     * Returns the ancestor count of one element.
     *
     * @param element the positioned element
     * @return the number of ancestors, zero for a root
     */
    @Contract(pure = true)
    private static int depth(@NotNull final SyntaxElement element) {
        return switch (element) {
            case SyntaxNode node -> node.depth();
            case SyntaxToken token -> token.depth();
        };
    }

    /**
     * Produces one bounded cursor description without materializing whole-subtree text.
     *
     * @param element the positioned element
     * @return the kind, semantic range and bounded escaped excerpt
     */
    @NotNull
    static String toString(@NotNull final SyntaxElement element) {
        final TextRange range = element.range();
        final StringBuilder result = new StringBuilder(96);
        result.append(element.kind().name()).append('@').append(range.start()).append("..").append(range.end())
                .append(' ');
        final StringBuilder prefix = new StringBuilder(EXCERPT_PROBE_UNITS);
        if (element instanceof SyntaxToken token) {
            appendLimited(prefix, token.green().tokenText(), EXCERPT_PROBE_UNITS);
        } else {
            appendNodeText(prefix, (SyntaxNode) element, EXCERPT_PROBE_UNITS);
        }
        TextExcerpt.append(result, prefix.toString(), EXCERPT_UNITS);
        return result.toString();
    }

    /**
     * Tracks the next direct child while an edge-token search backtracks over token-less nodes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TokenSearchFrame {

        /**
         * Node whose direct children are inspected.
         */
        @NotNull
        private final SyntaxNode node;

        /**
         * Child-index delta, positive for first-token and negative for last-token search.
         */
        private final int step;

        /**
         * Next direct child index.
         */
        private int index;

        /**
         * Starts at the selected document-order edge of a node.
         *
         * @param node the positioned node
         * @param first whether traversal proceeds from the first child
         * @throws NullPointerException if {@code node} is {@code null}
         */
        private TokenSearchFrame(@NotNull final SyntaxNode node, final boolean first) {
            this.node = Objects.requireNonNull(node, "node");
            this.step = first ? 1 : -1;
            this.index = first ? 0 : node.elementCount() - 1;
        }

        /**
         * Reports whether one direct child remains on the selected edge walk.
         *
         * @return {@code true} while the next index is within the node
         */
        private boolean hasNext() {
            return this.index >= 0 && this.index < this.node.elementCount();
        }

        /**
         * Creates the next direct child cursor and advances the frame.
         *
         * @return the next positioned child
         * @throws java.util.NoSuchElementException if the frame is exhausted
         */
        @NotNull
        private SyntaxElement next() {
            if (!this.hasNext()) {
                throw new java.util.NoSuchElementException();
            }
            final SyntaxElement result = this.node.element(this.index);
            this.index += this.step;
            return result;
        }
    }

    /**
     * Reads the stored full-start offset from the concrete cursor type.
     *
     * @param element the positioned element
     * @return the non-negative full start
     */
    private static int offset(@NotNull final SyntaxElement element) {
        return switch (element) {
            case SyntaxNode node -> node.offset();
            case SyntaxToken token -> token.offset();
        };
    }
}

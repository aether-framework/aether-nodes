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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.tree.WalkEvent;
import de.splatgames.aether.nodes.tree.internal.StringEscapes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Renders deterministic human-readable dumps of positioned syntax subtrees.
 *
 * <h2>Formats</h2>
 * The indented form prints complete node ranges, semantic token ranges and optional positioned trivia, using two spaces
 * per depth and a final newline. Rendered trivia follows document order: leading pieces precede their carrying token
 * and trailing pieces follow it. The S-expression form omits trivia and end-of-file tokens, keeps token-only nodes on
 * one line and has no trailing newline. Both forms use the shared Java-style escaping vocabulary, including upper-case
 * four-digit Unicode brace escapes for unsafe code units.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=redDumpIndented :
 * final GreenNode green = GreenNode.of(
 *         FILE,
 *         List.of(GreenToken.of(IDENT, "x")));
 * final String result = SyntaxDump.indented(SyntaxTree.detached(green).root());
 * // FILE@0..1\n  IDENT@0..1 "x"\n
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation and depth</h2>
 * Rendering is iterative and checks cancellation every 1,024 visited nodes or tokens. Trivia lines do not count as
 * visited elements. Output size can be quadratic in tree depth because indentation itself is output.
 *
 * <h2>Thread safety</h2>
 * All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TriviaDisplay
 * @see SyntaxTraversal
 */
public final class SyntaxDump {

    /**
     * Number of visited elements between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the dump operation container.
     */
    private SyntaxDump() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders the indented format with trivia as sibling lines and no cancellation.
     *
     * @param node the subtree root printed at indentation zero
     * @return a new deterministic dump ending in exactly one newline
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String indented(@NotNull final SyntaxNode node) {
        return indented(node, TriviaDisplay.SIBLINGS, Cancellation.NONE);
    }

    /**
     * Renders the indented format with the selected trivia representation and no cancellation.
     *
     * @param node the subtree root printed at indentation zero
     * @param trivia the trivia representation
     * @return a new deterministic dump ending in exactly one newline
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String indented(@NotNull final SyntaxNode node, @NotNull final TriviaDisplay trivia) {
        return indented(node, trivia, Cancellation.NONE);
    }

    /**
     * Renders the indented format with bounded cancellation checks.
     *
     * <p>Node lines contain complete ranges. Token and trivia lines contain semantic ranges. An end-of-file token is
     * always printed even when its semantic range is empty. The result always ends in exactly one newline.
     *
     * @param node the subtree root printed at indentation zero
     * @param trivia the trivia representation
     * @param cancellation the cancellation policy checked every 1,024 visited elements
     * @return a new deterministic indented dump
     * @throws NullPointerException if any argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static String indented(@NotNull final SyntaxNode node, @NotNull final TriviaDisplay trivia,
                                  @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(trivia, "trivia");
        Objects.requireNonNull(cancellation, "cancellation");
        final StringBuilder result = new StringBuilder();
        int depth = 0;
        int visited = 0;
        for (final WalkEvent<SyntaxElement> event : node.preorderWithTokens()) {
            if (event instanceof WalkEvent.Enter<SyntaxElement> enter) {
                visited++;
                if (visited % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxElement element = enter.node();
                if (element instanceof SyntaxNode child) {
                    appendIndent(result, depth);
                    appendNodeLine(result, child);
                    depth++;
                } else {
                    appendIndentedToken(result, (SyntaxToken) element, depth, trivia);
                }
            } else if (event.node() instanceof SyntaxNode) {
                depth--;
            }
        }
        return result.toString();
    }

    /**
     * Renders the S-expression format without cancellation.
     *
     * @param node the subtree root printed at indentation zero
     * @return a new deterministic expression without a trailing newline
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String sexpr(@NotNull final SyntaxNode node) {
        return sexpr(node, Cancellation.NONE);
    }

    /**
     * Renders the S-expression format with bounded cancellation checks.
     *
     * <p>Trivia and end-of-file tokens are omitted. A node whose remaining direct children are all tokens stays on one
     * line; every other child begins on its own indented line. The result has no trailing newline.
     *
     * @param node the subtree root printed at indentation zero
     * @param cancellation the cancellation policy checked every 1,024 visited elements
     * @return a new deterministic expression without a trailing newline
     * @throws NullPointerException if either argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static String sexpr(@NotNull final SyntaxNode node, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(cancellation, "cancellation");
        final StringBuilder result = new StringBuilder();
        final VisitCounter counter = new VisitCounter(cancellation);
        counter.visit();
        appendNodeOpen(result, node);
        if (finishInlineNode(result, node, counter)) {
            return result.toString();
        }

        final Deque<SexprFrame> frames = new ArrayDeque<>();
        frames.push(new SexprFrame(node, 0));
        while (!frames.isEmpty()) {
            final SexprFrame frame = frames.peek();
            if (frame.nextIndex >= frame.node.elementCount()) {
                result.append(')');
                frames.pop();
                continue;
            }
            final SyntaxElement child = frame.node.element(frame.nextIndex++);
            counter.visit();
            if (child instanceof SyntaxToken token && token.kind().isEof()) {
                continue;
            }
            result.append('\n');
            appendIndent(result, frame.depth + 1);
            if (child instanceof SyntaxToken token) {
                appendTokenExpression(result, token);
            } else {
                final SyntaxNode childNode = (SyntaxNode) child;
                appendNodeOpen(result, childNode);
                if (!finishInlineNode(result, childNode, counter)) {
                    frames.push(new SexprFrame(childNode, frame.depth + 1));
                }
            }
        }
        return result.toString();
    }

    /**
     * Appends one complete-range node line and its newline.
     *
     * @param out the destination
     * @param node the positioned node
     */
    private static void appendNodeLine(@NotNull final StringBuilder out, @NotNull final SyntaxNode node) {
        final TextRange range = node.fullRange();
        out.append(node.kind().name()).append('@').append(range.start()).append("..").append(range.end()).append('\n');
    }

    /**
     * Appends a token and any selected trivia lines.
     *
     * @param out the destination
     * @param token the positioned token
     * @param depth the token indentation depth
     * @param display the trivia representation
     * @throws IllegalArgumentException if {@code display} is an unsupported future enum value
     */
    private static void appendIndentedToken(@NotNull final StringBuilder out, @NotNull final SyntaxToken token,
                                            final int depth, @NotNull final TriviaDisplay display) {
        switch (display) {
            case SIBLINGS -> {
                for (final SyntaxTrivia piece : token.leadingTrivia()) {
                    appendIndent(out, depth);
                    appendTriviaLine(out, piece, null);
                }
                appendIndent(out, depth);
                appendTokenLine(out, token);
                for (final SyntaxTrivia piece : token.trailingTrivia()) {
                    appendIndent(out, depth);
                    appendTriviaLine(out, piece, null);
                }
            }
            case ATTACHED -> {
                for (final SyntaxTrivia piece : token.leadingTrivia()) {
                    appendIndent(out, depth + 1);
                    appendTriviaLine(out, piece, "leading ");
                }
                appendIndent(out, depth);
                appendTokenLine(out, token);
                for (final SyntaxTrivia piece : token.trailingTrivia()) {
                    appendIndent(out, depth + 1);
                    appendTriviaLine(out, piece, "trailing ");
                }
            }
            case HIDDEN -> {
                appendIndent(out, depth);
                appendTokenLine(out, token);
            }
            default -> throw new IllegalArgumentException("unsupported trivia display: " + display);
        }
    }

    /**
     * Appends one semantic-range token line and its newline.
     *
     * @param out the destination
     * @param token the positioned token
     */
    private static void appendTokenLine(@NotNull final StringBuilder out, @NotNull final SyntaxToken token) {
        final TextRange range = token.range();
        out.append(token.kind().name()).append('@').append(range.start()).append("..").append(range.end()).append(' ');
        StringEscapes.appendQuoted(out, token.text());
        out.append('\n');
    }

    /**
     * Appends one trivia line and its newline.
     *
     * @param out the destination
     * @param trivia the positioned trivia piece
     * @param prefix the attached-side prefix, or {@code null} for sibling form
     */
    private static void appendTriviaLine(@NotNull final StringBuilder out, @NotNull final SyntaxTrivia trivia,
                                         @org.jetbrains.annotations.Nullable final String prefix) {
        if (prefix != null) {
            out.append(prefix);
        }
        final TextRange range = trivia.range();
        out.append(trivia.kind().name()).append('@').append(range.start()).append("..").append(range.end()).append(' ');
        StringEscapes.appendQuoted(out, trivia.text());
        out.append('\n');
    }

    /**
     * Appends two spaces for each requested indentation level.
     *
     * @param out the destination
     * @param depth the non-negative indentation depth
     */
    private static void appendIndent(@NotNull final StringBuilder out, final int depth) {
        for (int level = 0; level < depth; level++) {
            out.append("  ");
        }
    }

    /**
     * Appends an open S-expression node without deciding its layout.
     *
     * @param out the destination
     * @param node the node whose kind is opened
     */
    private static void appendNodeOpen(@NotNull final StringBuilder out, @NotNull final SyntaxNode node) {
        out.append('(').append(node.kind().name());
    }

    /**
     * Completes a node inline when all non-EOF direct children are tokens.
     *
     * <p>Every direct token, including an omitted EOF marker, advances the cancellation counter exactly once.
     *
     * @param out the destination after the node's opening kind
     * @param node the opened node
     * @param counter the shared visited-element counter
     * @return {@code true} when a closing parenthesis was appended
     */
    private static boolean finishInlineNode(@NotNull final StringBuilder out, @NotNull final SyntaxNode node,
                                            @NotNull final VisitCounter counter) {
        for (int index = 0; index < node.elementCount(); index++) {
            if (node.element(index) instanceof SyntaxNode) {
                return false;
            }
        }
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxToken token = (SyntaxToken) node.element(index);
            counter.visit();
            if (!token.kind().isEof()) {
                out.append(' ');
                appendTokenExpression(out, token);
            }
        }
        out.append(')');
        return true;
    }

    /**
     * Appends one token S-expression without trivia.
     *
     * @param out the destination
     * @param token the significant token
     */
    private static void appendTokenExpression(@NotNull final StringBuilder out, @NotNull final SyntaxToken token) {
        out.append('(').append(token.kind().name()).append(' ');
        StringEscapes.appendQuoted(out, token.text());
        out.append(')');
    }

    /**
     * Stores one multiline S-expression node's next child and indentation depth.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SexprFrame {

        /**
         * Open node being rendered.
         */
        @NotNull
        private final SyntaxNode node;

        /**
         * Indentation depth of the open node.
         */
        private final int depth;

        /**
         * Next direct child index to inspect.
         */
        private int nextIndex;

        /**
         * Creates a frame after the node's opening text has been appended.
         *
         * @param node the open multiline node
         * @param depth the node indentation depth
         * @throws NullPointerException if {@code node} is {@code null}
         */
        private SexprFrame(@NotNull final SyntaxNode node, final int depth) {
            this.node = Objects.requireNonNull(node, "node");
            this.depth = depth;
        }
    }

    /**
     * Counts visited elements and performs bounded cancellation checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class VisitCounter {

        /**
         * Cancellation policy consulted at each interval boundary.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Number of nodes and tokens visited so far.
         */
        private int visited;

        /**
         * Creates a counter for one dump operation.
         *
         * @param cancellation the cancellation policy
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        private VisitCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        }

        /**
         * Records one visited element and checks cancellation at the documented interval.
         */
        private void visit() {
            this.visited++;
            if (this.visited % CANCELLATION_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
        }
    }
}

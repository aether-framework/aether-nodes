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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements the literal range-descent placement definition as a small-tree test oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NaivePlacement {

    /**
     * Prevents construction of the static oracle.
     */
    private NaivePlacement() {
    }

    /**
     * Computes every matching comment's structural context in document order.
     *
     * @param root the oracle subtree root
     * @param commentKinds kinds treated as comments
     * @return literal range-descent observations
     */
    @NotNull
    static List<Observation> observe(@NotNull final SyntaxNode root, @NotNull final KindSet commentKinds) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(commentKinds, "commentKinds");
        final ArrayList<SyntaxToken> tokens = tokens(root);
        final ArrayList<Observation> observations = new ArrayList<>();
        SyntaxToken previous = null;
        for (final SyntaxToken token : tokens) {
            if (previous != null) {
                inspect(root, commentKinds, previous.trailingTrivia(), observations);
            }
            inspect(root, commentKinds, token.leadingTrivia(), observations);
            previous = token;
        }
        if (previous != null) {
            inspect(root, commentKinds, previous.trailingTrivia(), observations);
        }
        return List.copyOf(observations);
    }

    /**
     * Collects subtree tokens with an explicit document-order stack.
     *
     * @param root the subtree root
     * @return positioned tokens in document order
     */
    @NotNull
    private static ArrayList<SyntaxToken> tokens(@NotNull final SyntaxNode root) {
        final ArrayList<SyntaxToken> result = new ArrayList<>();
        final ArrayDeque<SyntaxElement> work = new ArrayDeque<>();
        work.push(root);
        while (!work.isEmpty()) {
            final SyntaxElement element = work.pop();
            if (element instanceof SyntaxToken token) {
                result.add(token);
                continue;
            }
            final SyntaxNode node = (SyntaxNode) element;
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                work.push(node.element(index));
            }
        }
        return result;
    }

    /**
     * Adds literal observations for matching pieces in one trivia list.
     *
     * @param root the oracle root
     * @param commentKinds kinds treated as comments
     * @param pieces one token side's trivia
     * @param observations destination list
     */
    @SuppressWarnings("ReferenceEquality")
    private static void inspect(@NotNull final SyntaxNode root, @NotNull final KindSet commentKinds,
                                @NotNull final List<SyntaxTrivia> pieces,
                                @NotNull final ArrayList<Observation> observations) {
        for (final SyntaxTrivia trivia : pieces) {
            if (trivia.kind().registry() != root.kind().registry()
                    || !commentKinds.containsId(trivia.kind().id())) {
                continue;
            }
            final TextRange commentRange = trivia.range();
            SyntaxNode enclosing = root;
            while (true) {
                SyntaxNode contained = null;
                for (int index = 0; index < enclosing.elementCount(); index++) {
                    final SyntaxElement element = enclosing.element(index);
                    if (element instanceof SyntaxNode child && contains(child.range(), commentRange)) {
                        contained = child;
                        break;
                    }
                }
                if (contained == null) {
                    break;
                }
                enclosing = contained;
            }

            SyntaxNode preceding = null;
            SyntaxNode following = null;
            for (int index = 0; index < enclosing.elementCount(); index++) {
                final SyntaxElement element = enclosing.element(index);
                if (!(element instanceof SyntaxNode child)) {
                    continue;
                }
                final TextRange range = child.range();
                if (range.end() <= commentRange.start()) {
                    preceding = child;
                }
                if (following == null && range.start() >= commentRange.end()) {
                    following = child;
                }
            }
            final CommentDecision decision = defaultDecision(trivia, enclosing, preceding, following);
            observations.add(new Observation(trivia, enclosing, preceding, following, decision));
        }
    }

    /**
     * Reports whether one semantic range contains another.
     *
     * @param outer the potential enclosing range
     * @param inner the comment range
     * @return {@code true} when both inner endpoints fit
     */
    private static boolean contains(@NotNull final TextRange outer, @NotNull final TextRange inner) {
        return outer.start() <= inner.start() && inner.end() <= outer.end();
    }

    /**
     * Applies the public default-decision table to literal neighbours.
     *
     * @param trivia the comment trivia
     * @param enclosing the deepest enclosing node
     * @param preceding the preceding child, or {@code null}
     * @param following the following child, or {@code null}
     * @return the expected default decision
     */
    @NotNull
    private static CommentDecision defaultDecision(@NotNull final SyntaxTrivia trivia,
                                                    @NotNull final SyntaxNode enclosing,
                                                    @Nullable final SyntaxNode preceding,
                                                    @Nullable final SyntaxNode following) {
        if (!trivia.isLeading() && preceding != null) {
            return CommentDecision.trailing(preceding);
        }
        if (following != null) {
            return CommentDecision.leading(following);
        }
        if (preceding != null) {
            return CommentDecision.trailing(preceding);
        }
        return CommentDecision.dangling(enclosing);
    }

    /**
     * Captures the structural facts relevant to one rule call.
     *
     * @param trivia the positioned comment
     * @param enclosing the deepest enclosing node
     * @param preceding the preceding direct child, or {@code null}
     * @param following the following direct child, or {@code null}
     * @param decision the default decision
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Observation(@NotNull SyntaxTrivia trivia, @NotNull SyntaxNode enclosing,
                       @Nullable SyntaxNode preceding, @Nullable SyntaxNode following,
                       @NotNull CommentDecision decision) {

        /**
         * Rejects missing required components.
         *
         * @throws NullPointerException if {@code trivia}, {@code enclosing} or {@code decision} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Observation {
            Objects.requireNonNull(trivia, "trivia");
            Objects.requireNonNull(enclosing, "enclosing");
            Objects.requireNonNull(decision, "decision");
        }
    }
}

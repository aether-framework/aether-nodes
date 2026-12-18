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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenBuilder;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

/**
 * Fuzzes positioned navigation, ranges, pointers and dumps over bounded random green trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxNavigationFuzzTest {

    /**
     * Maximum generated nesting below the root.
     */
    private static final int MAX_DEPTH = 12;

    @FuzzTest
    @DisplayName("generated trees preserve text ranges lookup pointers and deterministic dumps")
    void navigationRemainsConsistent(@NotNull final FuzzedDataProvider data) {
        final GreenBuilder builder = GreenBuilder.create();
        final StringBuilder expectedText = new StringBuilder();
        builder.startNode(SyntaxFixtures.LIST);
        final int[] depth = {1};
        final int tokenCount = data.consumeInt(0, 32);
        for (int tokenIndex = 0; tokenIndex < tokenCount; tokenIndex++) {
            if (depth[0] < MAX_DEPTH && data.consumeBoolean()) {
                builder.startNode(nodeKind(data));
                depth[0]++;
            }
            final SyntaxKind kind = tokenKind(data);
            final String text = data.consumeBoolean() ? "" : data.consumeString(8);
            final List<GreenTrivia> leading = trivia(data);
            final List<GreenTrivia> trailing = trivia(data);
            builder.token(kind, text, leading, trailing);
            appendTrivia(expectedText, leading);
            expectedText.append(text);
            appendTrivia(expectedText, trailing);
            if (depth[0] > 1 && data.consumeBoolean()) {
                builder.finishNode();
                depth[0]--;
            }
        }
        while (depth[0] > 0) {
            builder.finishNode();
            depth[0]--;
        }
        final SyntaxTree tree = SyntaxTree.detached(builder.finish());
        final SyntaxNode root = tree.root();

        require(tree.text().contentEquals(expectedText), "red tree text is not lossless");
        for (final WalkEvent<SyntaxElement> event : root.preorderWithTokens()) {
            if (event instanceof WalkEvent.Enter<SyntaxElement> enter) {
                verifyElement(enter.node());
            }
        }
        for (final SyntaxNode node : SyntaxTraversal.nodes().preorder(root)) {
            for (int offset = node.fullRange().start(); offset <= node.fullRange().end(); offset++) {
                verifyOffset(node, offset);
            }
            final SyntaxNode resolved = SyntaxNodePtr.of(node).resolve(tree);
            require(resolved != null, "node pointer did not resolve");
            require(resolved.kind().equals(node.kind()), "node pointer changed kind");
            require(resolved.range().equals(node.range()), "node pointer changed range");
            require(node.coveringElement(node.range()).fullRange().contains(node.range()),
                    "covering element does not contain requested range");
        }
        require(SyntaxDump.indented(root).equals(SyntaxDump.indented(root)),
                "indented dump is nondeterministic");
        require(SyntaxDump.sexpr(root).equals(SyntaxDump.sexpr(root)),
                "S-expression dump is nondeterministic");
    }

    /**
     * Verifies range containment and direct-child tiling for one positioned element.
     *
     * @param element the generated element
     */
    private static void verifyElement(@NotNull final SyntaxElement element) {
        require(element.fullRange().contains(element.range()), "semantic range escapes complete range");
        final SyntaxNode parent = element.parent();
        if (parent != null) {
            require(parent.fullRange().contains(element.fullRange()), "child range escapes parent range");
        }
        if (element instanceof SyntaxNode node) {
            int cursor = node.fullRange().start();
            for (int index = 0; index < node.elementCount(); index++) {
                final TextRange child = node.element(index).fullRange();
                require(child.start() == cursor, "direct child ranges do not tile from the parent start");
                cursor = child.end();
            }
            require(cursor == node.fullRange().end(), "direct child ranges do not tile to the parent end");
        }
    }

    /**
     * Verifies token lookup boundary invariants at one absolute offset.
     *
     * @param receiver the generated subtree to inspect
     * @param offset the absolute offset to inspect
     */
    private static void verifyOffset(@NotNull final SyntaxNode receiver, final int offset) {
        final TokenAtOffset result = receiver.tokenAtOffset(offset);
        requireDescendant(receiver, result.left());
        requireDescendant(receiver, result.right());
        if (result.left() != null && !result.left().equals(result.right())) {
            require(result.left().fullRange().end() == offset, "left token does not end at boundary");
        }
        if (result.right() != null && !result.right().equals(result.left())) {
            require(result.right().fullRange().start() == offset, "right token does not start at boundary");
        }
    }

    /**
     * Requires a lookup component to be a descendant token of its receiver.
     *
     * @param receiver the subtree that supplied the lookup result
     * @param token the nullable lookup component
     */
    private static void requireDescendant(@NotNull final SyntaxNode receiver,
                                          @Nullable final SyntaxToken token) {
        if (token == null) {
            return;
        }
        for (final SyntaxToken descendant : receiver.descendantTokens()) {
            if (descendant.equals(token)) {
                return;
            }
        }
        require(false, "token lookup escaped receiver subtree");
    }

    /**
     * Chooses one valid node kind from the fixture registry.
     *
     * @param data the remaining fuzz data
     * @return the selected node kind
     */
    @NotNull
    private static SyntaxKind nodeKind(@NotNull final FuzzedDataProvider data) {
        return switch (data.consumeInt(0, 3)) {
            case 0 -> SyntaxFixtures.LIST;
            case 1 -> SyntaxFixtures.WRAP;
            case 2 -> SyntaxFixtures.VALUE;
            default -> SyntaxFixtures.ERROR_NODE;
        };
    }

    /**
     * Chooses one valid significant token kind from the fixture registry.
     *
     * @param data the remaining fuzz data
     * @return the selected token kind
     */
    @NotNull
    private static SyntaxKind tokenKind(@NotNull final FuzzedDataProvider data) {
        return switch (data.consumeInt(0, 2)) {
            case 0 -> SyntaxFixtures.IDENT;
            case 1 -> SyntaxFixtures.INT;
            default -> SyntaxFixtures.BAD;
        };
    }

    /**
     * Generates up to two trivia pieces, including arbitrary UTF-16 text.
     *
     * @param data the remaining fuzz data
     * @return immutable trivia in document order
     */
    @NotNull
    private static List<GreenTrivia> trivia(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 2);
        if (count == 0) {
            return List.of();
        }
        final GreenTrivia first = new GreenTrivia(
                data.consumeBoolean() ? SyntaxFixtures.WHITESPACE : SyntaxFixtures.COMMENT,
                " " + data.consumeString(4));
        if (count == 1) {
            return List.of(first);
        }
        final GreenTrivia second = new GreenTrivia(
                data.consumeBoolean() ? SyntaxFixtures.NEWLINE : SyntaxFixtures.WHITESPACE,
                "\n" + data.consumeString(4));
        return List.of(first, second);
    }

    /**
     * Appends generated trivia to the independent expected-text accumulator.
     *
     * @param out the expected text
     * @param trivia the generated pieces
     */
    private static void appendTrivia(@NotNull final StringBuilder out,
                                     @NotNull final List<GreenTrivia> trivia) {
        for (final GreenTrivia piece : trivia) {
            out.append(piece.text());
        }
    }

    /**
     * Raises an invariant failure with a stable message.
     *
     * @param condition the invariant result
     * @param message the failure message
     */
    private static void require(final boolean condition, @NotNull final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

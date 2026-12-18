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

package de.splatgames.aether.nodes.syntax.anchor;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenBuilder;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Fuzzes anchor-map uniqueness, lookup and deterministic rebuilding over bounded random green trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnchorMapFuzzTest {

    /**
     * Maximum generated node nesting including the file root.
     */
    private static final int MAX_DEPTH = 12;

    /**
     * Node kinds from which random policies select items.
     */
    @NotNull
    private static final List<SyntaxKind> NODE_KINDS = List.of(
            AnchorFixtures.FILE,
            AnchorFixtures.SECTION,
            AnchorFixtures.ENTRY,
            AnchorFixtures.LIST,
            AnchorFixtures.WRAP,
            AnchorFixtures.ERROR_NODE);

    @FuzzTest
    @DisplayName("generated maps are unique ordered reversible and deterministic")
    void anchorMapInvariantsHold(@NotNull final FuzzedDataProvider data) {
        final SyntaxTree tree = randomTree(data);
        final int mask = data.consumeInt(0, (1 << NODE_KINDS.size()) - 1);
        final KindSet itemKinds = selectedKinds(mask);
        final int nameMode = data.consumeInt(0, 2);
        final String fixedName = data.consumeString(8);
        final AnchorPolicy policy = AnchorPolicy.of(itemKinds, node -> switch (nameMode) {
            case 0 -> null;
            case 1 -> firstTokenName(node);
            default -> fixedName;
        });
        final AnchorMap first = AnchorMap.build(tree, policy);
        final AnchorMap second = AnchorMap.build(tree, policy);
        final Set<AnchorId> unique = new HashSet<>();
        int expectedItems = 0;
        for (final WalkEvent<SyntaxNode> event : tree.root().preorder()) {
            if (event instanceof WalkEvent.Enter<SyntaxNode> enter && policy.isItem(enter.node())) {
                expectedItems++;
            }
        }

        require(first.ids().size() == expectedItems, "id count differs from independently selected node count");
        int previousStart = -1;
        for (final AnchorId id : first.ids()) {
            require(unique.add(id), "id list contains a duplicate");
            final SyntaxNode resolved = first.resolve(id);
            require(resolved != null, "listed id does not resolve");
            require(id.equals(first.idOf(resolved)), "resolved node does not map back to its id");
            final int start = resolved.fullRange().start();
            require(start >= previousStart, "resolved item starts are not in document order");
            previousStart = start;
        }
        require(first.ids().equals(second.ids()), "rebuilding the same tree changed ids");
        require(render(first.ids()).equals(render(second.ids())), "rebuilding the same tree changed renderings");
    }

    /**
     * Returns the first descendant token text for the generated naming mode.
     *
     * @param node the generated item candidate
     * @return first token text, or {@code null} for a token-less node
     */
    @Nullable
    private static String firstTokenName(@NotNull final SyntaxNode node) {
        final SyntaxToken token = node.firstToken();
        if (token == null) {
            return null;
        }
        return token.text();
    }

    /**
     * Generates a bounded tree with arbitrary token text and trivia.
     *
     * @param data the remaining fuzz input
     * @return a detached generated tree
     */
    @NotNull
    private static SyntaxTree randomTree(@NotNull final FuzzedDataProvider data) {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(AnchorFixtures.FILE);
        final int[] depth = {1};
        final int tokenCount = data.consumeInt(0, 32);
        for (int tokenIndex = 0; tokenIndex < tokenCount; tokenIndex++) {
            if (depth[0] < MAX_DEPTH && data.consumeBoolean()) {
                builder.startNode(nodeKind(data));
                depth[0]++;
            }
            builder.token(
                    data.consumeBoolean() ? AnchorFixtures.IDENT : AnchorFixtures.INT,
                    data.consumeString(8),
                    trivia(data),
                    trivia(data));
            if (depth[0] > 1 && data.consumeBoolean()) {
                builder.finishNode();
                depth[0]--;
            }
        }
        while (depth[0] > 0) {
            builder.finishNode();
            depth[0]--;
        }
        return SyntaxTree.detached(builder.finish());
    }

    /**
     * Chooses one valid node kind from the fixture registry.
     *
     * @param data the remaining fuzz input
     * @return the selected node kind
     */
    @NotNull
    private static SyntaxKind nodeKind(@NotNull final FuzzedDataProvider data) {
        return NODE_KINDS.get(data.consumeInt(1, NODE_KINDS.size() - 1));
    }

    /**
     * Generates either no trivia or one guaranteed non-empty arbitrary-text piece.
     *
     * @param data the remaining fuzz input
     * @return immutable trivia in document order
     */
    @NotNull
    private static List<GreenTrivia> trivia(@NotNull final FuzzedDataProvider data) {
        if (!data.consumeBoolean()) {
            return List.of();
        }
        return List.of(new GreenTrivia(AnchorFixtures.WHITESPACE, " " + data.consumeString(4)));
    }

    /**
     * Converts a random bit mask to an immutable kind set bound to the fixture registry.
     *
     * @param mask membership bits corresponding to {@link #NODE_KINDS}
     * @return the selected node kinds
     */
    @NotNull
    private static KindSet selectedKinds(final int mask) {
        final List<SyntaxKind> selected = new ArrayList<>();
        for (int index = 0; index < NODE_KINDS.size(); index++) {
            if ((mask & 1 << index) != 0) {
                selected.add(NODE_KINDS.get(index));
            }
        }
        return selected.isEmpty()
                ? KindSet.empty(AnchorFixtures.REGISTRY)
                : KindSet.copyOf(selected);
    }

    /**
     * Renders ids in fixed list order without relying on a hash collection's iteration.
     *
     * @param ids the document-order ids
     * @return immutable rendering values
     */
    @NotNull
    private static List<String> render(@NotNull final List<AnchorId> ids) {
        return ids.stream().map(AnchorId::toString).toList();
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

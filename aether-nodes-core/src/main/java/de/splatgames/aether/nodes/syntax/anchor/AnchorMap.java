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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes stable item ids in one immutable syntax tree.
 *
 * <h2>Building and lookup</h2>
 * {@link #build(SyntaxTree, AnchorPolicy)} walks nodes in preorder and asks the policy which nodes are items. An item's
 * id extends the nearest enclosing item's id with its kind, name and same-name occurrence. {@link #ids()} preserves
 * document order, {@link #idOf(SyntaxNode)} maps an item cursor to its id, and {@link #resolve(AnchorId)} maps an
 * equal id back to the exact cursor retained for the indexed tree. A node not selected as an item, a cursor from
 * another tree or an unknown id returns {@code null}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=anchorIds :
 * final GreenNode root = GreenNode.of(FILE, List.of(
 *         GreenNode.of(SECTION, List.of(
 *                 GreenToken.of(IDENT, "main"),
 *                 GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port"))),
 *                 GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port")))))));
 * final AnchorPolicy policy = AnchorPolicy.named(KindSet.of(SECTION, ENTRY), IDENT);
 * final List<String> result = AnchorMap.build(SyntaxTree.detached(root), policy)
 *         .ids().stream().map(AnchorId::toString).toList();
 * // ["SECTION:main", "SECTION:main/ENTRY:port", "SECTION:main/ENTRY:port#1"]
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Stability across revisions</h2>
 * A caller keeps an {@link AnchorId}, builds a fresh map for a new tree and resolves the old id in that map. An id
 * survives changes inside an item's body, insertion or removal of differently named or differently kinded items,
 * trivia changes and complete re-parsing. It does not survive renaming the item or an enclosing item, changing an item
 * kind, reordering equal kind-and-name items, or inserting an equal kind-and-name item before it. A positional item
 * with a {@code null} name survives only insertions after it.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=anchorSurvivesEdit :
 * final GreenNode firstRoot = GreenNode.of(FILE, List.of(
 *         GreenNode.of(SECTION, List.of(
 *                 GreenToken.of(IDENT, "main"),
 *                 GreenNode.of(ENTRY, List.of(
 *                         GreenToken.of(IDENT, "port"), GreenToken.of(IDENT, "80"))),
 *                 GreenNode.of(ENTRY, List.of(
 *                         GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "local")))))));
 * final GreenNode secondRoot = GreenNode.of(FILE, List.of(
 *         GreenNode.of(SECTION, List.of(
 *                 GreenToken.of(IDENT, "main"),
 *                 GreenNode.of(ENTRY, List.of(
 *                         GreenToken.of(IDENT, "port"), GreenToken.of(IDENT, "443"))),
 *                 GreenNode.of(ENTRY, List.of(
 *                         GreenToken.of(IDENT, "debug"), GreenToken.of(IDENT, "on"))),
 *                 GreenNode.of(ENTRY, List.of(
 *                         GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "remote")))))));
 * final AnchorPolicy policy = AnchorPolicy.named(KindSet.of(SECTION, ENTRY), IDENT);
 * final SyntaxTree first = SyntaxTree.detached(firstRoot);
 * final SyntaxNode oldHost = first.root().child(SECTION).children(ENTRY).get(1);
 * final AnchorId hostId = Objects.requireNonNull(AnchorMap.build(first, policy).idOf(oldHost));
 * final AnchorMap current = AnchorMap.build(SyntaxTree.detached(secondRoot), policy);
 * final String result = Objects.requireNonNull(current.resolve(hostId)).text();
 * // "hostremote"
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation and performance</h2>
 * Building takes one preorder pass and linear time in the number of nodes. The index uses space linear in the number
 * of items plus their retained ancestor cursors; transient traversal state is linear in tree depth. The cancellable
 * overload checks after every 1,024 entered nodes. A completed map retains the tree, one exact red cursor per item and
 * the ancestor cursor paths reachable from them. The node-to-id table is keyed directly by the deterministic
 * {@link SyntaxNode} value contract, which distinguishes exact red positions without deriving identity hash codes.
 * No lookup walks a subtree. No source span is requested, so detached trees are supported.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe after construction. The supplied policy is used only by the building thread
 * and is not retained.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorPolicy
 * @see AnchorId
 * @see de.splatgames.aether.nodes.syntax.SyntaxNodePtr
 */
@ApiStatus.Experimental
public final class AnchorMap {

    /**
     * Number of entered nodes between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Tree whose exact item cursors are retained by the index.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Unmodifiable item ids in node preorder and therefore document order.
     */
    @NotNull
    private final List<AnchorId> ids;

    /**
     * Exact item cursor to id lookup, never exposed or mutated after construction.
     */
    @NotNull
    private final Map<SyntaxNode, AnchorId> idsByNode;

    /**
     * Structural id to exact item cursor lookup, never exposed or mutated after construction.
     */
    @NotNull
    private final Map<AnchorId, SyntaxNode> nodesById;

    /**
     * Publishes values that were completed by one local build.
     *
     * @param tree the indexed syntax tree
     * @param ids the unmodifiable document-order ids
     * @param idsByNode the completed node-to-id lookup
     * @param nodesById the completed id-to-node lookup
     */
    private AnchorMap(@NotNull final SyntaxTree tree, @NotNull final List<AnchorId> ids,
                      @NotNull final Map<SyntaxNode, AnchorId> idsByNode,
                      @NotNull final Map<AnchorId, SyntaxNode> nodesById) {
        this.tree = tree;
        this.ids = ids;
        this.idsByNode = idsByNode;
        this.nodesById = nodesById;
    }

    /**
     * Builds an item index without a cancellation request.
     *
     * @param tree the immutable tree to index
     * @param policy the item and naming policy
     * @return a new complete anchor map
     * @throws NullPointerException if {@code tree} or {@code policy} is {@code null}
     * @throws RuntimeException if a policy callback throws one; the same exception propagates unchanged
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static AnchorMap build(@NotNull final SyntaxTree tree, @NotNull final AnchorPolicy policy) {
        return build(tree, policy, Cancellation.NONE);
    }

    /**
     * Builds an item index with bounded cancellation checks.
     *
     * <p>The policy receives every node exactly once in document order. Cancellation is checked after each 1,024
     * entered nodes, before that node is offered to the policy. A smaller tree therefore completes without observing a
     * cancellation request.
     *
     * @param tree the immutable tree to index
     * @param policy the item and naming policy
     * @param cancellation the cancellation policy checked at the bounded interval
     * @return a new complete anchor map
     * @throws NullPointerException if any argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws RuntimeException if a policy callback throws one; the same exception propagates unchanged
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static AnchorMap build(@NotNull final SyntaxTree tree, @NotNull final AnchorPolicy policy,
                                  @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<AnchorId> ids = new ArrayList<>();
        final Map<SyntaxNode, AnchorId> idsByNode = new LinkedHashMap<>();
        final Map<AnchorId, SyntaxNode> nodesById = new LinkedHashMap<>();
        final Deque<Scope> scopes = new ArrayDeque<>();
        scopes.push(new Scope(null, -1));
        int openNodes = 0;
        int visited = 0;
        for (final WalkEvent<SyntaxNode> event : tree.root().preorder()) {
            if (event instanceof WalkEvent.Enter<SyntaxNode> enter) {
                visited++;
                if (visited % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxNode node = enter.node();
                if (policy.isItem(node)) {
                    final String name = policy.name(node);
                    final Scope enclosing = scopes.peek();
                    final int disambiguator = enclosing.nextDisambiguator(node.kind(), name);
                    final AnchorId id = new AnchorId(enclosing.parentId, node.kind(), name, disambiguator);
                    ids.add(id);
                    idsByNode.put(node, id);
                    nodesById.put(id, node);
                    scopes.push(new Scope(id, openNodes));
                }
                openNodes++;
            } else {
                openNodes--;
                if (scopes.peek().depth == openNodes) {
                    scopes.pop();
                }
            }
        }
        return new AnchorMap(tree, List.copyOf(ids), idsByNode, nodesById);
    }

    /**
     * Returns the id assigned to one exact item cursor.
     *
     * <p>Fresh cursors for the same position in the indexed tree compare by value and resolve normally. A node not
     * selected as an item and every cursor owned by another tree return {@code null}.
     *
     * @param item the candidate item cursor
     * @return the recorded id, or {@code null} when the cursor is not an item in this map
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public AnchorId idOf(@NotNull final SyntaxNode item) {
        return this.idsByNode.get(Objects.requireNonNull(item, "item"));
    }

    /**
     * Resolves a structural id to the exact item cursor retained for the indexed tree.
     *
     * <p>An equal id built over another revision resolves when its complete item path still exists. Kinds from another
     * registry do not compare equal even when their ids and names match.
     *
     * @param id the item id to resolve
     * @return the matching node from {@link #tree()}, or {@code null} when no item has that path
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxNode resolve(@NotNull final AnchorId id) {
        return this.nodesById.get(Objects.requireNonNull(id, "id"));
    }

    /**
     * Returns every item id in document order.
     *
     * <p>The same unmodifiable list instance is returned on every call. A policy that marks no nodes produces an empty
     * list; modification attempts throw {@link UnsupportedOperationException}.
     *
     * @return the fixed document-order id list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<AnchorId> ids() {
        return this.ids;
    }

    /**
     * Returns the tree whose exact item cursors are indexed.
     *
     * @return the tree supplied to {@link #build(SyntaxTree, AnchorPolicy)}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree tree() {
        return this.tree;
    }

    /**
     * Returns a bounded summary without materializing tree text or ids.
     *
     * @return the item count and bounded tree description
     */
    @NotNull
    @Override
    public String toString() {
        return "AnchorMap[items=" + this.ids.size() + ", tree=" + this.tree + "]";
    }

    /**
     * Holds the same-name counters for one enclosing item during the preorder walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Scope {

        /**
         * Id extended by direct and indirectly nested items in the scope.
         */
        @Nullable
        private final AnchorId parentId;

        /**
         * Open-node depth at which the item owning the scope is left.
         */
        private final int depth;

        /**
         * Next disambiguator for each kind-and-name pair, queried but never iterated.
         */
        @NotNull
        private final Map<CountKey, Integer> counters = new HashMap<>();

        /**
         * Opens a naming scope at one traversal depth.
         *
         * @param parentId the id extended by items in the scope, or {@code null} for the root scope
         * @param depth the depth at which the scope closes
         */
        private Scope(@Nullable final AnchorId parentId, final int depth) {
            this.parentId = parentId;
            this.depth = depth;
        }

        /**
         * Returns and advances the occurrence counter for one item signature.
         *
         * @param kind the item kind
         * @param name the stable item name, or {@code null}
         * @return the zero-based occurrence before the counter advances
         */
        private int nextDisambiguator(@NotNull final SyntaxKind kind, @Nullable final String name) {
            final CountKey key = new CountKey(kind, name);
            final int current = this.counters.getOrDefault(key, 0);
            this.counters.put(key, current + 1);
            return current;
        }
    }

    /**
     * Keys a disambiguator counter by kind identity and nullable name value.
     *
     * @param kind the item kind
     * @param name the stable item name, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CountKey(@NotNull SyntaxKind kind, @Nullable String name) {
    }
}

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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * Decides which syntax nodes are stable items and supplies their names.
 *
 * <h2>Contract</h2>
 * {@link AnchorMap#build(de.splatgames.aether.nodes.syntax.SyntaxTree, AnchorPolicy)} calls {@link #isItem(SyntaxNode)}
 * exactly once for every node in document order. When the result is {@code true}, it immediately calls
 * {@link #name(SyntaxNode)} exactly once and opens a naming scope for descendant items. Tokens and trivia are never
 * offered to a policy.
 *
 * <p>Both operations must be pure functions of the supplied node. Stable names must come from syntax that remains the
 * same when unrelated text moves; an absolute offset is not a stable name. Returning {@code null} creates a positional
 * item identified by kind and disambiguator alone. The empty string is a distinct, non-null name.
 *
 * <p>Exceptions from either operation propagate unchanged from {@code AnchorMap.build}; no partial map is returned.
 * Calls within one build occur on one thread, so an implementation need not support concurrent callbacks. Methods added
 * to the interface after its first release are default methods.
 *
 * <h2>Factories</h2>
 * {@link #named(KindSet, SyntaxKind)} covers declarations whose name is a direct token child. {@link #of(KindSet,
 * Function)} accepts a custom naming function for other tree shapes. Both factories return opaque immutable
 * implementations; no implementation class forms part of this public API.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=anchorCustomPolicy :
 * final GreenNode root = GreenNode.of(FILE, List.of(
 *         GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "a"))),
 *         GreenNode.of(ENTRY, List.of()),
 *         GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "a")))));
 * final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(ENTRY), node -> {
 *     final SyntaxToken key = node.firstToken();
 *     return key == null ? null : key.text();
 * });
 * final List<String> result = AnchorMap.build(SyntaxTree.detached(root), policy)
 *         .ids().stream().map(AnchorId::toString).toList();
 * // ["ENTRY:a", "ENTRY", "ENTRY:a#1"]
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorMap
 * @see AnchorId
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface AnchorPolicy {

    /**
     * Reports whether a node is an item and therefore opens a naming scope.
     *
     * @param node the non-null node visited in document order
     * @return {@code true} when the node receives an anchor
     */
    boolean isItem(@NotNull final SyntaxNode node);

    /**
     * Returns the stable name of an item selected by {@link #isItem(SyntaxNode)}.
     *
     * @param item the non-null node just accepted as an item
     * @return the stable item name, or {@code null} for a positional item
     */
    @Nullable
    String name(@NotNull final SyntaxNode item);

    /**
     * Creates a policy from an item-kind set and a naming function.
     *
     * <p>A node from another kind registry is not an item. The naming function runs only for matching nodes. It may
     * return {@code null}. Its exceptions propagate unchanged when a map is built. The returned policy retains both
     * arguments and is immutable; the caller must keep the supplied function pure for anchor stability.
     *
     * @param itemKinds the node kinds that identify items
     * @param names the function deriving a stable name or {@code null}
     * @return a new policy backed by the supplied function
     * @throws NullPointerException if {@code itemKinds} or {@code names} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static AnchorPolicy of(@NotNull final KindSet itemKinds,
                           @NotNull final Function<? super SyntaxNode, String> names) {
        return AnchorPolicyImplementations.of(itemKinds, names);
    }

    /**
     * Creates a policy that reads an item's first direct token child of one kind.
     *
     * <p>A node from another kind registry is not an item. A matching item without a direct {@code nameToken} child has
     * a {@code null} name. Descendant tokens nested below another node are deliberately ignored; use
     * {@link #of(KindSet, Function)} when a language stores names deeper in an item.
     *
     * @param itemKinds the node kinds that identify items
     * @param nameToken the direct token-child kind carrying the name
     * @return a new direct-child naming policy
     * @throws NullPointerException if {@code itemKinds} or {@code nameToken} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static AnchorPolicy named(@NotNull final KindSet itemKinds, @NotNull final SyntaxKind nameToken) {
        return AnchorPolicyImplementations.named(itemKinds, nameToken);
    }
}

/**
 * Holds the private factory-policy implementations outside the public SPI's member namespace.
 *
 * <p>Java makes every type declared directly in an interface public and static. This package-private holder therefore
 * keeps the concrete factory types private while {@link AnchorPolicy} remains an interface that callers can implement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AnchorPolicyImplementations {

    /**
     * Prevents construction of the implementation holder.
     */
    private AnchorPolicyImplementations() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates the function-backed private policy implementation.
     *
     * @param itemKinds the node kinds that identify items
     * @param names the function deriving a stable name or {@code null}
     * @return a policy backed by the supplied function
     * @throws NullPointerException if {@code itemKinds} or {@code names} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static AnchorPolicy of(@NotNull final KindSet itemKinds,
                           @NotNull final Function<? super SyntaxNode, String> names) {
        return new FunctionAnchorPolicy(
                Objects.requireNonNull(itemKinds, "itemKinds"), Objects.requireNonNull(names, "names"));
    }

    /**
     * Creates the direct-token private policy implementation.
     *
     * @param itemKinds the node kinds that identify items
     * @param nameToken the direct token-child kind carrying the name
     * @return a direct-child naming policy
     * @throws NullPointerException if {@code itemKinds} or {@code nameToken} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static AnchorPolicy named(@NotNull final KindSet itemKinds, @NotNull final SyntaxKind nameToken) {
        return new NamedAnchorPolicy(
                Objects.requireNonNull(itemKinds, "itemKinds"), Objects.requireNonNull(nameToken, "nameToken"));
    }

    /**
     * Implements a kind-filtered policy with a caller-supplied naming function.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see AnchorPolicy#of(KindSet, Function)
     */
    private static final class FunctionAnchorPolicy implements AnchorPolicy {

        /**
         * Kinds whose nodes become items.
         */
        @NotNull
        private final KindSet itemKinds;

        /**
         * Callback deriving names for accepted items.
         */
        @NotNull
        private final Function<? super SyntaxNode, String> names;

        /**
         * Retains the validated immutable kind set and naming callback.
         *
         * @param itemKinds the accepted item kinds
         * @param names the item naming callback
         */
        FunctionAnchorPolicy(@NotNull final KindSet itemKinds,
                             @NotNull final Function<? super SyntaxNode, String> names) {
            this.itemKinds = itemKinds;
            this.names = names;
        }

        /**
         * Tests registry identity before unchecked id membership.
         *
         * @param node the visited syntax node
         * @return whether the node kind belongs to the configured set
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @Override
        public boolean isItem(@NotNull final SyntaxNode node) {
            Objects.requireNonNull(node, "node");
            final SyntaxKind kind = node.kind();
            return this.itemKinds.registry().equals(kind.registry()) && this.itemKinds.containsId(kind.id());
        }

        /**
         * Applies the retained callback without changing its result or exception.
         *
         * @param item the accepted item node
         * @return the callback result, including {@code null}
         * @throws NullPointerException if {@code item} is {@code null}
         */
        @Nullable
        @Override
        public String name(@NotNull final SyntaxNode item) {
            return this.names.apply(Objects.requireNonNull(item, "item"));
        }
    }

    /**
     * Implements a kind-filtered policy whose names are direct token-child text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see AnchorPolicy#named(KindSet, SyntaxKind)
     */
    private static final class NamedAnchorPolicy implements AnchorPolicy {

        /**
         * Kinds whose nodes become items.
         */
        @NotNull
        private final KindSet itemKinds;

        /**
         * Direct token kind whose text supplies an item name.
         */
        @NotNull
        private final SyntaxKind nameToken;

        /**
         * Retains the validated immutable kind set and token kind.
         *
         * @param itemKinds the accepted item kinds
         * @param nameToken the direct name-token kind
         */
        NamedAnchorPolicy(@NotNull final KindSet itemKinds, @NotNull final SyntaxKind nameToken) {
            this.itemKinds = itemKinds;
            this.nameToken = nameToken;
        }

        /**
         * Tests registry identity before unchecked id membership.
         *
         * @param node the visited syntax node
         * @return whether the node kind belongs to the configured set
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @Override
        public boolean isItem(@NotNull final SyntaxNode node) {
            Objects.requireNonNull(node, "node");
            final SyntaxKind kind = node.kind();
            return this.itemKinds.registry().equals(kind.registry()) && this.itemKinds.containsId(kind.id());
        }

        /**
         * Reads the first matching direct token without searching descendants.
         *
         * @param item the accepted item node
         * @return direct token text, or {@code null} when no matching child exists
         * @throws NullPointerException if {@code item} is {@code null}
         */
        @Nullable
        @Override
        public String name(@NotNull final SyntaxNode item) {
            Objects.requireNonNull(item, "item");
            final SyntaxToken token = item.token(this.nameToken);
            return token == null ? null : token.text();
        }
    }
}

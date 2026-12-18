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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies anchor-map traversal, scopes, lookup, stability and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnchorMapTest {

    /**
     * Depth that exposes recursive map construction on a deliberately small thread stack.
     */
    private static final int DEEP_DEPTH = 100_000;

    /**
     * Worker stack size used to prove construction is iterative.
     */
    private static final long STACK_SIZE = 256L * 1_024;

    @Test
    @DisplayName("ids follow node document order and duplicate names receive zero-based suffixes")
    void idsFollowDocumentOrder() {
        final AnchorMap map = AnchorMap.build(AnchorFixtures.config(), namedItems());

        assertThat(map.ids()).extracting(AnchorId::toString).containsExactly(
                "SECTION:main",
                "SECTION:main/ENTRY:host",
                "SECTION:server",
                "SECTION:server/ENTRY:port",
                "SECTION:server/ENTRY:port#1");
    }

    @Test
    @DisplayName("idOf and resolve round-trip items but reject non-items and foreign-tree cursors")
    void lookupsRoundTripExactItems() {
        final SyntaxTree tree = AnchorFixtures.config();
        final AnchorMap map = AnchorMap.build(tree, namedItems());
        final SyntaxNode freshSection = tree.root().child(AnchorFixtures.SECTION);
        final SyntaxTree foreign = SyntaxTree.detached(tree.green());
        final SyntaxNode foreignSection = foreign.root().child(AnchorFixtures.SECTION);

        assertAll(
                () -> assertThat(map.ids()).allSatisfy(id -> {
                    final SyntaxNode item = map.resolve(id);
                    assertThat(item).isNotNull();
                    assertThat(map.idOf(item)).isEqualTo(id);
                }),
                () -> assertThat(map.idOf(freshSection).toString()).isEqualTo("SECTION:main"),
                () -> assertThat(map.idOf(tree.root())).isNull(),
                () -> assertThat(map.idOf(foreign.root())).isNull(),
                () -> assertThat(map.idOf(foreignSection)).isNull());
    }

    @Test
    @DisplayName("resolve rejects an absent path and a foreign kind despite an equal registry-local id")
    void resolveRejectsUnknownIds() {
        final AnchorMap populated = AnchorMap.build(AnchorFixtures.config(), namedItems());
        final AnchorMap empty = AnchorMap.build(AnchorFixtures.empty(), namedItems());
        final AnchorId localId = populated.ids().get(0);
        final KindRegistry foreignRegistry = KindRegistry.create();
        foreignRegistry.register("foreign", "FILE", KindSpec.node());
        final SyntaxKind foreignSection = foreignRegistry.register("foreign", "SECTION", KindSpec.node());
        final AnchorId foreignId = new AnchorId(null, foreignSection, "main", 0);

        assertAll(
                () -> assertThat(empty.resolve(localId)).isNull(),
                () -> assertThat(foreignSection.id()).isEqualTo(AnchorFixtures.SECTION.id()),
                () -> assertThat(foreignId.hashCode()).isEqualTo(localId.hashCode()),
                () -> assertThat(foreignId).isNotEqualTo(localId),
                () -> assertThat(populated.resolve(foreignId)).isNull());
    }

    @Test
    @DisplayName("same-name counters belong to the nearest enclosing item rather than the tree parent")
    void disambiguatorsUseItemScopes() {
        final GreenNode section = GreenNode.of(AnchorFixtures.SECTION, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "s"),
                GreenNode.of(AnchorFixtures.LIST, List.of(
                        GreenNode.of(AnchorFixtures.ENTRY,
                                List.of(GreenToken.of(AnchorFixtures.IDENT, "a"))))),
                GreenNode.of(AnchorFixtures.LIST, List.of(
                        GreenNode.of(AnchorFixtures.ENTRY,
                                List.of(GreenToken.of(AnchorFixtures.IDENT, "a"))))),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "a")))));
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(AnchorFixtures.FILE, List.of(section)));
        final AnchorMap map = AnchorMap.build(tree, namedItems());

        assertThat(map.ids()).extracting(AnchorId::toString).containsExactly(
                "SECTION:s",
                "SECTION:s/ENTRY:a",
                "SECTION:s/ENTRY:a#1",
                "SECTION:s/ENTRY:a#2");
    }

    @Test
    @DisplayName("equal names under different items and inside an equal-name item restart at zero")
    void nestedScopesRestartDisambiguators() {
        final GreenNode left = GreenNode.of(AnchorFixtures.SECTION, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "left"),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "x")))));
        final GreenNode right = GreenNode.of(AnchorFixtures.SECTION, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "right"),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "x")))));
        final GreenNode inner = GreenNode.of(
                AnchorFixtures.SECTION, List.of(GreenToken.of(AnchorFixtures.IDENT, "same")));
        final GreenNode outer = GreenNode.of(AnchorFixtures.SECTION, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "same"), inner));
        final SyntaxTree tree = SyntaxTree.detached(
                GreenNode.of(AnchorFixtures.FILE, List.of(left, right, outer)));
        final AnchorMap map = AnchorMap.build(tree, namedItems());

        assertThat(map.ids()).extracting(AnchorId::toString).containsExactly(
                "SECTION:left",
                "SECTION:left/ENTRY:x",
                "SECTION:right",
                "SECTION:right/ENTRY:x",
                "SECTION:same",
                "SECTION:same/SECTION:same");
    }

    @Test
    @DisplayName("red node hashes include the index in parent")
    void redHashesIncludeIndexInParent() {
        final GreenNode innerGreen = GreenNode.of(AnchorFixtures.SECTION, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "x")));
        final GreenNode middleGreen = GreenNode.of(AnchorFixtures.SECTION, List.of(innerGreen));
        final GreenNode outerGreen = GreenNode.of(AnchorFixtures.SECTION, List.of(middleGreen));
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(AnchorFixtures.FILE, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "a"),
                GreenToken.of(AnchorFixtures.IDENT, "b"),
                outerGreen)));
        final SyntaxNode outer = tree.root().child(AnchorFixtures.SECTION);
        final SyntaxNode middle = outer.child(AnchorFixtures.SECTION);
        final SyntaxNode inner = middle.child(AnchorFixtures.SECTION);

        assertAll(
                () -> assertThat(outer.indexInParent()).isEqualTo(2),
                () -> assertThat(middle.indexInParent()).isZero(),
                () -> assertThat(inner.indexInParent()).isZero(),
                () -> assertThat(outer.hashCode()).isNotEqualTo(middle.hashCode()),
                () -> assertThat(middle.hashCode()).isEqualTo(inner.hashCode()));
    }

    @Test
    @DisplayName("nested same-kind same-range items resolve to their exact separate nodes")
    void wrapperItemsResolveExactly() {
        final SyntaxTree tree = AnchorFixtures.wrappers();
        final SyntaxNode outer = tree.root().child(AnchorFixtures.SECTION);
        final SyntaxNode inner = outer.child(AnchorFixtures.SECTION);
        final AnchorPolicy policy = AnchorPolicy.of(
                KindSet.of(AnchorFixtures.SECTION), node -> Objects.requireNonNull(node.firstToken()).text());
        final AnchorMap map = AnchorMap.build(tree, policy);
        final AnchorId outerId = map.idOf(outer);
        final AnchorId innerId = map.idOf(inner);

        assertAll(
                () -> assertThat(outer.fullRange()).isEqualTo(inner.fullRange()),
                () -> assertThat(outer.hashCode()).isEqualTo(inner.hashCode()),
                () -> assertThat(outerId).isNotEqualTo(innerId),
                () -> assertThat(map.resolve(outerId)).isEqualTo(outer).isNotEqualTo(inner),
                () -> assertThat(map.resolve(innerId)).isEqualTo(inner).isNotEqualTo(outer),
                () -> assertThat(map.ids()).extracting(AnchorId::toString).containsExactly(
                        "SECTION:same", "SECTION:same/SECTION:same"));
    }

    @Test
    @DisplayName("interned zero-width items at one offset remain separate lookup keys")
    void zeroWidthItemsRemainDistinct() {
        final SyntaxTree tree = AnchorFixtures.zeroWidth();
        final List<SyntaxNode> wrappers = tree.root().children(AnchorFixtures.WRAP);
        final SyntaxNode first = wrappers.get(0).child(AnchorFixtures.ERROR_NODE);
        final SyntaxNode second = wrappers.get(1).child(AnchorFixtures.ERROR_NODE);
        final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(AnchorFixtures.ERROR_NODE), node -> null);
        final AnchorMap map = AnchorMap.build(tree, policy);

        assertAll(
                () -> assertThat(first.green()).isSameAs(second.green()),
                () -> assertThat(first.fullRange()).isEqualTo(second.fullRange()),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(map.ids()).extracting(AnchorId::toString)
                        .containsExactly("ERROR_NODE", "ERROR_NODE#1"),
                () -> assertThat(map.resolve(map.idOf(first))).isEqualTo(first),
                () -> assertThat(map.resolve(map.idOf(second))).isEqualTo(second));
    }

    @Test
    @DisplayName("an old id resolves after body edits and different-name insertion but not after renaming")
    void idsResolveAcrossRevisions() {
        final GreenNode firstRoot = GreenNode.of(AnchorFixtures.FILE, List.of(
                GreenNode.of(AnchorFixtures.SECTION, List.of(
                        GreenToken.of(AnchorFixtures.IDENT, "main"),
                        GreenNode.of(AnchorFixtures.ENTRY, List.of(
                                GreenToken.of(AnchorFixtures.IDENT, "port"),
                                GreenToken.of(AnchorFixtures.INT, "80"))),
                        GreenNode.of(AnchorFixtures.ENTRY, List.of(
                                GreenToken.of(AnchorFixtures.IDENT, "host"),
                                GreenToken.of(AnchorFixtures.IDENT, "local")))))));
        final GreenNode secondRoot = GreenNode.of(AnchorFixtures.FILE, List.of(
                GreenNode.of(AnchorFixtures.SECTION, List.of(
                        GreenToken.of(AnchorFixtures.IDENT, "main"),
                        GreenNode.of(AnchorFixtures.ENTRY, List.of(
                                GreenToken.of(AnchorFixtures.IDENT, "port"),
                                GreenToken.of(AnchorFixtures.INT, "443"))),
                        GreenNode.of(AnchorFixtures.ENTRY, List.of(
                                GreenToken.of(AnchorFixtures.IDENT, "debug"),
                                GreenToken.of(AnchorFixtures.IDENT, "on"))),
                        GreenNode.of(AnchorFixtures.ENTRY, List.of(
                                GreenToken.of(AnchorFixtures.IDENT, "host"),
                                GreenToken.of(AnchorFixtures.IDENT, "remote")))))));
        final GreenNode renamedRoot = GreenNode.of(AnchorFixtures.FILE, List.of(
                GreenNode.of(AnchorFixtures.SECTION, List.of(
                        GreenToken.of(AnchorFixtures.IDENT, "main"),
                        GreenNode.of(AnchorFixtures.ENTRY, List.of(
                                GreenToken.of(AnchorFixtures.IDENT, "renamed"),
                                GreenToken.of(AnchorFixtures.IDENT, "remote")))))));
        final SyntaxTree first = SyntaxTree.detached(firstRoot);
        final SyntaxNode oldHost = first.root().child(AnchorFixtures.SECTION)
                .children(AnchorFixtures.ENTRY).get(1);
        final AnchorId oldId = Objects.requireNonNull(AnchorMap.build(first, namedItems()).idOf(oldHost));
        final AnchorMap current = AnchorMap.build(SyntaxTree.detached(secondRoot), namedItems());
        final AnchorMap renamed = AnchorMap.build(SyntaxTree.detached(renamedRoot), namedItems());
        final SyntaxNode resolved = current.resolve(oldId);

        assertAll(
                () -> assertThat(resolved).isNotNull(),
                () -> assertThat(resolved.text()).isEqualTo("hostremote"),
                () -> assertThat(current.ids()).allSatisfy(id -> assertThat(id).isNotSameAs(oldId)),
                () -> assertThat(renamed.resolve(oldId)).isNull());
    }

    @Test
    @DisplayName("name-token trivia changes do not affect ids")
    void triviaDoesNotAffectIds() {
        final List<AnchorId> plain = AnchorMap.build(AnchorFixtures.config(), namedItems()).ids();
        final List<AnchorId> withTrivia = AnchorMap.build(AnchorFixtures.trivia(), namedItems()).ids();

        assertThat(withTrivia).containsExactlyElementsOf(plain);
    }

    @Test
    @DisplayName("empty, positional and escaped names remain distinct and printable")
    void unusualNamesRemainDistinct() {
        final GreenNode root = GreenNode.of(AnchorFixtures.FILE, List.of(
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, ""))),
                GreenNode.of(AnchorFixtures.ENTRY, List.of()),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "a/b"))),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "a#1"))),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "a\"b"))),
                GreenNode.of(AnchorFixtures.ENTRY, List.of(GreenToken.of(AnchorFixtures.IDENT, "\uD800")))));
        final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(AnchorFixtures.ENTRY), node -> {
            final SyntaxToken token = node.firstToken();
            return token == null ? null : token.text();
        });
        final AnchorMap map = AnchorMap.build(SyntaxTree.detached(root), policy);

        assertAll(
                () -> assertThat(map.ids()).doesNotHaveDuplicates(),
                () -> assertThat(map.ids()).extracting(AnchorId::toString).containsExactly(
                        "ENTRY:\"\"",
                        "ENTRY",
                        "ENTRY:\"a/b\"",
                        "ENTRY:\"a#1\"",
                        "ENTRY:\"a\\\"b\"",
                        "ENTRY:\"\\u{D800}\""));
    }

    @Test
    @DisplayName("policy callbacks run exactly once per applicable node in document order")
    @SuppressWarnings("RequireJavadocPresent")
    void policyCallbacksRunOnce() {
        final AtomicInteger itemCalls = new AtomicInteger();
        final AtomicInteger nameCalls = new AtomicInteger();
        final List<String> calls = new ArrayList<>();
        final AnchorPolicy policy = new AnchorPolicy() {
            /* Counts every node offered by the traversal. */
            @Override
            public boolean isItem(@NotNull final SyntaxNode node) {
                itemCalls.incrementAndGet();
                calls.add("is:" + node.kind().name());
                return node.kind().equals(AnchorFixtures.SECTION)
                        || node.kind().equals(AnchorFixtures.ENTRY);
            }

            /* Counts each node accepted as an item. */
            @Nullable
            @Override
            public String name(@NotNull final SyntaxNode item) {
                nameCalls.incrementAndGet();
                final SyntaxToken token = item.token(AnchorFixtures.IDENT);
                final String name = token == null ? null : token.text();
                calls.add("name:" + name);
                return name;
            }
        };

        AnchorMap.build(AnchorFixtures.config(), policy);

        assertAll(
                () -> assertThat(itemCalls).hasValue(6),
                () -> assertThat(nameCalls).hasValue(5),
                () -> assertThat(calls).containsExactly(
                        "is:FILE",
                        "is:SECTION", "name:main",
                        "is:ENTRY", "name:host",
                        "is:SECTION", "name:server",
                        "is:ENTRY", "name:port",
                        "is:ENTRY", "name:port"));
    }

    @Test
    @DisplayName("policy exceptions propagate unchanged and no map is returned")
    @SuppressWarnings("RequireJavadocPresent")
    void policyExceptionsPropagateUnchanged() {
        final IllegalStateException itemFailure = new IllegalStateException("item failed");
        final IllegalStateException nameFailure = new IllegalStateException("name failed");
        final AnchorPolicy itemPolicy = new AnchorPolicy() {
            /* Fails at the first visited node. */
            @Override
            public boolean isItem(@NotNull final SyntaxNode node) {
                throw itemFailure;
            }

            /* Cannot be reached after item classification fails. */
            @Nullable
            @Override
            public String name(@NotNull final SyntaxNode item) {
                return null;
            }
        };
        final AnchorPolicy namePolicy = AnchorPolicy.of(
                KindSet.of(AnchorFixtures.SECTION), node -> {
                    throw nameFailure;
                });

        assertAll(
                () -> assertThatThrownBy(() -> AnchorMap.build(AnchorFixtures.config(), itemPolicy))
                        .isSameAs(itemFailure),
                () -> assertThatThrownBy(() -> AnchorMap.build(AnchorFixtures.config(), namePolicy))
                        .isSameAs(nameFailure));
    }

    @Test
    @SuppressWarnings("RequireJavadocPresent")
    @DisplayName("cancellation is observed exactly at the 1024-node interval before policy callbacks")
    void cancellationUsesBoundedInterval() {
        final AtomicInteger policyCalls = new AtomicInteger();
        final AnchorPolicy countingPolicy = new AnchorPolicy() {
            @Override
            public boolean isItem(@NotNull final SyntaxNode node) {
                policyCalls.incrementAndGet();
                return false;
            }

            @Nullable
            @Override
            public String name(@NotNull final SyntaxNode item) {
                throw new AssertionError("name must not be called for a non-item");
            }
        };
        final AnchorMap small = AnchorMap.build(AnchorFixtures.config(), namedItems(), () -> true);
        final AnchorMap ordinary = AnchorMap.build(AnchorFixtures.config(), namedItems());
        final AnchorMap explicit = AnchorMap.build(AnchorFixtures.config(), namedItems(), Cancellation.NONE);

        assertThat(AnchorMap.build(AnchorFixtures.deepItems(1_023), countingPolicy, () -> true).ids()).isEmpty();
        assertThat(policyCalls).hasValue(1_023);

        policyCalls.set(0);
        assertThatExceptionOfType(CancelledException.class)
                .isThrownBy(() -> AnchorMap.build(AnchorFixtures.deepItems(1_024), countingPolicy, () -> true));
        assertThat(policyCalls).hasValue(1_023);

        policyCalls.set(0);
        assertThatExceptionOfType(CancelledException.class)
                .isThrownBy(() -> AnchorMap.build(AnchorFixtures.deepItems(1_025), countingPolicy, () -> true));

        assertAll(
                () -> assertThat(policyCalls).hasValue(1_023),
                () -> assertThat(small.ids()).hasSize(5),
                () -> assertThat(explicit.ids()).containsExactlyElementsOf(ordinary.ids()));
    }

    @Test
    @DisplayName("public operations reject null arguments by parameter name")
    void operationsRejectNullArguments() {
        final SyntaxTree tree = AnchorFixtures.config();
        final AnchorPolicy policy = namedItems();
        final AnchorMap map = AnchorMap.build(tree, policy);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorMap.build(null, policy))
                        .withMessage("tree"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorMap.build(tree, null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorMap.build(tree, policy, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.idOf(null))
                        .withMessage("item"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.resolve(null))
                        .withMessage("id"));
    }

    @Test
    @DisplayName("ids are unmodifiable and stable while tree and string summary remain bounded")
    void accessorsExposeImmutableValues() {
        final SyntaxTree tree = AnchorFixtures.config();
        final AnchorMap map = AnchorMap.build(tree, namedItems());
        final List<AnchorId> ids = map.ids();

        assertAll(
                () -> assertThat(map.ids()).isSameAs(ids),
                () -> assertThat(map.tree()).isSameAs(tree),
                () -> assertThatThrownBy(() -> ids.add(ids.get(0)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> ids.remove(0))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> ids.set(0, ids.get(0)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(map.toString()).isEqualTo(
                        "AnchorMap[items=5, tree=SyntaxTree[unit=detached, root=FILE, length=32]]"));
    }

    @Test
    @DisplayName("an empty detached tree yields an empty map and no accidental lookup")
    void emptyDetachedTreeBuildsNormally() {
        final SyntaxTree tree = AnchorFixtures.empty();
        final AnchorMap map = AnchorMap.build(tree, namedItems());
        final AnchorId unknown = new AnchorId(null, AnchorFixtures.SECTION, "missing", 0);

        assertAll(
                () -> assertThat(map.ids()).isEmpty(),
                () -> assertThat(map.idOf(tree.root())).isNull(),
                () -> assertThat(map.resolve(unknown)).isNull(),
                () -> assertThat(map.toString()).isEqualTo(
                        "AnchorMap[items=0, tree=SyntaxTree[unit=detached, root=FILE, length=0]]"));
    }

    @Test
    @DisplayName("a root item encloses every descendant item")
    void rootCanBeAnItem() {
        final AnchorPolicy policy = AnchorPolicy.of(
                KindSet.of(AnchorFixtures.FILE, AnchorFixtures.SECTION, AnchorFixtures.ENTRY), node -> {
                    final SyntaxToken token = node.token(AnchorFixtures.IDENT);
                    return token == null ? null : token.text();
                });
        final AnchorMap map = AnchorMap.build(AnchorFixtures.config(), policy);
        final AnchorId rootId = map.ids().get(0);

        assertAll(
                () -> assertThat(rootId.toString()).isEqualTo("FILE"),
                () -> assertThat(rootId.parent()).isNull(),
                () -> assertThat(map.ids().subList(1, map.ids().size()))
                        .allSatisfy(id -> {
                            AnchorId outermost = id;
                            while (outermost.parent() != null) {
                                outermost = outermost.parent();
                            }
                            assertThat(outermost).isSameAs(rootId);
                        }));
    }

    @Test
    @DisplayName("repeated builds are deterministic across fresh cursors and shared green trees")
    void buildsAreDeterministic() {
        final SyntaxTree tree = AnchorFixtures.config();
        final SyntaxTree sharedGreen = SyntaxTree.detached(tree.green());
        final AnchorMap first = AnchorMap.build(tree, namedItems());
        final AnchorMap second = AnchorMap.build(tree, namedItems());
        final AnchorMap third = AnchorMap.build(sharedGreen, namedItems());

        assertAll(
                () -> assertThat(second.ids()).containsExactlyElementsOf(first.ids()),
                () -> assertThat(third.ids()).containsExactlyElementsOf(first.ids()),
                () -> assertThat(first.ids()).zipSatisfy(third.ids(), (left, right) -> {
                    assertThat(left.hashCode()).isEqualTo(right.hashCode());
                    assertThat(left.toString()).isEqualTo(right.toString());
                }));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("100000 nested items build and round-trip on a 256 KiB stack")
    void deepBuildRemainsIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(AnchorFixtures.LIST), node -> null);
                final AnchorMap map = AnchorMap.build(AnchorFixtures.deepItems(DEEP_DEPTH), policy);
                final AnchorId deepest = map.ids().get(DEEP_DEPTH - 1);
                final SyntaxNode resolved = map.resolve(deepest);

                assertAll(
                        () -> assertThat(map.ids()).hasSize(DEEP_DEPTH),
                        () -> assertThat(resolved).isNotNull(),
                        () -> assertThat(map.idOf(resolved)).isEqualTo(deepest));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "anchor-map-deep", STACK_SIZE);

        worker.start();
        worker.join();

        assertThat(failure.get()).isNull();
    }

    /**
     * Creates the standard policy for named section and entry items.
     *
     * @return a fresh policy using direct identifier children
     */
    @NotNull
    private static AnchorPolicy namedItems() {
        return AnchorPolicy.named(
                KindSet.of(AnchorFixtures.SECTION, AnchorFixtures.ENTRY), AnchorFixtures.IDENT);
    }
}

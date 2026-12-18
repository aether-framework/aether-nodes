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

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies item classification and naming policy factories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnchorPolicyTest {

    @Test
    @DisplayName("of marks only configured kinds and treats a foreign registry as no match")
    void ofMarksConfiguredKindsOnly() {
        final AnchorPolicy policy = AnchorPolicy.of(
                KindSet.of(AnchorFixtures.SECTION, AnchorFixtures.ENTRY), node -> node.kind().name());
        final SyntaxTree tree = AnchorFixtures.config();
        final SyntaxNode section = tree.root().child(AnchorFixtures.SECTION);
        final SyntaxNode entry = section.child(AnchorFixtures.ENTRY);
        final KindRegistry foreignRegistry = KindRegistry.create();
        final SyntaxKind foreignSection = foreignRegistry.register("foreign", "SECTION", KindSpec.node());
        final SyntaxNode foreign = SyntaxTree.detached(GreenNode.of(foreignSection, List.of())).root();

        assertAll(
                () -> assertThat(policy.isItem(tree.root())).isFalse(),
                () -> assertThat(policy.isItem(section)).isTrue(),
                () -> assertThat(policy.isItem(entry)).isTrue(),
                () -> assertThatCode(() -> policy.isItem(foreign)).doesNotThrowAnyException(),
                () -> assertThat(policy.isItem(foreign)).isFalse());
    }

    @Test
    @DisplayName("of passes the item to the naming function and preserves a null result")
    void ofPassesItemToFunction() {
        final AtomicReference<SyntaxNode> seen = new AtomicReference<>();
        final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(AnchorFixtures.ENTRY), node -> {
            seen.set(node);
            return null;
        });
        final SyntaxNode item = AnchorFixtures.config().root()
                .child(AnchorFixtures.SECTION).child(AnchorFixtures.ENTRY);

        final String result = policy.name(item);

        assertAll(
                () -> assertThat(result).isNull(),
                () -> assertThat(seen).hasValue(item));
    }

    @Test
    @DisplayName("of preserves an exception thrown by the naming function")
    void ofPropagatesFunctionException() {
        final IllegalStateException failure = new IllegalStateException("name failed");
        final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(AnchorFixtures.ENTRY), node -> {
            throw failure;
        });
        final SyntaxNode item = AnchorFixtures.config().root()
                .child(AnchorFixtures.SECTION).child(AnchorFixtures.ENTRY);

        assertThatIllegalStateException()
                .isThrownBy(() -> policy.name(item))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("named reads the first matching direct token and returns null when none exists")
    void namedReadsFirstDirectToken() {
        final GreenNode direct = GreenNode.of(AnchorFixtures.SECTION, List.of(
                GreenToken.of(AnchorFixtures.IDENT, "main"),
                GreenToken.of(AnchorFixtures.IDENT, "ignored")));
        final GreenNode nested = GreenNode.of(AnchorFixtures.SECTION, List.of(direct));
        final GreenNode unnamed = GreenNode.of(AnchorFixtures.SECTION, List.of());
        final SyntaxNode root = SyntaxTree.detached(GreenNode.of(
                AnchorFixtures.FILE, List.of(direct, nested, unnamed))).root();
        final AnchorPolicy policy = AnchorPolicy.named(
                KindSet.of(AnchorFixtures.SECTION), AnchorFixtures.IDENT);

        assertAll(
                () -> assertThat(policy.name(root.children(AnchorFixtures.SECTION).get(0))).isEqualTo("main"),
                () -> assertThat(policy.name(root.children(AnchorFixtures.SECTION).get(1))).isNull(),
                () -> assertThat(policy.name(root.children(AnchorFixtures.SECTION).get(2))).isNull());
    }

    @Test
    @DisplayName("factories reject each null argument by parameter name")
    void factoriesRejectNullArguments() {
        final KindSet itemKinds = KindSet.of(AnchorFixtures.ENTRY);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorPolicy.of(null, node -> "name"))
                        .withMessage("itemKinds"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorPolicy.of(itemKinds, null))
                        .withMessage("names"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorPolicy.named(null, AnchorFixtures.IDENT))
                        .withMessage("itemKinds"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AnchorPolicy.named(itemKinds, null))
                        .withMessage("nameToken"));
    }

    @Test
    @DisplayName("factory policies reject null callback nodes by parameter name")
    void factoryPoliciesRejectNullNodes() {
        final KindSet itemKinds = KindSet.of(AnchorFixtures.ENTRY);
        final AnchorPolicy function = AnchorPolicy.of(itemKinds, node -> "name");
        final AnchorPolicy named = AnchorPolicy.named(itemKinds, AnchorFixtures.IDENT);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> function.isItem(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> function.name(null))
                        .withMessage("item"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> named.isItem(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> named.name(null))
                        .withMessage("item"));
    }

    @Test
    @DisplayName("a caller-written policy implementation builds an anchor map")
    @SuppressWarnings("NotJavadoc")
    void callerImplementationBuildsMap() {
        final AnchorPolicy policy = new AnchorPolicy() {
            /**
             * Marks entries as items.
             *
             * @param node the visited node
             * @return whether the node is an entry
             */
            @Override
            public boolean isItem(@NotNull final SyntaxNode node) {
                return node.kind().equals(AnchorFixtures.ENTRY);
            }

            /**
             * Makes every selected entry positional.
             *
             * @param item the selected item
             * @return always {@code null}
             */
            @Nullable
            @Override
            public String name(@NotNull final SyntaxNode item) {
                return null;
            }
        };

        final AnchorMap map = AnchorMap.build(AnchorFixtures.config(), policy);

        assertThat(map.ids()).extracting(AnchorId::toString)
                .containsExactly("ENTRY", "ENTRY#1", "ENTRY#2");
    }
}

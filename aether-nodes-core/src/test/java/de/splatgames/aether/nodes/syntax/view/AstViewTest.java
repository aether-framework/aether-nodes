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

package de.splatgames.aether.nodes.syntax.view;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies grammar-shaped accessors over positioned syntax nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AstViewTest {

    /**
     * Guards the wide-node behaviour and allocation count.
     */
    private static final int WIDE_COUNT = 100_000;

    @Test
    @DisplayName("kind range and text expose the wrapped node's semantic values")
    void exposesSemanticNodeValues() {
        final SyntaxNode sectionNode = ViewFixtures.config().root().child(ViewFixtures.SECTION);
        final ViewFixtures.Header header = ViewFixtures.Header.TYPE.require(sectionNode.child(ViewFixtures.HEADER));

        assertAll(
                () -> assertThat(header.kind()).isEqualTo(ViewFixtures.HEADER),
                () -> assertThat(header.range()).isEqualTo(TextRange.of(0, 6)),
                () -> assertThat(header.text()).isEqualTo("server"),
                () -> assertThat(header.syntax().fullText()).isEqualTo("server "));
    }

    @Test
    @DisplayName("token-less nodes expose an empty semantic range at their complete start")
    void tokenlessNodeHasEmptySemanticValues() {
        final SyntaxNode node = ViewFixtures.tokenlessAtFive().root().child(ViewFixtures.LIST);
        final AstView view = () -> node;

        assertAll(
                () -> assertThat(view.range()).isEqualTo(TextRange.empty(5)),
                () -> assertThat(view.text()).isEmpty());
    }

    @Test
    @DisplayName("child returns the first accepted direct node and never searches recursively")
    void childSelectsOneDirectNode() {
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(ViewFixtures.config().root());
        final ViewFixtures.Section section = file.child(ViewFixtures.Section.TYPE);

        assertAll(
                () -> assertThat(section).isNotNull(),
                () -> assertThat(section.child(ViewFixtures.Entry.TYPE).tokenText(ViewFixtures.IDENT))
                        .isEqualTo("host"),
                () -> assertThat(file.child(ViewFixtures.Header.TYPE)).isNull(),
                () -> assertThat(new ViewFixtures.ConfFile(ViewFixtures.empty().root())
                        .child(ViewFixtures.Entry.TYPE)).isNull());
    }

    @Test
    @DisplayName("nthChild indexes only accepted direct nodes and wraps only the selected node")
    void nthChildIndexesAcceptedNodes() {
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(ViewFixtures.config().root());

        assertAll(
                () -> assertThat(file.nthChild(ViewFixtures.Item.TYPE, 0)).isEqualTo(
                        file.child(ViewFixtures.Item.TYPE)),
                () -> assertThat(file.nthChild(ViewFixtures.Item.TYPE, 1))
                        .isInstanceOf(ViewFixtures.Entry.class),
                () -> assertThat(file.nthChild(ViewFixtures.Item.TYPE, 2)).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> file.nthChild(ViewFixtures.Item.TYPE, -1))
                        .withMessageContaining("-1"));
    }

    @Test
    @DisplayName("children preserves document order and skips an unaccepted error node")
    void childrenPreservesOrderAndFiltersKinds() {
        final ViewFixtures.ConfFile normal = new ViewFixtures.ConfFile(ViewFixtures.config().root());
        final ViewFixtures.ConfFile malformed = new ViewFixtures.ConfFile(ViewFixtures.withErrorNode().root());

        assertAll(
                () -> assertThat(normal.children(ViewFixtures.Item.TYPE))
                        .extracting(view -> view.kind().name())
                        .containsExactly("SECTION", "ENTRY"),
                () -> assertThat(malformed.children(ViewFixtures.Item.TYPE))
                        .extracting(view -> view.kind().name())
                        .containsExactly("SECTION", "ENTRY"),
                () -> assertThat(malformed.children(ViewFixtures.ErrorView.TYPE))
                        .extracting(view -> view.kind().name())
                        .containsExactly("ERROR_NODE"));
    }

    @Test
    @DisplayName("children returns an empty unmodifiable list when nothing matches")
    void childrenReturnsEmptyUnmodifiableList() {
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(ViewFixtures.empty().root());
        final List<ViewFixtures.Entry> children = file.children(ViewFixtures.Entry.TYPE);

        assertAll(
                () -> assertThat(children).isEmpty(),
                () -> assertThatThrownBy(() -> children.add(
                        new ViewFixtures.Entry(ViewFixtures.config().root().child(ViewFixtures.ENTRY))))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("wide direct-child access remains iterative and nthChild allocates one view")
    void wideChildrenRemainIterativeAndSelective() {
        final AtomicInteger wraps = new AtomicInteger();
        final ViewType<ViewFixtures.Entry> counting = ViewType.of(ViewFixtures.ENTRY, node -> {
            wraps.incrementAndGet();
            return new ViewFixtures.Entry(node);
        });
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(ViewFixtures.wide(WIDE_COUNT).root());

        final List<ViewFixtures.Entry> all = file.children(counting);
        final int allWraps = wraps.get();
        wraps.set(0);
        final ViewFixtures.Entry last = file.nthChild(counting, WIDE_COUNT - 1);

        assertAll(
                () -> assertThat(all).hasSize(WIDE_COUNT),
                () -> assertThat(allWraps).isEqualTo(WIDE_COUNT),
                () -> assertThat(last).isNotNull(),
                () -> assertThat(wraps).hasValue(1));
    }

    @Test
    @DisplayName("direct child accessors reject a selected wrapper that returns null")
    void childAccessorsRejectNullWrapperResults() {
        final ViewType<ViewFixtures.Entry> broken = ViewType.of(ViewFixtures.ENTRY, _ -> null);
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(ViewFixtures.config().root());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> file.child(broken))
                        .withMessageContaining("returned null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> file.nthChild(broken, 0))
                        .withMessageContaining("returned null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> file.children(broken))
                        .withMessageContaining("returned null"));
    }

    @Test
    @DisplayName("token access distinguishes absence from a present zero-width token")
    void tokenAccessPreservesAbsenceAndEmptyText() {
        final SyntaxNode root = ViewFixtures.config().root();
        final ViewFixtures.Entry entry = ViewFixtures.Entry.TYPE.require(root.child(ViewFixtures.ENTRY));
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(root);
        final KindSet nameOrEquals = KindSet.of(ViewFixtures.IDENT, ViewFixtures.EQ);
        final SyntaxToken name = entry.token(nameOrEquals);

        assertAll(
                () -> assertThat(name.kind()).isEqualTo(ViewFixtures.IDENT),
                () -> assertThat(entry.token(ViewFixtures.IDENT).text()).isEqualTo("debug"),
                () -> assertThat(entry.token(KindSet.of(ViewFixtures.OTHER_FILE))).isNull(),
                () -> assertThat(entry.tokenText(ViewFixtures.IDENT)).isEqualTo("debug"),
                () -> assertThat(entry.tokenText(ViewFixtures.EQ)).isNull(),
                () -> assertThat(file.tokenText(ViewFixtures.EOF)).isEmpty());
    }

    @Test
    @DisplayName("requireKind returns the same node and rejects a mismatched view record")
    void requireKindValidatesViewConstruction() {
        final SyntaxNode entry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);

        assertAll(
                () -> assertThat(AstView.requireKind(entry, ViewFixtures.ENTRY)).isSameAs(entry),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AstView.requireKind(entry, ViewFixtures.HEADER))
                        .withMessageContaining("test:HEADER")
                        .withMessageContaining("ENTRY@"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ViewFixtures.ConfFile(entry))
                        .withMessageContaining("test:FILE"));
    }

    @Test
    @DisplayName("view records retain red-node value equality including repeated zero-width nodes")
    void viewEqualityFollowsRedNodeEquality() {
        final SyntaxNode entry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);
        final ViewFixtures.Entry first = new ViewFixtures.Entry(entry);
        final ViewFixtures.Entry second = new ViewFixtures.Entry(entry);
        final SyntaxTree repeated = ViewFixtures.repeatedErrors();
        final ViewFixtures.ErrorView left = new ViewFixtures.ErrorView((SyntaxNode) repeated.root().element(0));
        final ViewFixtures.ErrorView right = new ViewFixtures.ErrorView((SyntaxNode) repeated.root().element(1));

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(left).isNotEqualTo(right),
                () -> assertThat(left.range()).isEqualTo(TextRange.empty(0)),
                () -> assertThat(right.range()).isEqualTo(TextRange.empty(0)));
    }

    @Test
    @DisplayName("every default accessor and requireKind reject null arguments")
    void rejectsNullArguments() {
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(ViewFixtures.config().root());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> file.child(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> file.nthChild(null, 0)),
                () -> assertThatNullPointerException().isThrownBy(() -> file.children(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> file.token((SyntaxKind) null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> file.token((KindSet) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> file.tokenText(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AstView.requireKind(null, ViewFixtures.FILE)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AstView.requireKind(file.syntax(), null)));
    }
}

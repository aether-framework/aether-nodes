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

import de.splatgames.aether.nodes.kind.KindRegistry;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies kind-safe leaf and union view descriptors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ViewTypeTest {

    @Test
    @DisplayName("a single-kind descriptor accepts and wraps only its node kind")
    void singleKindAcceptsAndWraps() {
        final SyntaxNode section = ViewFixtures.config().root().child(ViewFixtures.SECTION);
        final SyntaxNode entry = section.child(ViewFixtures.ENTRY);

        final ViewFixtures.Entry view = ViewFixtures.Entry.TYPE.cast(entry);

        assertAll(
                () -> assertThat(ViewFixtures.Entry.TYPE.accepts(ViewFixtures.ENTRY)).isTrue(),
                () -> assertThat(ViewFixtures.Entry.TYPE.accepts(ViewFixtures.SECTION)).isFalse(),
                () -> assertThat(view.syntax()).isEqualTo(entry),
                () -> assertThat(ViewFixtures.Entry.TYPE.cast(section)).isNull());
    }

    @Test
    @DisplayName("kind-set descriptors wrap every member and select them through child accessors")
    void kindSetWrapsEveryMember() {
        final ViewType<ViewFixtures.Item> type = ViewType.of(
                KindSet.of(ViewFixtures.SECTION, ViewFixtures.ENTRY),
                node -> node.kind().equals(ViewFixtures.SECTION)
                        ? new ViewFixtures.Section(node) : new ViewFixtures.Entry(node));
        final SyntaxNode root = ViewFixtures.config().root();
        final SyntaxNode section = root.child(ViewFixtures.SECTION);
        final SyntaxNode entry = root.child(ViewFixtures.ENTRY);
        final ViewFixtures.ConfFile file = new ViewFixtures.ConfFile(root);

        assertAll(
                () -> assertThat(type.accepts(ViewFixtures.SECTION)).isTrue(),
                () -> assertThat(type.accepts(ViewFixtures.ENTRY)).isTrue(),
                () -> assertThat(type.accepts(ViewFixtures.HEADER)).isFalse(),
                () -> assertThat(type.cast(section)).isEqualTo(new ViewFixtures.Section(section)),
                () -> assertThat(type.cast(entry)).isEqualTo(new ViewFixtures.Entry(entry)),
                () -> assertThat(file.child(type)).isEqualTo(new ViewFixtures.Section(section)),
                () -> assertThat(file.children(type)).containsExactly(
                        new ViewFixtures.Section(section), new ViewFixtures.Entry(entry)));
    }

    @Test
    @DisplayName("descriptor factories reject token kinds and empty accepted sets")
    void factoriesRejectImpossibleAcceptedKinds() {
        final KindSet mixed = KindSet.of(ViewFixtures.ENTRY, ViewFixtures.IDENT);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ViewType.of(ViewFixtures.IDENT, ViewFixtures.Entry::new))
                        .withMessageContaining("test:IDENT"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ViewType.of(
                                KindSet.empty(ViewFixtures.REGISTRY), ViewFixtures.Entry::new))
                        .withMessageContaining("at least one"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ViewType.of(mixed, ViewFixtures.Entry::new))
                        .withMessageContaining("test:IDENT"));
    }

    @Test
    @DisplayName("a colliding dense id from another registry never matches")
    void foreignRegistryIdCollisionDoesNotMatch() {
        final SyntaxNode foreign = ViewFixtures.foreignRoot();

        assertAll(
                () -> assertThat(ViewFixtures.OTHER_FILE.id()).isEqualTo(ViewFixtures.FILE.id()),
                () -> assertThat(ViewFixtures.ConfFile.TYPE.accepts(ViewFixtures.OTHER_FILE)).isFalse(),
                () -> assertThat(ViewFixtures.ConfFile.TYPE.cast(foreign)).isNull());
    }

    @Test
    @DisplayName("a union dispatches each accepted node to its leaf wrapper")
    void unionDispatchesToLeafWrappers() {
        final SyntaxNode root = ViewFixtures.config().root();
        final SyntaxNode section = root.child(ViewFixtures.SECTION);
        final SyntaxNode entry = root.child(ViewFixtures.ENTRY);
        final SyntaxNode header = section.child(ViewFixtures.HEADER);

        assertAll(
                () -> assertThat(ViewFixtures.Item.TYPE.accepts(ViewFixtures.SECTION)).isTrue(),
                () -> assertThat(ViewFixtures.Item.TYPE.accepts(ViewFixtures.ENTRY)).isTrue(),
                () -> assertThat(ViewFixtures.Item.TYPE.cast(section)).isInstanceOf(ViewFixtures.Section.class),
                () -> assertThat(ViewFixtures.Item.TYPE.cast(entry)).isInstanceOf(ViewFixtures.Entry.class),
                () -> assertThat(ViewFixtures.Item.TYPE.cast(header)).isNull());
    }

    @Test
    @DisplayName("a one-alternative union widens its leaf view type")
    void oneAlternativeUnionWidens() {
        final ViewType<ViewFixtures.Item> widened = ViewType.union(ViewFixtures.Entry.TYPE);
        final SyntaxNode entry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);

        assertThat(widened.cast(entry)).isInstanceOf(ViewFixtures.Entry.class);
    }

    @Test
    @DisplayName("nested unions flatten all leaves and preserve leaf wrapper types")
    void nestedUnionFlattensLeaves() {
        final ViewType<AstView> pair = ViewType.union(ViewFixtures.Section.TYPE, ViewFixtures.Entry.TYPE);
        final ViewType<AstView> nested = ViewType.union(pair, ViewFixtures.Header.TYPE);
        final SyntaxNode root = ViewFixtures.config().root();
        final SyntaxNode section = root.child(ViewFixtures.SECTION);
        final SyntaxNode entry = root.child(ViewFixtures.ENTRY);
        final SyntaxNode header = section.child(ViewFixtures.HEADER);

        assertAll(
                () -> assertThat(nested.cast(section)).isInstanceOf(ViewFixtures.Section.class),
                () -> assertThat(nested.cast(entry)).isInstanceOf(ViewFixtures.Entry.class),
                () -> assertThat(nested.cast(header)).isInstanceOf(ViewFixtures.Header.class));
    }

    @Test
    @DisplayName("unions reject overlapping kinds including overlap through a nested union")
    void unionRejectsOverlappingKinds() {
        final ViewType<ViewFixtures.Entry> broad = ViewType.of(
                KindSet.of(ViewFixtures.ENTRY, ViewFixtures.SECTION), ViewFixtures.Entry::new);
        final ViewType<AstView> pair = ViewType.union(ViewFixtures.Section.TYPE, ViewFixtures.Entry.TYPE);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ViewType.union(ViewFixtures.Entry.TYPE, broad))
                        .withMessageContaining("test:ENTRY"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ViewType.union(pair, ViewFixtures.Entry.TYPE))
                        .withMessageContaining("test:ENTRY"));
    }

    @Test
    @DisplayName("a union rejects alternatives from different registries")
    void unionRejectsDifferentRegistries() {
        final ViewType<AstView> foreign = ViewType.of(ViewFixtures.OTHER_FILE, node -> () -> node);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ViewType.union(
                        ViewFixtures.Entry.TYPE, ViewFixtures.Section.TYPE, foreign))
                .withMessage("union alternative 2 accepts {FILE}, but alternative 0 accepts {ENTRY}; "
                        + "all union alternatives must use kinds from one registry");
    }

    @Test
    @DisplayName("a descriptor rejects a kind registered after its accepted-set snapshot")
    void rejectsKindRegisteredAfterDescriptorCreation() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind early = registry.register("test", "EARLY", KindSpec.node());
        final ViewType<AstView> type = ViewType.of(early, node -> () -> node);
        final SyntaxKind late = registry.register("test", "LATE", KindSpec.node());
        final SyntaxNode lateNode = SyntaxTree.detached(GreenNode.of(late, List.of())).root();

        assertAll(
                () -> assertThat(type.accepts(late)).isFalse(),
                () -> assertThat(type.cast(lateNode)).isNull());
    }

    @Test
    @DisplayName("a null union alternative names its index and initialization rule")
    void unionRejectsNullAlternativeWithActionableMessage() {
        assertThatNullPointerException()
                .isThrownBy(() -> ViewType.union(
                        ViewFixtures.Entry.TYPE, (ViewType<? extends ViewFixtures.Item>) null))
                .withMessageContaining("alternative 1")
                .withMessageContaining("class is initializing");
    }

    @Test
    @DisplayName("a leaf wrapper returning null fails rather than imitating a rejected kind")
    void leafCastRejectsNullWrapperResult() {
        final ViewType<ViewFixtures.Entry> broken = ViewType.of(ViewFixtures.ENTRY, _ -> null);
        final SyntaxNode entry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);

        assertThatNullPointerException()
                .isThrownBy(() -> broken.cast(entry))
                .withMessageContaining("returned null")
                .withMessageContaining("ENTRY@");
    }

    @Test
    @DisplayName("a union fails when its selected leaf wrapper returns null")
    void unionCastRejectsNullWrapperResult() {
        final ViewType<ViewFixtures.Item> broken = ViewType.of(ViewFixtures.ENTRY, _ -> null);
        final ViewType<ViewFixtures.Item> union = ViewType.union(ViewFixtures.Section.TYPE, broken);
        final SyntaxNode entry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);

        assertThatNullPointerException()
                .isThrownBy(() -> union.cast(entry))
                .withMessageContaining("returned null")
                .withMessageContaining("ENTRY@");
    }

    @Test
    @DisplayName("require returns accepted views and names rejected kinds and nodes")
    void requireHasValueAndFailFastForms() {
        final SyntaxNode section = ViewFixtures.config().root().child(ViewFixtures.SECTION);
        final SyntaxNode entry = section.child(ViewFixtures.ENTRY);

        assertAll(
                () -> assertThat(ViewFixtures.Entry.TYPE.require(entry).syntax()).isEqualTo(entry),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ViewFixtures.Section.TYPE.require(entry))
                        .withMessageContaining("SECTION")
                        .withMessageContaining("ENTRY@"));
    }

    @Test
    @DisplayName("the syntax-element overload wraps nodes and returns null for tokens")
    void syntaxElementOverloadDistinguishesNodesAndTokens() {
        final SyntaxNode entry = ViewFixtures.config().root().child(ViewFixtures.ENTRY);
        final SyntaxToken token = entry.token(ViewFixtures.IDENT);
        final SyntaxElement nodeElement = entry;
        final SyntaxElement tokenElement = token;

        assertAll(
                () -> assertThat(ViewFixtures.Entry.TYPE.cast(nodeElement).syntax()).isEqualTo(entry),
                () -> assertThat(ViewFixtures.Entry.TYPE.cast(tokenElement)).isNull());
    }

    @Test
    @DisplayName("every public descriptor operation rejects null arguments")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewType.of((SyntaxKind) null, ViewFixtures.Entry::new)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewType.of(
                                ViewFixtures.ENTRY, (Function<SyntaxNode, ViewFixtures.Entry>) null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewType.of((KindSet) null, ViewFixtures.Entry::new)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewType.of(
                                KindSet.of(ViewFixtures.ENTRY),
                                (Function<SyntaxNode, ViewFixtures.Entry>) null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewType.union((ViewType<ViewFixtures.Entry>) null)),
                () -> assertThatNullPointerException().isThrownBy(ViewTypeTest::unionWithNullRest),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewFixtures.Entry.TYPE.accepts(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewFixtures.Entry.TYPE.cast((SyntaxNode) null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewFixtures.Entry.TYPE.cast((SyntaxElement) null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ViewFixtures.Entry.TYPE.require(null)));
    }

    @Test
    @DisplayName("descriptors render bounded accepted kinds and retain identity equality")
    void renderingAndEqualityUseDocumentedSemantics() {
        final ViewType<ViewFixtures.Entry> first = ViewType.of(ViewFixtures.ENTRY, ViewFixtures.Entry::new);
        final ViewType<ViewFixtures.Entry> second = ViewType.of(ViewFixtures.ENTRY, ViewFixtures.Entry::new);

        assertAll(
                () -> assertThat(first.toString()).isEqualTo("ViewType{ENTRY}"),
                () -> assertThat(ViewFixtures.Item.TYPE.toString()).isEqualTo("ViewType{SECTION, ENTRY}"),
                () -> assertThat(first).isNotEqualTo(second));
    }

    /**
     * Calls the varargs factory with a null array to exercise its array-level contract.
     */
    @SuppressWarnings("unchecked")
    private static void unionWithNullRest() {
        ViewType.union(
                ViewFixtures.Entry.TYPE,
                (ViewType<? extends ViewFixtures.Item>[]) null);
    }
}

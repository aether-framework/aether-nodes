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

package de.splatgames.aether.nodes.syntax.edit;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaDisplay;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies rebuilding, produced-element ranges and old-to-new element mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxEditTest {

    @Test
    @DisplayName("finish preserves the old tree and applies only the requested new-tree unit")
    void preservesOldTreeAndControlsNewUnit() {
        final SyntaxTree detached = EditFixtures.config();
        final SyntaxEdit detachedEdit = SyntaxEditor.on(detached).finish();
        final SyntaxTree attached = EditFixtures.attached();
        final SourceId newUnit = SourceId.of(7);
        final SyntaxEdit attachedEdit = SyntaxEditor.on(attached).finish(newUnit);

        assertAll(
                () -> assertThat(detachedEdit.oldTree()).isSameAs(detached),
                () -> assertThat(detachedEdit.newTree().unit()).isNull(),
                () -> assertThat(attachedEdit.oldTree()).isSameAs(attached),
                () -> assertThat(attachedEdit.oldTree().unit()).isEqualTo(SourceId.of(0)),
                () -> assertThat(attachedEdit.newTree().unit()).isEqualTo(newUnit));
    }

    @Test
    @DisplayName("an empty editor creates a distinct tree over the same green root")
    void emptyEditorSharesGreenRootAndMapsEveryElement() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEdit edit = SyntaxEditor.on(tree).finish();
        final SyntaxElement oldEntry = tree.root().element(0);
        final SyntaxElement newEntry = edit.map(oldEntry);

        assertAll(
                () -> assertThat(edit.newTree()).isNotSameAs(tree),
                () -> assertThat(edit.newTree().green()).isSameAs(tree.green()),
                () -> assertThat(edit.newTree().text()).isEqualTo("a = 1 # c\nb = 2\n"),
                () -> assertThat(edit.textEdits()).isEmpty(),
                () -> assertThat(newEntry).isNotNull(),
                () -> assertThat(newEntry).isNotEqualTo(oldEntry));
    }

    @Test
    @DisplayName("a token replacement keeps selected trivia and rebuilds the complete ancestor spine")
    void replacesTokenAndPreservesTrivia() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement integer = firstInteger(tree);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(integer, ((GreenToken) integer.green()).withTokenText("42"));
        final SyntaxEdit edit = editor.finish();

        final String expectedDump = """
                FILE@0..17
                  ENTRY@0..11
                    IDENT@0..1 "a"
                    EQ@2..3 "="
                    VALUE@4..11
                      INT@4..6 "42"
                  ENTRY@11..17
                    IDENT@11..12 "b"
                    EQ@13..14 "="
                    VALUE@15..17
                      INT@15..16 "2"
                  EOF@17..17 ""
                """;
        assertAll(
                () -> assertThat(edit.newTree().text()).isEqualTo("a = 42 # c\nb = 2\n"),
                () -> assertThat(SyntaxDump.indented(edit.newTree().root(), TriviaDisplay.HIDDEN))
                        .isEqualTo(expectedDump));
    }

    @Test
    @DisplayName("a batch deletes one entry and inserts another against original coordinates")
    void appliesDeleteAndInsertionInOneBatch() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement first = tree.root().element(0);
        final SyntaxElement second = tree.root().element(1);
        final GreenNode replacement = GreenNode.of(EditFixtures.ENTRY, List.of(
                GreenToken.of(EditFixtures.IDENT, "x\n")));
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.delete(first);
        editor.insertBefore(second, List.of(replacement));

        assertThat(editor.finish().newTree().text()).isEqualTo("x\nb = 2\n");
    }

    @Test
    @DisplayName("root replacement maps no old element and its annotation resolves to the new root")
    void rootReplacementInvalidatesAllMappings() {
        final SyntaxTree tree = EditFixtures.attached();
        final GreenNode replacement = GreenNode.of(EditFixtures.FILE, List.of(
                GreenToken.of(EditFixtures.IDENT, "new")));
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final EditAnnotation annotation = editor.replace(tree.root(), replacement);
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.newTree().green()).isSameAs(replacement),
                () -> assertThat(edit.map(tree.root())).isNull(),
                () -> assertThat(edit.map(tree.root().element(0))).isNull(),
                () -> assertThat(edit.elements(annotation)).containsExactly(edit.newTree().root()));
    }

    @Test
    @DisplayName("mapping translates untouched siblings and ancestors but drops a replaced subtree")
    void mapsUnchangedPositionsAndDropsReplacementSubtree() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxNode firstEntry = (SyntaxNode) tree.root().element(0);
        final SyntaxElement firstInteger = firstInteger(tree);
        final SyntaxElement secondEntry = tree.root().element(1);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(firstEntry, GreenToken.of(EditFixtures.IDENT, "x"));
        final SyntaxEdit edit = editor.finish();

        final SyntaxElement mappedSecond = edit.map(secondEntry);
        assertAll(
                () -> assertThat(edit.map(tree.root())).isEqualTo(edit.newTree().root()),
                () -> assertThat(mappedSecond).isNotNull(),
                () -> assertThat(mappedSecond.kind()).isSameAs(EditFixtures.ENTRY),
                () -> assertThat(mappedSecond.fullRange()).isEqualTo(TextRange.of(1, 7)),
                () -> assertThat(edit.map(firstEntry)).isNull(),
                () -> assertThat(edit.map(firstInteger)).isNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> edit.map(edit.newTree().root()))
                        .withMessageContaining("belongs to another tree"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> edit.map(EditFixtures.config().root()))
                        .withMessageContaining("belongs to another tree"));
    }

    @Test
    @DisplayName("mapping translates child indices shifted by insertions and deletions")
    void mapsAcrossChildIndexShifts() {
        final SyntaxTree insertionTree = EditFixtures.attached();
        final SyntaxElement insertionSibling = insertionTree.root().element(1);
        final SyntaxEditor insertionEditor = SyntaxEditor.on(insertionTree);
        insertionEditor.insertChildren(
                insertionTree.root(), 0, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit insertionEdit = insertionEditor.finish();

        final SyntaxTree deletionTree = EditFixtures.attached();
        final SyntaxElement deletionSibling = deletionTree.root().element(1);
        final SyntaxEditor deletionEditor = SyntaxEditor.on(deletionTree);
        deletionEditor.delete(deletionTree.root().element(0));
        final SyntaxEdit deletionEdit = deletionEditor.finish();

        assertAll(
                () -> assertThat(insertionEdit.map(insertionSibling))
                        .isEqualTo(insertionEdit.newTree().root().element(2)),
                () -> assertThat(deletionEdit.map(deletionSibling))
                        .isEqualTo(deletionEdit.newTree().root().element(0)));
    }

    @Test
    @DisplayName("annotations resolve replacement, insertion, and empty operation ranges in document order")
    void resolvesProducedElements() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement first = tree.root().element(0);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final EditAnnotation replacement = editor.replace(first, List.of(
                GreenToken.of(EditFixtures.IDENT, "x"),
                GreenToken.of(EditFixtures.IDENT, "y")));
        final EditAnnotation insertion = editor.insertChildren(tree.root(), 2, List.of(
                GreenToken.of(EditFixtures.IDENT, "m"),
                GreenToken.of(EditFixtures.IDENT, "n")));
        final EditAnnotation empty = editor.insertChildren(tree.root(), 3, List.of());
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.elements(replacement)).extracting(SyntaxElement::text)
                        .containsExactly("x", "y"),
                () -> assertThat(edit.elements(insertion)).extracting(SyntaxElement::text)
                        .containsExactly("m", "n"),
                () -> assertThat(edit.elements(empty)).isEmpty(),
                () -> assertThat(edit.elements(replacement)).isNotSameAs(edit.elements(replacement)));
    }

    @Test
    @DisplayName("mapping and produced-element queries reject null and expose unmodifiable lists")
    void queryContractsRejectNullAndProtectLists() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final EditAnnotation annotation = editor.insertChildren(
                tree.root(), 0, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> edit.map(null))
                        .withMessage("oldElement"),
                () -> assertThatNullPointerException().isThrownBy(() -> edit.elements(null))
                        .withMessage("annotation"),
                () -> assertThatThrownBy(() -> edit.elements(annotation).clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> edit.textEdits().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a token may be replaced by a node without structural validation")
    void tokenMayBeReplacedByNode() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement token = firstInteger(tree);
        final GreenNode replacement = GreenNode.of(
                EditFixtures.LIST, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(token, replacement);

        assertThat(editor.finish().newTree().text()).isEqualTo("a = xb = 2\n");
    }

    @Test
    @DisplayName("an annotation from another editor is rejected rather than treated as empty")
    void rejectsForeignAnnotation() {
        final SyntaxTree firstTree = EditFixtures.attached();
        final SyntaxEditor firstEditor = SyntaxEditor.on(firstTree);
        final EditAnnotation firstAnnotation = firstEditor.insertChildren(firstTree.root(), 0, List.of());
        final SyntaxEdit firstEdit = firstEditor.finish();
        final SyntaxTree secondTree = EditFixtures.attached();
        final SyntaxEditor secondEditor = SyntaxEditor.on(secondTree);
        final EditAnnotation secondAnnotation = secondEditor.insertChildren(secondTree.root(), 0, List.of());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> firstEdit.elements(secondAnnotation))
                .withMessageContaining("annotation EditAnnotation[#0 insert at gap 0 of FILE@0..16] "
                        + "belongs to another edit");
        assertThat(firstEdit.elements(firstAnnotation)).isEmpty();
    }

    @Test
    @DisplayName("deleting every child keeps an edited parent as a zero-width node")
    void deletingEveryChildKeepsParent() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxNode value = firstInteger(tree).parent();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.delete(value.element(0));
        final SyntaxEdit edit = editor.finish();
        final SyntaxNode mappedValue = (SyntaxNode) edit.map(value);

        assertAll(
                () -> assertThat(mappedValue).isNotNull(),
                () -> assertThat(mappedValue.elementCount()).isZero(),
                () -> assertThat(mappedValue.fullRange()).isEqualTo(TextRange.empty(4)));
    }

    @Test
    @DisplayName("deleting every root child leaves a legal zero-width root")
    void deletingEveryRootChildLeavesEmptyRoot() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        for (final SyntaxElement child : tree.root().elements()) {
            editor.delete(child);
        }
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.newTree().text()).isEmpty(),
                () -> assertThat(edit.newTree().root().elementCount()).isZero(),
                () -> assertThat(edit.newTree().root().fullRange()).isEqualTo(TextRange.empty(0)));
    }

    @Test
    @DisplayName("toString reports literal operation and text lengths without tree text")
    void toStringIsBoundedAndDeterministic() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(firstInteger(tree), ((GreenToken) firstInteger(tree).green()).withTokenText("42"));
        editor.insertChildren(tree.root(), 0, List.of());
        final SyntaxEdit edit = editor.finish();

        assertThat(edit).hasToString("SyntaxEdit[operations=2, oldLength=16, newLength=17]");
    }

    /**
     * Returns the first canonical integer token.
     *
     * @param tree canonical tree
     * @return first integer token
     */
    @NotNull
    private static SyntaxElement firstInteger(@NotNull final SyntaxTree tree) {
        return ((SyntaxNode) ((SyntaxNode) tree.root().element(0)).element(2)).element(0);
    }
}

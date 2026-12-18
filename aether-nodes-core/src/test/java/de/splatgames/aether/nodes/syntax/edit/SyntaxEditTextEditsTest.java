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

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies minimal source edit generation, ordering, merging and source-unit ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxEditTextEditsTest {

    @Test
    @DisplayName("text edits require only the old tree to have a source unit")
    void sourceUnitComesFromOldTree() {
        final SyntaxTree detached = EditFixtures.config();
        final SyntaxEdit newlyAttached = SyntaxEditor.on(detached).finish(SourceId.of(7));
        final SyntaxTree attached = EditFixtures.attached();
        final SyntaxEdit newlyDetached = SyntaxEditor.on(attached).finish();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(newlyAttached::textEdits)
                        .withMessage("text edits need a source unit; the edited tree is detached"),
                () -> assertThat(newlyDetached.newTree().unit()).isNull(),
                () -> assertThat(newlyDetached.textEdits()).isEmpty());
    }

    @Test
    @DisplayName("one replacement emits its original full span and exact green replacement text")
    void replacementProducesOneTextEdit() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement target = firstInteger(tree);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(target, GreenToken.of(EditFixtures.INT, "42"));
        final SyntaxEdit edit = editor.finish();

        assertThat(edit.textEdits()).containsExactly(
                TextEdit.replace(Span.of(SourceId.of(0), 4, 10), "42"));
        assertThat(EditFixtures.apply(tree.text(), edit.textEdits())).isEqualTo(edit.newTree().text());
    }

    @Test
    @DisplayName("deletion emits an empty replacement over the target full span")
    void deletionProducesOneTextEdit() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.delete(tree.root().element(0));
        final SyntaxEdit edit = editor.finish();

        assertThat(edit.textEdits()).containsExactly(
                TextEdit.delete(Span.of(SourceId.of(0), 0, 10)));
    }

    @Test
    @DisplayName("insertion emits one empty-span edit at the original child gap")
    void insertionProducesOneTextEdit() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 1, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish();

        assertThat(edit.textEdits()).containsExactly(
                TextEdit.insert(SourceId.of(0), 10, "x"));
    }

    @Test
    @DisplayName("an empty insertion remains annotated but emits no source edit")
    void emptyInsertionProducesNoTextEdit() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final EditAnnotation annotation = editor.insertChildren(tree.root(), 1, List.of());
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.textEdits()).isEmpty(),
                () -> assertThat(edit.elements(annotation)).isEmpty());
    }

    @Test
    @DisplayName("same-offset insertions in different parents follow document position rather than call order")
    void nestedSameOffsetInsertionsFollowPositionPaths() {
        final SyntaxTree tree = EditFixtures.twoParents();
        final SyntaxNode nested = (SyntaxNode) tree.root().element(0);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 1, List.of(GreenToken.of(EditFixtures.IDENT, "y")));
        editor.insertChildren(nested, 1, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.newTree().text()).isEqualTo("a xyb"),
                () -> assertThat(edit.textEdits()).containsExactly(
                        TextEdit.insert(SourceId.of(0), 2, "xy")),
                () -> assertThat(EditFixtures.apply(tree.text(), edit.textEdits()))
                        .isEqualTo(edit.newTree().text()));
    }

    @Test
    @DisplayName("two zero-width sibling replacements merge in child-index order")
    void zeroWidthSiblingReplacementsRemainDistinctAndOrdered() {
        final SyntaxTree tree = EditFixtures.zeroWidthSiblings();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(tree.root().element(1), GreenToken.of(EditFixtures.IDENT, "x"));
        editor.replace(tree.root().element(2), GreenToken.of(EditFixtures.IDENT, "y"));
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.newTree().text()).isEqualTo("abcdexyz"),
                () -> assertThat(edit.textEdits()).containsExactly(
                        TextEdit.insert(SourceId.of(0), 5, "xy")));
    }

    @Test
    @DisplayName("an insertion at a replacement start merges before replacement text")
    void insertionPrecedesReplacementAtSamePath() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement target = tree.root().element(0);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(target, GreenToken.of(EditFixtures.IDENT, "y"));
        editor.insertBefore(target, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish();

        assertThat(edit.textEdits()).containsExactly(
                TextEdit.replace(Span.of(SourceId.of(0), 0, 10), "xy"));
    }

    @Test
    @DisplayName("insertAfter and insertBefore sharing one gap merge in call order")
    void sameGapInsertionsKeepCallOrder() {
        final SyntaxTree tree = SyntaxTree.of(GreenNode.of(EditFixtures.FILE, List.of(
                GreenToken.of(EditFixtures.IDENT, "a"),
                GreenToken.of(EditFixtures.IDENT, "b"))), SourceId.of(0));
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertAfter(tree.root().element(0), List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        editor.insertBefore(tree.root().element(1), List.of(GreenToken.of(EditFixtures.IDENT, "y")));
        final SyntaxEdit edit = editor.finish();

        assertThat(edit.textEdits()).containsExactly(TextEdit.insert(SourceId.of(0), 1, "xy"));
    }

    @Test
    @DisplayName("deletion and insertion after the deleted element remain separate adjacent edits")
    void deleteAndInsertAfterUseDistinctOffsets() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxElement target = tree.root().element(0);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.delete(target);
        editor.insertAfter(target, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.textEdits()).containsExactly(
                        TextEdit.delete(Span.of(SourceId.of(0), 0, 10)),
                        TextEdit.insert(SourceId.of(0), 10, "x")),
                () -> assertThat(EditFixtures.apply(tree.text(), edit.textEdits()))
                        .isEqualTo(edit.newTree().text()));
    }

    @Test
    @DisplayName("a ten-operation batch stays sorted, non-overlapping, deterministic, and text equivalent")
    void largeBatchPreservesTextEditInvariants() {
        final List<GreenElement> children = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            children.add(GreenToken.of(EditFixtures.IDENT, Integer.toString(index)));
        }
        final SyntaxTree firstTree = SyntaxTree.of(GreenNode.of(EditFixtures.FILE, children), SourceId.of(3));
        final SyntaxTree secondTree = SyntaxTree.of(firstTree.green(), SourceId.of(3));
        final SyntaxEdit first = tenOperations(firstTree);
        final SyntaxEdit second = tenOperations(secondTree);

        int previousEnd = 0;
        for (final TextEdit textEdit : first.textEdits()) {
            assertThat(textEdit.span().start()).isGreaterThanOrEqualTo(previousEnd);
            previousEnd = textEdit.span().end();
        }
        assertAll(
                () -> assertThat(EditFixtures.apply(firstTree.text(), first.textEdits()))
                        .isEqualTo(first.newTree().text()),
                () -> assertThat(second.newTree().text()).isEqualTo(first.newTree().text()),
                () -> assertThat(second.textEdits()).isEqualTo(first.textEdits()),
                () -> assertThat(first.textEdits()).allSatisfy(
                        edit -> assertThat(edit.span().unit()).isEqualTo(SourceId.of(3))));
    }

    @Test
    @DisplayName("text edit spans retain the old unit when the new tree uses another unit")
    void spansAlwaysUseOldTreeUnit() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 0, List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish(SourceId.of(9));

        assertAll(
                () -> assertThat(edit.newTree().unit()).isEqualTo(SourceId.of(9)),
                () -> assertThat(edit.textEdits()).allSatisfy(
                        textEdit -> assertThat(textEdit.span().unit()).isEqualTo(SourceId.of(0))));
    }

    /**
     * Records five replacements and five insertions against one ten-token root.
     *
     * @param tree ten-token attached tree
     * @return finished deterministic batch
     */
    @NotNull
    private static SyntaxEdit tenOperations(@NotNull final SyntaxTree tree) {
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        for (int index = 0; index < 10; index++) {
            final SyntaxElement child = tree.root().element(index);
            if (index % 2 == 0) {
                editor.replace(child, GreenToken.of(EditFixtures.IDENT, "r"));
            } else {
                editor.insertBefore(child, List.of(GreenToken.of(EditFixtures.IDENT, "i")));
            }
        }
        return editor.finish();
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

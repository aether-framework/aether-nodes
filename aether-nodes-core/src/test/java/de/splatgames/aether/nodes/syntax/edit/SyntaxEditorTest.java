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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceId;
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
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies recording, validation, conflict and lifecycle contracts of the syntax editor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxEditorTest {

    @Test
    @DisplayName("on rejects null and creates an empty editor without traversing the tree")
    void onRejectsNullAndStartsEmpty() {
        assertThatNullPointerException()
                .isThrownBy(() -> SyntaxEditor.on(null))
                .withMessage("tree");

        final SyntaxEditor editor = SyntaxEditor.on(EditFixtures.config());
        assertAll(
                () -> assertThat(editor.isEmpty()).isTrue(),
                () -> assertThat(editor).hasToString("SyntaxEditor[operations=0]"));
    }

    @Test
    @DisplayName("all reference parameters and list elements reject null with their parameter names")
    void operationsRejectNulls() {
        final SyntaxTree tree = EditFixtures.config();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final SyntaxElement target = tree.root().element(0);
        final List<GreenElement> replacementWithNull = new ArrayList<>();
        replacementWithNull.add(GreenToken.of(EditFixtures.IDENT, "x"));
        replacementWithNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> editor.replace(null, target.green()))
                        .withMessage("target"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.replace(target, (GreenElement) null))
                        .withMessage("replacement"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> editor.replace(target, (List<GreenElement>) null))
                        .withMessage("replacement"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> editor.replace(target, replacementWithNull))
                        .withMessage("replacement[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.delete(null))
                        .withMessage("target"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.insertBefore(null, List.of()))
                        .withMessage("anchor"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.insertBefore(target, null))
                        .withMessage("elements"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> editor.insertBefore(target, replacementWithNull))
                        .withMessage("elements[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.insertAfter(null, List.of()))
                        .withMessage("anchor"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.insertAfter(target, null))
                        .withMessage("elements"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> editor.insertAfter(target, replacementWithNull))
                        .withMessage("elements[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.insertChildren(null, 0, List.of()))
                        .withMessage("parent"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> editor.insertChildren(tree.root(), 0, null))
                        .withMessage("elements"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> editor.insertChildren(tree.root(), 0, replacementWithNull))
                        .withMessage("elements[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> editor.finish((Cancellation) null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> editor.finish((SourceId) null, null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("elements from a distinct tree over the same green root are foreign")
    void rejectsForeignElementsByTreeIdentity() {
        final SyntaxTree first = EditFixtures.config();
        final SyntaxTree second = SyntaxTree.detached(first.green());
        final SyntaxEditor editor = SyntaxEditor.on(first);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> editor.replace(
                                second.root().element(0), GreenToken.of(EditFixtures.IDENT, "x")))
                        .withMessageContaining("target ENTRY@0..10 belongs to another tree"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> editor.insertBefore(second.root().element(0), List.of()))
                        .withMessageContaining("anchor ENTRY@0..10 belongs to another tree"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> editor.insertChildren(second.root(), 0, List.of()))
                        .withMessageContaining("parent FILE@0..16 belongs to another tree"));
    }

    @Test
    @DisplayName("root operations enforce one node and reject deletion or sibling insertion")
    void enforcesRootRules() {
        final SyntaxTree tree = EditFixtures.config();
        final SyntaxNode root = tree.root();
        final GreenToken token = GreenToken.of(EditFixtures.IDENT, "x");
        final GreenNode node = GreenNode.of(EditFixtures.FILE, List.of(token));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SyntaxEditor.on(tree).delete(root))
                        .withMessage("cannot delete the root node FILE@0..16; a tree always has a root"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SyntaxEditor.on(tree).insertBefore(root, List.of(token)))
                        .withMessage("cannot insert before the root node FILE@0..16; the root has no siblings"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SyntaxEditor.on(tree).insertAfter(root, List.of(token)))
                        .withMessage("cannot insert after the root node FILE@0..16; the root has no siblings"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SyntaxEditor.on(tree).replace(root, token))
                        .withMessage("cannot replace the root node FILE@0..16 with token kind IDENT; "
                                + "a tree root must be a node"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SyntaxEditor.on(tree).replace(root, List.of()))
                        .withMessage("cannot replace the root node FILE@0..16 with 0 elements; "
                                + "a tree has exactly one root"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SyntaxEditor.on(tree).replace(root, List.of(node, node)))
                        .withMessage("cannot replace the root node FILE@0..16 with 2 elements; "
                                + "a tree has exactly one root"),
                () -> assertThat(SyntaxEditor.on(tree).replace(root, List.of(node))).isNotNull());
    }

    @Test
    @DisplayName("root replacement conflicts with every other edit in either recording order")
    void rootReplacementConflictsWithEveryOtherEdit() {
        final GreenNode replacementRoot = GreenNode.of(
                EditFixtures.FILE, List.of(GreenToken.of(EditFixtures.IDENT, "replacement")));
        final GreenToken replacementToken = GreenToken.of(EditFixtures.IDENT, "x");

        assertAll(
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.replace(tree.root().element(0), replacementToken)),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.delete(tree.root().element(0))),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.insertBefore(tree.root().element(0), List.of())),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.insertAfter(tree.root().element(0), List.of())),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.insertChildren(tree.root(), 0, List.of())),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.insertChildren((SyntaxNode) tree.root().element(0), 0, List.of())),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot)),
                        (editor, tree) -> editor.replace(tree.root(), List.of(replacementRoot))));
    }

    @Test
    @DisplayName("insertChildren accepts both endpoint gaps and rejects indices outside the inclusive range")
    void validatesChildGap() {
        final SyntaxTree tree = EditFixtures.config();
        final SyntaxNode root = tree.root();
        final GreenToken inserted = GreenToken.of(EditFixtures.IDENT, "x");
        final SyntaxEditor editor = SyntaxEditor.on(tree);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> editor.insertChildren(root, -1, List.of(inserted)))
                        .withMessageContaining("child index -1 is outside 0..3"),
                () -> assertThat(editor.insertChildren(root, 0, List.of(inserted))).isNotNull(),
                () -> assertThat(editor.insertChildren(root, 3, List.of(inserted))).isNotNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> editor.insertChildren(root, 4, List.of(inserted)))
                        .withMessageContaining("child index 4 is outside 0..3"));
    }

    @Test
    @DisplayName("replacement conflicts are symmetric for equal, ancestor, descendant, and insertion anchors")
    void detectsConflictMatrixInBothOrders() {
        final GreenToken replacement = GreenToken.of(EditFixtures.IDENT, "x");
        assertAll(
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement)),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.delete(tree.root().element(0))),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.replace(firstInteger(tree), replacement)),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.delete(firstInteger(tree))),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.insertChildren((SyntaxNode) tree.root().element(0), 0, List.of())),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.insertBefore(firstInteger(tree), List.of())),
                () -> assertConflicts(
                        (editor, tree) -> editor.replace(tree.root().element(0), replacement),
                        (editor, tree) -> editor.insertChildren(firstInteger(tree).parent(), 0, List.of())));
    }

    @Test
    @DisplayName("sibling replacements and insertions next to replaced elements remain compatible")
    void allowsNonConflictingCombinations() {
        final SyntaxTree siblings = SyntaxTree.of(GreenNode.of(EditFixtures.FILE, List.of(
                GreenToken.of(EditFixtures.IDENT, "a"),
                GreenToken.of(EditFixtures.IDENT, "b"))), SourceId.of(0));
        final SyntaxEditor replaceSiblings = SyntaxEditor.on(siblings);
        replaceSiblings.replace(siblings.root().element(0), GreenToken.of(EditFixtures.IDENT, "x"));
        replaceSiblings.replace(siblings.root().element(1), GreenToken.of(EditFixtures.IDENT, "y"));

        final SyntaxTree deleteAndAfterTree = EditFixtures.config();
        final SyntaxElement firstEntry = deleteAndAfterTree.root().element(0);
        final SyntaxEditor deleteAndAfter = SyntaxEditor.on(deleteAndAfterTree);
        deleteAndAfter.delete(firstEntry);
        deleteAndAfter.insertAfter(firstEntry, List.of(GreenToken.of(EditFixtures.IDENT, "x")));

        final SyntaxTree replaceAndBeforeTree = EditFixtures.config();
        final SyntaxElement secondEntry = replaceAndBeforeTree.root().element(1);
        final SyntaxEditor replaceAndBefore = SyntaxEditor.on(replaceAndBeforeTree);
        replaceAndBefore.replace(secondEntry, GreenToken.of(EditFixtures.IDENT, "y"));
        replaceAndBefore.insertBefore(secondEntry, List.of(GreenToken.of(EditFixtures.IDENT, "x")));

        final SyntaxTree sameGapTree = siblings.withUnit(SourceId.of(0));
        final SyntaxEditor sameGap = SyntaxEditor.on(sameGapTree);
        sameGap.insertAfter(sameGapTree.root().element(0), List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        sameGap.insertBefore(sameGapTree.root().element(1), List.of(GreenToken.of(EditFixtures.IDENT, "y")));

        final SyntaxTree siblingDeleteTree = EditFixtures.config();
        final SyntaxEditor siblingDelete = SyntaxEditor.on(siblingDeleteTree);
        siblingDelete.delete(siblingDeleteTree.root().element(1));
        siblingDelete.insertChildren((SyntaxNode) siblingDeleteTree.root().element(0), 0,
                List.of(GreenToken.of(EditFixtures.IDENT, "x")));

        assertAll(
                () -> assertThat(replaceSiblings.finish().newTree().text()).isEqualTo("xy"),
                () -> assertThat(deleteAndAfter.finish().newTree().text()).isEqualTo("xb = 2\n"),
                () -> assertThat(replaceAndBefore.finish().newTree().text()).isEqualTo("a = 1 # c\nxy"),
                () -> assertThat(sameGap.finish().newTree().text()).isEqualTo("axyb"),
                () -> assertThat(siblingDelete.finish().newTree().text()).isEqualTo("xa = 1 # c\n"));
    }

    @Test
    @DisplayName("recording defensively copies element lists before callers mutate them")
    void defensivelyCopiesElementLists() {
        final SyntaxTree tree = EditFixtures.attached();
        final List<GreenElement> elements = new ArrayList<>();
        elements.add(GreenToken.of(EditFixtures.IDENT, "x"));
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 0, elements);
        elements.clear();
        elements.add(GreenToken.of(EditFixtures.IDENT, "y"));

        assertThat(editor.finish().newTree().text()).startsWith("x");
    }

    @Test
    @DisplayName("insertion after a root EOF is accepted without structural validation")
    void acceptsInsertionAfterRootEndOfFile() {
        final SyntaxTree tree = EditFixtures.attached();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(
                tree.root(), tree.root().elementCount(), List.of(GreenToken.of(EditFixtures.IDENT, "x")));
        final SyntaxEdit edit = editor.finish();

        assertAll(
                () -> assertThat(edit.newTree().text()).isEqualTo("a = 1 # c\nb = 2\nx"),
                () -> assertThat(edit.newTree().root().element(2).kind()).isSameAs(EditFixtures.EOF),
                () -> assertThat(edit.newTree().root().element(3).kind()).isSameAs(EditFixtures.IDENT));
    }

    @Test
    @DisplayName("an empty insertion counts as an operation")
    void emptyInsertionMakesEditorNonEmpty() {
        final SyntaxTree tree = EditFixtures.config();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertChildren(tree.root(), 0, List.of());
        assertThat(editor.isEmpty()).isFalse();
    }

    @Test
    @DisplayName("every operation and query except toString rejects use after finish")
    void rejectsUseAfterFinish() {
        final SyntaxTree tree = EditFixtures.config();
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final SyntaxElement target = tree.root().element(0);
        editor.insertBefore(target, List.of());
        assertThat(editor.finish()).isNotNull();

        assertAll(
                () -> assertFinished(() -> editor.replace(target, target.green())),
                () -> assertFinished(() -> editor.replace(target, List.of(target.green()))),
                () -> assertFinished(() -> editor.delete(target)),
                () -> assertFinished(() -> editor.insertBefore(target, List.of())),
                () -> assertFinished(() -> editor.insertAfter(target, List.of())),
                () -> assertFinished(() -> editor.insertChildren(tree.root(), 0, List.of())),
                () -> assertFinished(editor::isEmpty),
                () -> assertFinished(editor::finish),
                () -> assertThat(editor).hasToString("SyntaxEditor[operations=1, finished]"));
    }

    /**
     * Returns the first integer token of the canonical tree.
     *
     * @param tree canonical tree
     * @return first integer token
     */
    @NotNull
    private static SyntaxElement firstInteger(@NotNull final SyntaxTree tree) {
        return ((SyntaxNode) ((SyntaxNode) tree.root().element(0)).element(2)).element(0);
    }

    /**
     * Asserts that two operations conflict in either recording order.
     *
     * @param first first operation
     * @param second second operation
     */
    private static void assertConflicts(@NotNull final BiConsumer<SyntaxEditor, SyntaxTree> first,
            @NotNull final BiConsumer<SyntaxEditor, SyntaxTree> second) {
        final SyntaxTree forwardTree = EditFixtures.config();
        final SyntaxEditor forward = SyntaxEditor.on(forwardTree);
        first.accept(forward, forwardTree);
        assertThatThrownBy(() -> second.accept(forward, forwardTree))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("conflicting edit:")
                .hasMessageContaining("conflicts with");

        final SyntaxTree reverseTree = EditFixtures.config();
        final SyntaxEditor reverse = SyntaxEditor.on(reverseTree);
        second.accept(reverse, reverseTree);
        assertThatThrownBy(() -> first.accept(reverse, reverseTree))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("conflicting edit:")
                .hasMessageContaining("conflicts with");
    }

    /**
     * Asserts the uniform finished-editor exception.
     *
     * @param action operation attempted after finishing
     */
    private static void assertFinished(@NotNull final org.junit.jupiter.api.function.Executable action) {
        assertThatThrownBy(action::execute)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("editor already finished; create a new SyntaxEditor with SyntaxEditor.on(tree)");
    }
}

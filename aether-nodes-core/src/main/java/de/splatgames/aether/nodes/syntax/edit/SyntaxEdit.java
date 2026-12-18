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
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.edit.internal.EditPlan;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents the immutable result, mappings and source replacements of one syntax-tree batch edit.
 *
 * <h2>Element model</h2>
 * {@link #map(SyntaxElement)} translates an original element unless it or one of its ancestors was replaced or
 * deleted. {@link #elements(EditAnnotation)} returns the new elements produced by one annotated operation. Returned red
 * cursors are fresh transient values: corresponding results compare equal but need not be identical across calls.
 *
 * <h2>Text edits</h2>
 * Text edits are positions in the original tree's unit and transform its exact full text into the rebuilt tree's exact
 * text. They are eagerly computed during finishing, sorted by start and non-overlapping. A detached original tree has
 * no source unit and therefore cannot provide text edits; whether the rebuilt tree is attached is irrelevant.
 *
 * <h2>Thread safety</h2>
 * A result is immutable and thread-safe. Its two trees and all returned lists are immutable values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxEditor
 * @see EditAnnotation
 */
public final class SyntaxEdit {

    /**
     * Successfully finished plan containing all immutable result data.
     */
    @NotNull
    private final EditPlan plan;

    /**
     * Creates a result over one successfully finished plan.
     *
     * @param plan the finished plan
     * @throws NullPointerException if {@code plan} is {@code null}
     * @throws IllegalStateException if {@code plan} has not finished
     */
    SyntaxEdit(@NotNull final EditPlan plan) {
        this.plan = Objects.requireNonNull(plan, "plan");
        if (!this.plan.isFinished()) {
            throw new IllegalStateException("edit plan is not finished");
        }
    }

    /**
     * Returns the original tree identity retained by the editor.
     *
     * @return the unchanged original tree
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree oldTree() {
        return this.plan.oldTree();
    }

    /**
     * Returns the rebuilt tree carrying the unit requested at finishing.
     *
     * <p>Even an empty batch returns a distinct {@code SyntaxTree} instance, while sharing the original green root by
     * identity. The no-argument finish overload makes this tree detached.
     *
     * @return the rebuilt tree
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree newTree() {
        return this.plan.newTree();
    }

    /**
     * Maps one original cursor into the rebuilt tree.
     *
     * <p>An untouched element maps at its translated child path and an ancestor of an edit maps to the rebuilt node.
     * The result is {@code null} when the element or any ancestor was replaced or deleted. Replacing the root therefore
     * makes every original element unmappable.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=editMapAcrossEdit :
     * final GreenNode green = GreenNode.of(
     *         FILE,
     *         List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
     * final SyntaxTree tree = SyntaxTree.detached(green);
     * final SyntaxElement replaced = tree.root().element(0);
     * final SyntaxElement untouched = tree.root().element(1);
     * final SyntaxEditor editor = SyntaxEditor.on(tree);
     * editor.replace(replaced, GreenToken.of(IDENT, "long"));
     * final SyntaxEdit edit = editor.finish();
     * final List<Object> result = List.of(
     *         edit.map(replaced) == null,
     *         edit.map(untouched).fullRange());
     * // [true, TextRange[start=4, end=5]]
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * @param oldElement an element of {@link #oldTree()}
     * @return its rebuilt counterpart, or {@code null} when replaced or deleted
     * @throws NullPointerException if {@code oldElement} is {@code null}
     * @throws IllegalArgumentException if {@code oldElement} belongs to another tree, including {@link #newTree()}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxElement map(@NotNull final SyntaxElement oldElement) {
        return this.plan.mapElement(Objects.requireNonNull(oldElement, "oldElement"));
    }

    /**
     * Returns the new-tree elements produced by one annotated operation.
     *
     * <p>Elements follow document order. An empty insertion or replacement produces an empty list. A root replacement
     * produces the new root. Repeated calls return value-equal cursors but need not return identical cursor objects.
     *
     * @param annotation a replacement or insertion annotation from the editor that produced this result
     * @return an immutable document-order list of produced elements
     * @throws NullPointerException if {@code annotation} is {@code null}
     * @throws IllegalArgumentException if {@code annotation} belongs to another edit
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SyntaxElement> elements(@NotNull final EditAnnotation annotation) {
        Objects.requireNonNull(annotation, "annotation");
        if (annotation.plan() != this.plan) {
            throw new IllegalArgumentException("annotation " + annotation + " belongs to another edit");
        }
        return this.plan.elementsOf(annotation.operationIndex());
    }

    /**
     * Returns minimal source replacements equivalent to the rebuilt tree.
     *
     * <p>The list is sorted by original UTF-16 start offset and has no overlapping spans. Insertions sharing a tree gap
     * retain call order; equal-offset operations in different parents follow document position. Equal-start operations
     * are merged with inserted text before replacement text. Empty insertions and empty deletions of zero-width
     * elements are omitted. Applying the list from last to first to the original text yields
     * {@code newTree().text()}.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=editTextEdits :
     * final SourceId unit = SourceId.of(0);
     * final GreenNode green = GreenNode.of(
     *         FILE,
     *         List.of(GreenToken.of(IDENT, "old")));
     * final SyntaxTree tree = SyntaxTree.of(green, unit);
     * final SyntaxEditor editor = SyntaxEditor.on(tree);
     * editor.replace(tree.root().element(0), GreenToken.of(IDENT, "new"));
     * final SyntaxEdit edit = editor.finish();
     * String result = tree.text();
     * for (int index = edit.textEdits().size() - 1; index >= 0; index--) {
     *     final TextEdit textEdit = edit.textEdits().get(index);
     *     result = result.substring(0, textEdit.span().start())
     *             + textEdit.replacement()
     *             + result.substring(textEdit.span().end());
     * }
     * // "new"
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * @return immutable start-sorted, non-overlapping source replacements
     * @throws IllegalStateException if {@link #oldTree()} is detached
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextEdit> textEdits() {
        return this.plan.textEdits();
    }

    /**
     * Returns operation count and old/new text lengths without materializing tree text.
     *
     * @return a bounded one-line description
     */
    @NotNull
    @Override
    public String toString() {
        return "SyntaxEdit[operations=" + this.plan.operationCount()
                + ", oldLength=" + this.oldTree().textLength()
                + ", newLength=" + this.newTree().textLength() + "]";
    }
}

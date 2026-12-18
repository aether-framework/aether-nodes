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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.edit.internal.EditPlan;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Records a conflict-checked batch of persistent edits against one original syntax tree.
 *
 * <h2>Usage</h2>
 * Every target and anchor refers to the tree passed to {@link #on(SyntaxTree)}. Recorded operations never observe one
 * another's output. {@link #finish()} rebuilds all affected parent paths once, shares unaffected green subtrees and
 * returns a detached tree. An overload accepting a {@link SourceId} may attach a unit known to describe the result.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=editReplaceToken :
 * final GreenNode green = GreenNode.of(
 *         FILE,
 *         List.of(GreenToken.of(
 *                 IDENT,
 *                 "old",
 *                 List.of(),
 *                 List.of(new GreenTrivia(WHITESPACE, " ")))));
 * final SyntaxToken oldName = SyntaxTree.detached(green).root().token(IDENT);
 * final SyntaxEditor editor = SyntaxEditor.on(oldName.tree());
 * editor.replace(oldName, oldName.green().withTokenText("new"));
 * final String result = editor.finish().newTree().text();
 * // "new "
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Conflicts</h2>
 * Replacing or deleting an element conflicts with another replacement or deletion of the same element and with every
 * operation inside that element. The rule is symmetric in recording order and conflicts are rejected immediately.
 * Insertions at the same parent gap are allowed and preserve call order. Insertion next to a replaced sibling is also
 * allowed; insertion into a replaced node is not.
 *
 * <p>Replacement lists may be empty and may contain any mix of green nodes and tokens. Only the root is constrained:
 * it may be replaced by exactly one {@link GreenNode}, cannot be deleted and has no sibling insertion positions.
 * Trivia is not a positioned {@code SyntaxElement}; callers replace its carrying token after using
 * {@link de.splatgames.aether.nodes.syntax.green.GreenToken#withLeadingTrivia(List)} or
 * {@link de.splatgames.aether.nodes.syntax.green.GreenToken#withTrailingTrivia(List)}.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An editor is confined to one thread, is not thread-safe and may finish successfully once. After success every method
 * except {@link #toString()} throws {@link IllegalStateException}. A cancelled or otherwise failed finish attempt does
 * not consume the editor and may be retried. The resulting {@link SyntaxEdit} is immutable and thread-safe.
 *
 * <h2>Performance and limits</h2>
 * Recording costs work proportional to target depth and logarithmic in the operation count. Finishing is iterative and
 * checks cancellation after each 1,024 visited or appended path, red or green elements. Its work is proportional to
 * operation paths, affected parent arities and replacement text. Green construction rejects a child count or full text
 * length above {@link Integer#MAX_VALUE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxEdit
 * @see EditAnnotation
 * @see SyntaxElement#replaceWith(GreenElement)
 */
public final class SyntaxEditor {

    /**
     * Phase-changing plan retained by every annotation and the finished result.
     */
    @NotNull
    private final EditPlan plan;

    /**
     * Creates a recording facade over one fresh plan.
     *
     * @param tree the original tree
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    private SyntaxEditor(@NotNull final SyntaxTree tree) {
        this.plan = new EditPlan(Objects.requireNonNull(tree, "tree"));
    }

    /**
     * Starts an empty batch over one original tree without traversing it.
     *
     * @param tree the original tree whose elements operations may target
     * @return a new recording editor
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static SyntaxEditor on(@NotNull final SyntaxTree tree) {
        return new SyntaxEditor(Objects.requireNonNull(tree, "tree"));
    }

    /**
     * Replaces one original element with one green element.
     *
     * <p>A token replacement may carry changed trivia. A node may replace a token and a token may replace a non-root
     * node; no structural grammar validation is performed.
     *
     * @param target the original element to replace
     * @param replacement the single replacement element
     * @return an annotation addressing the replacement in the finished tree
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code target} belongs to another tree or the root replacement is a token
     * @throws IllegalStateException if the operation conflicts or the editor already finished
     */
    @NotNull
    public EditAnnotation replace(@NotNull final SyntaxElement target,
                                  @NotNull final GreenElement replacement) {
        this.requireRecording();
        Objects.requireNonNull(replacement, "replacement");
        return this.replace(target, List.of(replacement));
    }

    /**
     * Replaces one original element with a document-order green sequence.
     *
     * <p>The sequence is defensively copied. An empty sequence deletes a non-root target. A root replacement requires
     * exactly one node. No grammar, end-of-file placement or reparsing check is performed.
     *
     * @param target the original element to replace
     * @param replacement replacement elements in document order, possibly empty away from the root
     * @return an annotation addressing the replacement sequence in the finished tree
     * @throws NullPointerException if an argument or replacement element is {@code null}; an element message names its
     *                              index
     * @throws IllegalArgumentException if {@code target} belongs to another tree or the root shape is invalid
     * @throws IllegalStateException if the operation conflicts or the editor already finished
     */
    @NotNull
    public EditAnnotation replace(@NotNull final SyntaxElement target,
                                  @NotNull final List<? extends GreenElement> replacement) {
        this.requireRecording();
        Objects.requireNonNull(target, "target");
        final List<GreenElement> copied = copyElements(replacement, "replacement");
        this.requireOwned(target, "target");
        if (target.parent() == null) {
            if (copied.size() != 1) {
                throw new IllegalArgumentException(
                        "cannot replace the root node " + summary(target) + " with " + copied.size()
                                + " elements; a tree has exactly one root");
            }
            if (!(copied.getFirst() instanceof GreenNode)) {
                throw new IllegalArgumentException(
                        "cannot replace the root node " + summary(target) + " with token kind "
                                + copied.getFirst().kind().name() + "; a tree root must be a node");
            }
        }
        final int index = this.plan.recordReplacement(target, copied, false);
        return new EditAnnotation(this.plan, index);
    }

    /**
     * Deletes one non-root original element.
     *
     * <p>Deleting every child leaves its parent as a zero-width node. No annotation is returned because a deletion
     * produces no element.
     *
     * @param target the original element to remove
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IllegalArgumentException if {@code target} belongs to another tree or is the root
     * @throws IllegalStateException if the operation conflicts or the editor already finished
     */
    public void delete(@NotNull final SyntaxElement target) {
        this.requireRecording();
        Objects.requireNonNull(target, "target");
        this.requireOwned(target, "target");
        if (target.parent() == null) {
            throw new IllegalArgumentException(
                    "cannot delete the root node " + summary(target) + "; a tree always has a root");
        }
        this.plan.recordReplacement(target, List.of(), true);
    }

    /**
     * Inserts a document-order sequence immediately before an original sibling.
     *
     * <p>Several insertions at the same gap retain call order. The input list is defensively copied. An empty list is a
     * recorded operation and its annotation resolves to an empty list.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=editBatchInsert :
     * final GreenNode green = GreenNode.of(
     *         FILE,
     *         List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
     * final SyntaxTree tree = SyntaxTree.detached(green);
     * final SyntaxElement first = tree.root().element(0);
     * final SyntaxElement second = tree.root().element(1);
     * final SyntaxEditor editor = SyntaxEditor.on(tree);
     * editor.insertBefore(second, List.of(GreenToken.of(IDENT, "x")));
     * editor.delete(first);
     * final String result = SyntaxDump.indented(editor.finish().newTree().root());
     * // FILE@0..2\n  IDENT@0..1 "x"\n  IDENT@1..2 "b"\n
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * @param anchor the original sibling before which elements are inserted
     * @param elements elements to insert in document order, possibly empty
     * @return an annotation addressing the inserted elements in the finished tree
     * @throws NullPointerException if an argument or inserted element is {@code null}; an element message names its
     *                              index
     * @throws IllegalArgumentException if {@code anchor} belongs to another tree or is the root
     * @throws IllegalStateException if insertion is inside a replaced element or the editor already finished
     */
    @NotNull
    public EditAnnotation insertBefore(@NotNull final SyntaxElement anchor,
                                       @NotNull final List<? extends GreenElement> elements) {
        this.requireRecording();
        Objects.requireNonNull(anchor, "anchor");
        final List<GreenElement> copied = copyElements(elements, "elements");
        this.requireOwned(anchor, "anchor");
        final SyntaxNode parent = anchor.parent();
        if (parent == null) {
            throw new IllegalArgumentException(
                    "cannot insert before the root node " + summary(anchor) + "; the root has no siblings");
        }
        final int index = this.plan.recordInsertion(parent, anchor.indexInParent(), copied);
        return new EditAnnotation(this.plan, index);
    }

    /**
     * Inserts a document-order sequence immediately after an original sibling.
     *
     * <p>Several insertions at the same gap retain call order. The input list is defensively copied. An empty list is a
     * recorded operation and its annotation resolves to an empty list.
     *
     * @param anchor the original sibling after which elements are inserted
     * @param elements elements to insert in document order, possibly empty
     * @return an annotation addressing the inserted elements in the finished tree
     * @throws NullPointerException if an argument or inserted element is {@code null}; an element message names its
     *                              index
     * @throws IllegalArgumentException if {@code anchor} belongs to another tree or is the root
     * @throws IllegalStateException if insertion is inside a replaced element or the editor already finished
     */
    @NotNull
    public EditAnnotation insertAfter(@NotNull final SyntaxElement anchor,
                                      @NotNull final List<? extends GreenElement> elements) {
        this.requireRecording();
        Objects.requireNonNull(anchor, "anchor");
        final List<GreenElement> copied = copyElements(elements, "elements");
        this.requireOwned(anchor, "anchor");
        final SyntaxNode parent = anchor.parent();
        if (parent == null) {
            throw new IllegalArgumentException(
                    "cannot insert after the root node " + summary(anchor) + "; the root has no siblings");
        }
        final int index = this.plan.recordInsertion(parent, anchor.indexInParent() + 1, copied);
        return new EditAnnotation(this.plan, index);
    }

    /**
     * Inserts a document-order sequence at one original parent's child gap.
     *
     * <p>Gap zero is before the first child and gap {@code parent.elementCount()} is after the last child. Inserting at
     * the root's final gap therefore places elements after an end-of-file token when one is present; callers that need
     * to preserve end-of-file-last structure insert before that token instead. No structure validation is performed.
     *
     * @param parent the original insertion parent
     * @param index child gap in {@code 0..parent.elementCount()}
     * @param elements elements to insert in document order, possibly empty
     * @return an annotation addressing the inserted elements in the finished tree
     * @throws NullPointerException if an argument or inserted element is {@code null}; an element message names its
     *                              index
     * @throws IllegalArgumentException if {@code parent} belongs to another tree or {@code index} is outside the
     *                                  inclusive gap range
     * @throws IllegalStateException if insertion is inside a replaced element or the editor already finished
     */
    @NotNull
    public EditAnnotation insertChildren(@NotNull final SyntaxNode parent,
                                         @Range(from = 0, to = Integer.MAX_VALUE) final int index,
                                         @NotNull final List<? extends GreenElement> elements) {
        this.requireRecording();
        Objects.requireNonNull(parent, "parent");
        final List<GreenElement> copied = copyElements(elements, "elements");
        this.requireOwned(parent, "parent");
        if (index < 0 || index > parent.elementCount()) {
            throw new IllegalArgumentException(
                    "child index " + index + " is outside 0.." + parent.elementCount() + " of " + summary(parent));
        }
        final int operationIndex = this.plan.recordInsertion(parent, index, copied);
        return new EditAnnotation(this.plan, operationIndex);
    }

    /**
     * Reports whether no operation has been recorded.
     *
     * @return {@code true} until the first operation, including an empty insertion, is recorded
     * @throws IllegalStateException if the editor already finished
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        this.requireRecording();
        return this.plan.isEmpty();
    }

    /**
     * Finishes the batch with a detached rebuilt tree and no cancellation.
     *
     * @return a new immutable edit result
     * @throws IllegalStateException if the editor already finished
     * @throws IllegalArgumentException if green child count or text length overflows
     */
    @NotNull
    @CheckReturnValue
    @Contract("-> new")
    public SyntaxEdit finish() {
        return this.finish(null, Cancellation.NONE);
    }

    /**
     * Finishes the batch with a detached rebuilt tree and cooperative cancellation.
     *
     * <p>A caller needing an explicit {@code null} source unit uses {@link #finish()} or
     * {@code finish((SourceId) null)} because {@code finish(null)} is ambiguous with the source-unit overload.
     * Cancellation leaves the editor recording so the same operations may be retried.
     *
     * @param cancellation the policy checked after each 1,024 visited or appended elements
     * @return a new immutable edit result
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws IllegalStateException if the editor already finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalArgumentException if green child count or text length overflows
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public SyntaxEdit finish(@NotNull final Cancellation cancellation) {
        return this.finish(null, cancellation);
    }

    /**
     * Finishes the batch with the requested rebuilt-tree source unit and no cancellation.
     *
     * <p>A caller requesting a detached tree uses {@link #finish()} or writes {@code finish((SourceId) null)} because
     * {@code finish(null)} is ambiguous with the cancellation overload.
     *
     * @param newUnit the source unit for the rebuilt tree, or {@code null} to detach it
     * @return a new immutable edit result
     * @throws IllegalStateException if the editor already finished
     * @throws IllegalArgumentException if green child count or text length overflows
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public SyntaxEdit finish(@Nullable final SourceId newUnit) {
        return this.finish(newUnit, Cancellation.NONE);
    }

    /**
     * Finishes the batch with the requested rebuilt-tree source unit and cooperative cancellation.
     *
     * <p>The source unit affects only {@link SyntaxEdit#newTree()}; text edits always use the original tree's unit.
     * Cancellation leaves the editor recording so the same operations may be retried.
     *
     * @param newUnit the source unit for the rebuilt tree, or {@code null} to detach it
     * @param cancellation the policy checked after each 1,024 visited or appended elements
     * @return a new immutable edit result
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws IllegalStateException if the editor already finished
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalArgumentException if green child count or text length overflows
     */
    @NotNull
    @CheckReturnValue
    @Contract("_, _ -> new")
    public SyntaxEdit finish(@Nullable final SourceId newUnit, @NotNull final Cancellation cancellation) {
        this.requireRecording();
        Objects.requireNonNull(cancellation, "cancellation");
        this.plan.apply(newUnit, cancellation);
        return new SyntaxEdit(this.plan);
    }

    /**
     * Returns operation count and lifecycle state without traversing tree text.
     *
     * @return a bounded one-line description
     */
    @NotNull
    @Override
    public String toString() {
        return "SyntaxEditor[operations=" + this.plan.operationCount()
                + (this.plan.isFinished() ? ", finished]" : "]");
    }

    /**
     * Copies a wildcard element list while giving a null element an indexed message.
     *
     * @param elements source list
     * @param name parameter name used in failures
     * @return immutable copied elements
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    private static List<GreenElement> copyElements(@NotNull final List<? extends GreenElement> elements,
                                                   @NotNull final String name) {
        Objects.requireNonNull(elements, name);
        final List<GreenElement> result = new ArrayList<>(elements.size());
        for (int index = 0; index < elements.size(); index++) {
            result.add(Objects.requireNonNull(elements.get(index), name + "[" + index + "]"));
        }
        return List.copyOf(result);
    }

    /**
     * Rejects a cursor from a different tree identity.
     *
     * @param element cursor to validate
     * @param role message role
     * @throws IllegalArgumentException if the cursor belongs to another tree
     */
    private void requireOwned(@NotNull final SyntaxElement element, @NotNull final String role) {
        if (element.tree() != this.plan.oldTree()) {
            throw new IllegalArgumentException(role + " " + summary(element) + " belongs to another tree");
        }
    }

    /**
     * Rejects every API operation except {@link #toString()} after successful completion.
     *
     * @throws IllegalStateException if the editor already finished
     */
    private void requireRecording() {
        if (this.plan.isFinished()) {
            throw new IllegalStateException(
                    "editor already finished; create a new SyntaxEditor with SyntaxEditor.on(tree)");
        }
    }

    /**
     * Formats one bounded complete-range element summary.
     *
     * @param element positioned element
     * @return kind and complete range
     */
    @NotNull
    private static String summary(@NotNull final SyntaxElement element) {
        final TextRange range = element.fullRange();
        return element.kind().name() + "@" + range.start() + ".." + range.end();
    }
}

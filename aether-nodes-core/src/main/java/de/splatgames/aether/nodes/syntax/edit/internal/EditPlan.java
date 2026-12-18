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

package de.splatgames.aether.nodes.syntax.edit.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Records and transactionally applies one batch of original-tree operations.
 *
 * <p>The recording phase is confined to one thread. {@link #apply(SourceId, Cancellation)} changes the plan to a
 * finished phase only after rebuilding, mapping and text-edit generation all succeed. Cancellation or green-tree
 * construction failure leaves every recorded operation available for a retry. Finished plans are immutable and may be
 * safely published through a final field.
 *
 * <p>Conflict indexes use complete root-relative paths. Application uses a prefix trie so a deeply nested edit retains
 * one path array per operation rather than one copied array per affected ancestor. Every traversal is iterative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EditPlan {

    /**
     * Number of visited or appended elements between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Lexicographic order for root-relative child-index paths.
     */
    @NotNull
    private static final Comparator<int[]> PATH_ORDER = EditPlan::comparePaths;

    /**
     * Original tree whose red identity validates every operation.
     */
    @NotNull
    private final SyntaxTree oldTree;

    /**
     * Call-order operations while recording, dropped after successful application.
     */
    @Nullable
    private List<EditOperation> recordingOperations;

    /**
     * Operations grouped by anchor path while recording.
     */
    @Nullable
    private NavigableMap<int[], List<EditOperation>> byAnchor;

    /**
     * Replacement and deletion operations keyed by target path while recording.
     */
    @Nullable
    private NavigableMap<int[], EditOperation> replacedOrDeleted;

    /**
     * Prefix trie providing linear-depth ancestor conflict checks while recording.
     */
    @Nullable
    private ConflictNode replacementPrefixes;

    /**
     * Immutable call-order operations after successful application.
     */
    @NotNull
    private List<EditOperation> finishedOperations;

    /**
     * Rebuilt tree after successful application.
     */
    @Nullable
    private SyntaxTree newTree;

    /**
     * Frozen prefix mapping from original paths to new child indices.
     */
    @Nullable
    private PathNode mappings;

    /**
     * Produced range starts indexed by operation.
     */
    @Nullable
    private int[] producedFrom;

    /**
     * Produced range ends indexed by operation.
     */
    @Nullable
    private int[] producedTo;

    /**
     * Eager text edits, or {@code null} when the original tree is detached.
     */
    @Nullable
    private List<TextEdit> textEdits;

    /**
     * Whether a successful application replaced the root itself.
     */
    private boolean rootReplaced;

    /**
     * Whether the phase transition completed successfully.
     */
    private boolean finished;

    /**
     * Creates an empty recording plan for one original tree.
     *
     * @param tree the tree whose elements may be targeted
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    public EditPlan(@NotNull final SyntaxTree tree) {
        this.oldTree = Objects.requireNonNull(tree, "tree");
        this.recordingOperations = new ArrayList<>();
        this.byAnchor = new TreeMap<>(PATH_ORDER);
        this.replacedOrDeleted = new TreeMap<>(PATH_ORDER);
        this.replacementPrefixes = new ConflictNode();
        this.finishedOperations = List.of();
    }

    /**
     * Reports whether no operation has been recorded.
     *
     * @return {@code true} when the operation count is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.operationCount() == 0;
    }

    /**
     * Reports whether application completed successfully.
     *
     * @return {@code true} after the single successful phase transition
     */
    @Contract(pure = true)
    public boolean isFinished() {
        return this.finished;
    }

    /**
     * Returns the number of operations in original call order.
     *
     * @return the non-negative operation count
     */
    @Contract(pure = true)
    public int operationCount() {
        final List<EditOperation> recording = this.recordingOperations;
        return recording == null ? this.finishedOperations.size() : recording.size();
    }

    /**
     * Returns the original tree retained by the plan.
     *
     * @return the original tree identity
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree oldTree() {
        return this.oldTree;
    }

    /**
     * Records a prevalidated replacement or deletion and rejects a structural conflict.
     *
     * <p>The caller validates tree ownership, root shape and list contents. Conflict checks use only original-tree
     * paths and therefore do not observe any earlier operation's output.
     *
     * @param target the original target
     * @param replacement the immutable replacement sequence
     * @param deletion whether the operation is described as a deletion
     * @return the call-order operation index
     * @throws NullPointerException if {@code target}, {@code replacement} or an element is {@code null}
     * @throws IllegalStateException if the plan is finished or the operation conflicts with a recorded operation
     */
    public int recordReplacement(@NotNull final SyntaxElement target,
                                 @NotNull final List<GreenElement> replacement, final boolean deletion) {
        this.requireRecording();
        Objects.requireNonNull(target, "target");
        final List<GreenElement> copied = List.copyOf(Objects.requireNonNull(replacement, "replacement"));
        final int[] targetPath = path(target);
        final NavigableMap<int[], EditOperation> replacements =
                this.recordingReplacements();
        final NavigableMap<int[], List<EditOperation>> anchors = this.recordingAnchors();
        final String newDescription = (deletion ? "delete" : "replace") + " of " + summary(target);

        EditOperation conflict = replacements.get(targetPath);
        if (conflict == null) {
            conflict = this.recordingPrefixes().nearest(targetPath, false);
        }
        if (conflict == null) {
            final var descendant = anchors.higherEntry(targetPath);
            if (descendant != null && isStrictPrefix(targetPath, descendant.getKey())) {
                conflict = descendant.getValue().getFirst();
            }
        }
        if (conflict == null) {
            final List<EditOperation> sameAnchor = anchors.get(targetPath);
            conflict = firstInsertion(sameAnchor);
        }
        if (conflict != null) {
            throw conflict(newDescription, conflict);
        }

        final SyntaxNode parent = target.parent();
        final int[] parentPath = parent == null
                ? new int[0] : Arrays.copyOf(targetPath, targetPath.length - 1);
        final EditOperation.Kind kind = deletion ? EditOperation.Kind.DELETE : EditOperation.Kind.REPLACE;
        final int index = this.recordingList().size();
        final EditOperation operation = new EditOperation(
                index,
                kind,
                parentPath,
                target.indexInParent(),
                parent,
                copied,
                target.fullRange(),
                -1,
                summary(target));
        this.recordingList().add(operation);
        anchors.computeIfAbsent(targetPath, _ -> new ArrayList<>()).add(operation);
        replacements.put(targetPath, operation);
        this.recordingPrefixes().add(targetPath, operation);
        return index;
    }

    /**
     * Records a prevalidated insertion and rejects insertion into a replaced subtree.
     *
     * @param parent the original insertion parent
     * @param gap the child gap in {@code 0..parent.elementCount()}
     * @param elements the immutable insertion sequence
     * @return the call-order operation index
     * @throws NullPointerException if {@code parent}, {@code elements} or an element is {@code null}
     * @throws IllegalStateException if the plan is finished or the insertion parent is replaced or deleted
     */
    public int recordInsertion(@NotNull final SyntaxNode parent,
                               @Range(from = 0, to = Integer.MAX_VALUE) final int gap,
                               @NotNull final List<GreenElement> elements) {
        this.requireRecording();
        Objects.requireNonNull(parent, "parent");
        final List<GreenElement> copied = List.copyOf(Objects.requireNonNull(elements, "elements"));
        final int[] parentPath = path(parent);
        final EditOperation conflict = this.recordingPrefixes().nearest(parentPath, true);
        if (conflict != null) {
            throw conflict("insert at gap " + gap + " of " + summary(parent), conflict);
        }

        final int offset = gap < parent.elementCount()
                ? parent.element(gap).fullRange().start() : parent.fullRange().end();
        final int index = this.recordingList().size();
        final EditOperation operation = new EditOperation(
                index,
                EditOperation.Kind.INSERT,
                parentPath,
                gap,
                parent,
                copied,
                TextRange.empty(offset),
                offset,
                summary(parent));
        this.recordingList().add(operation);
        this.recordingAnchors().computeIfAbsent(parentPath, _ -> new ArrayList<>()).add(operation);
        return index;
    }

    /**
     * Applies all operations transactionally and freezes mapping and text-edit data.
     *
     * <p>Cancellation is checked after each 1,024 visited or appended path, red or green elements. A cancellation or
     * green child-count/text-length overflow leaves the plan recording and eligible for another attempt.
     *
     * @param newUnit the unit attached to the rebuilt tree, or {@code null} for a detached result
     * @param cancellation the cooperative cancellation policy
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws IllegalStateException if the plan was already applied successfully
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalArgumentException if green child count or text length overflows
     */
    public void apply(@Nullable final SourceId newUnit, @NotNull final Cancellation cancellation) {
        this.requireRecording();
        Objects.requireNonNull(cancellation, "cancellation");
        final List<EditOperation> operations = List.copyOf(this.recordingList());
        final int[] localFrom = new int[operations.size()];
        final int[] localTo = new int[operations.size()];
        final VisitCounter counter = new VisitCounter(cancellation);
        final PathNode rootMapping = new PathNode(null, -1);
        EditOperation rootOperation = null;

        for (final EditOperation operation : operations) {
            counter.visit();
            if (operation.parent() == null) {
                rootOperation = operation;
                localFrom[operation.index()] = 0;
                localTo[operation.index()] = operation.elements().size();
                continue;
            }
            PathNode pathNode = rootMapping;
            for (final int index : operation.parentPath()) {
                counter.visit();
                pathNode = pathNode.child(index);
            }
            SyntaxNode red = operation.parent();
            PathNode cursor = pathNode;
            while (cursor != null) {
                counter.visit();
                cursor.ensureEdit(red);
                cursor = cursor.parent();
                red = red.parent();
            }
            pathNode.edit().register(operation);
        }

        final List<PathNode> preorder = affectedPreorder(rootMapping, counter);
        for (int position = preorder.size() - 1; position >= 0; position--) {
            final PathNode pathNode = preorder.get(position);
            rebuild(pathNode, localFrom, localTo, counter);
        }

        final GreenNode newRoot;
        if (rootOperation != null) {
            newRoot = (GreenNode) rootOperation.elements().getFirst();
        } else if (rootMapping.hasEdit()) {
            newRoot = rootMapping.edit().rebuilt();
        } else {
            newRoot = this.oldTree.green();
        }
        final SyntaxTree localNewTree = SyntaxTree.of(newRoot, newUnit);
        final List<TextEdit> localTextEdits = this.oldTree.unit() == null
                ? null : buildTextEdits(operations, this.oldTree.unit(), counter);

        for (final PathNode pathNode : preorder) {
            pathNode.freeze();
        }
        this.finishedOperations = operations;
        this.newTree = localNewTree;
        this.mappings = rootMapping;
        this.producedFrom = localFrom;
        this.producedTo = localTo;
        this.textEdits = localTextEdits;
        this.rootReplaced = rootOperation != null;
        this.recordingOperations = null;
        this.byAnchor = null;
        this.replacedOrDeleted = null;
        this.replacementPrefixes = null;
        this.finished = true;
    }

    /**
     * Returns the rebuilt tree.
     *
     * @return the tree produced by successful application
     * @throws IllegalStateException if the plan has not finished
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxTree newTree() {
        this.requireFinished();
        return Objects.requireNonNull(this.newTree, "newTree");
    }

    /**
     * Maps an original-tree element to the rebuilt tree.
     *
     * @param oldElement the original cursor
     * @return the translated cursor, or {@code null} when it or an ancestor was replaced or deleted
     * @throws NullPointerException if {@code oldElement} is {@code null}
     * @throws IllegalArgumentException if {@code oldElement} belongs to another tree
     * @throws IllegalStateException if the plan has not finished
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxElement mapElement(@NotNull final SyntaxElement oldElement) {
        this.requireFinished();
        Objects.requireNonNull(oldElement, "oldElement");
        if (oldElement.tree() != this.oldTree) {
            throw new IllegalArgumentException("element " + summary(oldElement) + " belongs to another tree");
        }
        return this.resolveNew(path(oldElement));
    }

    /**
     * Returns the new-tree elements produced by one operation.
     *
     * @param operationIndex the call-order operation index
     * @return an immutable document-order list, possibly empty
     * @throws IndexOutOfBoundsException if {@code operationIndex} is outside the operation table
     * @throws IllegalStateException if the plan has not finished
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SyntaxElement> elementsOf(final int operationIndex) {
        this.requireFinished();
        final EditOperation operation = this.operation(operationIndex);
        if (operation.kind() == EditOperation.Kind.DELETE) {
            return List.of();
        }
        if (operation.parent() == null) {
            return List.of(this.newTree().root());
        }
        final SyntaxElement translated = this.resolveNew(operation.parentPath());
        if (!(translated instanceof SyntaxNode parent)) {
            throw new IllegalStateException("produced-element parent is absent from the rebuilt tree");
        }
        final int[] from = Objects.requireNonNull(this.producedFrom, "producedFrom");
        final int[] to = Objects.requireNonNull(this.producedTo, "producedTo");
        return List.copyOf(parent.elements().subList(from[operationIndex], to[operationIndex]));
    }

    /**
     * Returns minimal ordered text replacements equivalent to the batch.
     *
     * @return an immutable start-sorted, non-overlapping edit list
     * @throws IllegalStateException if the plan has not finished or the original tree is detached
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextEdit> textEdits() {
        this.requireFinished();
        if (this.textEdits == null) {
            throw new IllegalStateException("text edits need a source unit; the edited tree is detached");
        }
        return this.textEdits;
    }

    /**
     * Describes one operation deterministically in call-order coordinates.
     *
     * @param operationIndex the call-order operation index
     * @return a bounded description beginning with {@code #index}
     * @throws IndexOutOfBoundsException if {@code operationIndex} is outside the operation table
     */
    @NotNull
    @Contract(pure = true)
    public String describeOperation(final int operationIndex) {
        final EditOperation operation = this.operation(operationIndex);
        return "#" + operation.index() + " " + shortDescription(operation);
    }

    /**
     * Returns phase and operation count without traversing the tree.
     *
     * @return a bounded one-line description
     */
    @NotNull
    @Override
    public String toString() {
        return "EditPlan[operations=" + this.operationCount() + ", finished=" + this.finished + "]";
    }

    /**
     * Rebuilds one affected parent after every affected child has been rebuilt.
     *
     * @param pathNode the affected path node
     * @param producedFrom output range starts indexed by operation
     * @param producedTo output range ends indexed by operation
     * @param counter cancellation counter
     */
    private static void rebuild(@NotNull final PathNode pathNode, @NotNull final int[] producedFrom,
                                @NotNull final int[] producedTo, @NotNull final VisitCounter counter) {
        final ParentEdit edit = pathNode.edit();
        final SyntaxNode parent = edit.node();
        final int childCount = parent.elementCount();
        final List<GreenElement> children = new ArrayList<>(childCount);
        for (int gap = 0; gap <= childCount; gap++) {
            final ParentEdit.Slot slot = edit.slot(gap);
            if (slot != null) {
                for (final EditOperation insertion : slot.insertions()) {
                    final int from = children.size();
                    appendElements(children, insertion.elements(), counter);
                    producedFrom[insertion.index()] = from;
                    producedTo[insertion.index()] = children.size();
                }
            }
            if (gap == childCount) {
                continue;
            }
            counter.visit();
            final EditOperation replacement = slot == null ? null : slot.replacement();
            if (replacement != null) {
                final int from = children.size();
                appendElements(children, replacement.elements(), counter);
                producedFrom[replacement.index()] = from;
                producedTo[replacement.index()] = children.size();
                edit.oldToNew()[gap] = -1;
            } else {
                edit.oldToNew()[gap] = children.size();
                final PathNode affectedChild = pathNode.childIfPresent(gap);
                final GreenElement child = affectedChild != null && affectedChild.hasEdit()
                        ? affectedChild.edit().rebuilt() : parent.element(gap).green();
                children.add(child);
                counter.visit();
            }
        }
        edit.rebuilt(GreenNode.of(parent.kind(), children));
    }

    /**
     * Appends one operation's elements while counting every appended identity.
     *
     * @param destination the rebuilt child list
     * @param elements elements to append
     * @param counter cancellation counter
     */
    private static void appendElements(@NotNull final List<GreenElement> destination,
                                       @NotNull final List<GreenElement> elements,
                                       @NotNull final VisitCounter counter) {
        for (final GreenElement element : elements) {
            destination.add(element);
            counter.visit();
        }
    }

    /**
     * Collects affected nodes in a parent-before-descendant order whose reverse is a valid rebuild order.
     *
     * @param root mapping trie root
     * @param counter cancellation counter
     * @return affected nodes in deterministic preorder
     */
    @NotNull
    private static List<PathNode> affectedPreorder(@NotNull final PathNode root,
                                                   @NotNull final VisitCounter counter) {
        if (!root.hasEdit()) {
            return List.of();
        }
        final List<PathNode> result = new ArrayList<>();
        final Deque<PathNode> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final PathNode current = pending.pop();
            result.add(current);
            counter.visit();
            for (final PathNode child : current.childrenDescending()) {
                pending.push(child);
            }
        }
        return result;
    }

    /**
     * Creates text edits in position-path order and merges equal-start runs.
     *
     * @param operations immutable call-order operation table
     * @param unit original source unit
     * @param counter cancellation counter
     * @return immutable minimal text edits
     * @throws IllegalStateException if internal operation ordering produces overlapping ranges
     */
    @NotNull
    private static List<TextEdit> buildTextEdits(@NotNull final List<EditOperation> operations,
                                                 @NotNull final SourceId unit,
                                                 @NotNull final VisitCounter counter) {
        final List<EditOperation> ordered = new ArrayList<>(operations);
        ordered.sort(EditPlan::comparePositions);
        final List<RawEdit> raw = new ArrayList<>(ordered.size());
        for (final EditOperation operation : ordered) {
            counter.visit();
            final String replacement = concatenate(operation.elements(), counter);
            final int start;
            final int end;
            if (operation.kind() == EditOperation.Kind.INSERT) {
                start = operation.insertOffset();
                end = start;
            } else {
                start = operation.targetRange().start();
                end = operation.targetRange().end();
            }
            if (start != end || !replacement.isEmpty()) {
                raw.add(new RawEdit(start, end, replacement));
            }
        }

        final List<TextEdit> result = new ArrayList<>();
        int index = 0;
        int previousEnd = 0;
        while (index < raw.size()) {
            final RawEdit first = raw.get(index);
            final int start = first.start();
            int end = first.end();
            final StringBuilder replacement = new StringBuilder(first.replacement());
            index++;
            while (index < raw.size() && raw.get(index).start() == start) {
                final RawEdit next = raw.get(index);
                end = Math.max(end, next.end());
                replacement.append(next.replacement());
                index++;
            }
            if (!result.isEmpty() && start < previousEnd) {
                throw new IllegalStateException("edit plan produced overlapping text edits");
            }
            result.add(TextEdit.replace(Span.of(unit, TextRange.of(start, end)), replacement.toString()));
            previousEnd = end;
        }
        return List.copyOf(result);
    }

    /**
     * Concatenates green full text iteratively so cancellation covers deep replacement subtrees.
     *
     * @param elements document-order roots
     * @param counter cancellation counter
     * @return exact concatenated full text
     */
    @NotNull
    private static String concatenate(@NotNull final List<GreenElement> elements,
                                      @NotNull final VisitCounter counter) {
        final StringBuilder result = new StringBuilder();
        final Deque<GreenElement> pending = new ArrayDeque<>();
        for (int index = elements.size() - 1; index >= 0; index--) {
            pending.push(elements.get(index));
        }
        while (!pending.isEmpty()) {
            final GreenElement element = pending.pop();
            counter.visit();
            if (element instanceof GreenToken token) {
                token.writeText(result);
            } else {
                final GreenNode node = (GreenNode) element;
                for (int index = node.childCount() - 1; index >= 0; index--) {
                    pending.push(node.child(index));
                }
            }
        }
        return result.toString();
    }

    /**
     * Resolves an original path through frozen parent index maps.
     *
     * @param oldPath original root-relative child indices
     * @return the rebuilt cursor, or {@code null} when a translated edge was replaced
     * @throws IllegalStateException if a recorded original path unexpectedly descends through a token
     */
    @Nullable
    private SyntaxElement resolveNew(@NotNull final int[] oldPath) {
        if (this.rootReplaced) {
            return null;
        }
        SyntaxElement result = this.newTree().root();
        PathNode mapping = Objects.requireNonNull(this.mappings, "mappings");
        for (final int oldIndex : oldPath) {
            if (!(result instanceof SyntaxNode node)) {
                throw new IllegalStateException("old element path descends through a token");
            }
            final int[] oldToNew = mapping.mapping();
            final int newIndex = oldToNew == null ? oldIndex : oldToNew[oldIndex];
            if (newIndex < 0) {
                return null;
            }
            result = node.element(newIndex);
            final PathNode next = mapping.childIfPresent(oldIndex);
            mapping = next == null ? PathNode.EMPTY : next;
        }
        return result;
    }

    /**
     * Returns a call-order operation in either phase.
     *
     * @param index operation index
     * @return recorded operation
     * @throws IndexOutOfBoundsException if {@code index} is outside the operation table
     */
    @NotNull
    private EditOperation operation(final int index) {
        final List<EditOperation> recording = this.recordingOperations;
        return recording == null ? this.finishedOperations.get(index) : recording.get(index);
    }

    /**
     * Returns the mutable recording operation list after a phase check.
     *
     * @return mutable call-order list
     */
    @NotNull
    private List<EditOperation> recordingList() {
        return Objects.requireNonNull(this.recordingOperations, "recordingOperations");
    }

    /**
     * Returns the mutable anchor index after a phase check.
     *
     * @return anchor-path index
     */
    @NotNull
    private NavigableMap<int[], List<EditOperation>> recordingAnchors() {
        return Objects.requireNonNull(this.byAnchor, "byAnchor");
    }

    /**
     * Returns the mutable replacement index after a phase check.
     *
     * @return replacement-path index
     */
    @NotNull
    private NavigableMap<int[], EditOperation> recordingReplacements() {
        return Objects.requireNonNull(this.replacedOrDeleted, "replacedOrDeleted");
    }

    /**
     * Rejects recording and application after a successful transition.
     *
     * @throws IllegalStateException if the plan is finished
     */
    private void requireRecording() {
        if (this.finished) {
            throw new IllegalStateException("edit plan already finished");
        }
    }

    /**
     * Rejects result queries before successful application.
     *
     * @throws IllegalStateException if the plan is still recording
     */
    private void requireFinished() {
        if (!this.finished) {
            throw new IllegalStateException("edit plan is not finished");
        }
    }

    /**
     * Returns the mutable replacement prefix trie after a phase check.
     *
     * @return replacement prefix trie
     */
    @NotNull
    private ConflictNode recordingPrefixes() {
        return Objects.requireNonNull(this.replacementPrefixes, "replacementPrefixes");
    }

    /**
     * Returns the first insertion in one call-order anchor bucket.
     *
     * @param operations operations sharing the exact anchor path
     * @return the first insertion, or {@code null}
     */
    @Nullable
    private static EditOperation firstInsertion(@Nullable final List<EditOperation> operations) {
        if (operations == null) {
            return null;
        }
        for (final EditOperation operation : operations) {
            if (operation.kind() == EditOperation.Kind.INSERT) {
                return operation;
            }
        }
        return null;
    }

    /**
     * Creates a conflict exception naming the new and existing operations.
     *
     * @param newDescription new operation without an index
     * @param existing existing operation
     * @return the exception to throw
     */
    @NotNull
    private static IllegalStateException conflict(@NotNull final String newDescription,
                                                   @NotNull final EditOperation existing) {
        return new IllegalStateException(
                "conflicting edit: " + newDescription + " conflicts with " + shortDescription(existing));
    }

    /**
     * Describes an operation without its call-order index.
     *
     * @param operation operation to describe
     * @return bounded operation description
     */
    @NotNull
    private static String shortDescription(@NotNull final EditOperation operation) {
        return switch (operation.kind()) {
            case REPLACE -> "replace of " + operation.summary();
            case DELETE -> "delete of " + operation.summary();
            case INSERT -> "insert at gap " + operation.childIndex() + " of " + operation.summary();
        };
    }

    /**
     * Creates the bounded element summary used in messages and string forms.
     *
     * @param element positioned element
     * @return kind and complete range
     */
    @NotNull
    private static String summary(@NotNull final SyntaxElement element) {
        final TextRange range = element.fullRange();
        return element.kind().name() + "@" + range.start() + ".." + range.end();
    }

    /**
     * Computes a root-relative index path without recursion.
     *
     * @param element positioned element
     * @return a new path array owned by the caller
     */
    @NotNull
    private static int[] path(@NotNull final SyntaxElement element) {
        int depth = 0;
        SyntaxElement cursor = element;
        while (cursor.parent() != null) {
            depth++;
            cursor = cursor.parent();
        }
        final int[] result = new int[depth];
        cursor = element;
        for (int index = depth - 1; index >= 0; index--) {
            result[index] = cursor.indexInParent();
            cursor = cursor.parent();
        }
        return result;
    }

    /**
     * Compares two complete paths lexicographically.
     *
     * @param first first path
     * @param second second path
     * @return negative, zero or positive according to path order
     */
    private static int comparePaths(@NotNull final int[] first, @NotNull final int[] second) {
        final int common = Math.min(first.length, second.length);
        for (int index = 0; index < common; index++) {
            final int compared = Integer.compare(first[index], second[index]);
            if (compared != 0) {
                return compared;
            }
        }
        return Integer.compare(first.length, second.length);
    }

    /**
     * Reports whether the first path is a strict prefix of the second.
     *
     * @param prefix possible prefix
     * @param path possible extension
     * @return {@code true} when all prefix indices match and the path is longer
     */
    private static boolean isStrictPrefix(@NotNull final int[] prefix, @NotNull final int[] path) {
        if (prefix.length >= path.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (prefix[index] != path[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares operation position paths without allocating concatenated arrays.
     *
     * @param first first operation
     * @param second second operation
     * @return position-path order, then insertion-before-replacement order, then call order
     */
    private static int comparePositions(@NotNull final EditOperation first, @NotNull final EditOperation second) {
        final int firstLength = first.parent() == null ? 0 : first.parentPath().length + 1;
        final int secondLength = second.parent() == null ? 0 : second.parentPath().length + 1;
        final int common = Math.min(firstLength, secondLength);
        for (int index = 0; index < common; index++) {
            final int compared = Integer.compare(positionIndex(first, index), positionIndex(second, index));
            if (compared != 0) {
                return compared;
            }
        }
        final int lengthComparison = Integer.compare(firstLength, secondLength);
        if (lengthComparison != 0) {
            return lengthComparison;
        }
        final int kindComparison = Integer.compare(positionKind(first), positionKind(second));
        return kindComparison != 0 ? kindComparison : Integer.compare(first.index(), second.index());
    }

    /**
     * Reads one position-path index.
     *
     * @param operation operation whose path is read
     * @param index zero-based position-path index
     * @return original child index at the position
     */
    private static int positionIndex(@NotNull final EditOperation operation, final int index) {
        return index < operation.parentPath().length
                ? operation.parentPath()[index] : operation.childIndex();
    }

    /**
     * Assigns insertions before replacements at an equal position path.
     *
     * @param operation operation to classify
     * @return {@code 0} for insertion and {@code 1} otherwise
     */
    private static int positionKind(@NotNull final EditOperation operation) {
        return operation.kind() == EditOperation.Kind.INSERT ? 0 : 1;
    }

    /**
     * Holds one unmerged text replacement in original offsets.
     *
     * @param start inclusive old-text start
     * @param end exclusive old-text end
     * @param replacement exact replacement text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RawEdit(int start, int end, @NotNull String replacement) {
    }


    /**
     * Indexes replacement paths by prefix without allocating every queried prefix array.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ConflictNode {

        /**
         * Child paths keyed by one original child index.
         */
        @NotNull
        private final NavigableMap<Integer, ConflictNode> children = new TreeMap<>();

        /**
         * Replacement ending at this exact path, when present.
         */
        @Nullable
        private EditOperation replacement;

        /**
         * Creates an empty conflict-trie node.
         */
        private ConflictNode() {
        }

        /**
         * Adds one replacement at its complete target path.
         *
         * @param path complete target path
         * @param operation replacement or deletion operation
         */
        private void add(@NotNull final int[] path, @NotNull final EditOperation operation) {
            ConflictNode cursor = this;
            for (final int index : path) {
                ConflictNode child = cursor.children.get(index);
                if (child == null) {
                    child = new ConflictNode();
                    cursor.children.put(index, child);
                }
                cursor = child;
            }
            cursor.replacement = operation;
        }

        /**
         * Finds the nearest replacement at or above one path in linear path depth.
         *
         * @param path candidate path
         * @param includeSelf whether a replacement at the complete path is eligible
         * @return nearest eligible replacement, or {@code null}
         */
        @Nullable
        private EditOperation nearest(@NotNull final int[] path, final boolean includeSelf) {
            ConflictNode cursor = this;
            EditOperation result = path.length > 0 || includeSelf ? cursor.replacement : null;
            for (int depth = 0; depth < path.length; depth++) {
                cursor = cursor.children.get(path[depth]);
                if (cursor == null) {
                    break;
                }
                if (depth + 1 < path.length || includeSelf) {
                    if (cursor.replacement != null) {
                        result = cursor.replacement;
                    }
                }
            }
            return result;
        }
    }

    /**
     * Stores affected prefixes compactly and later carries frozen child-index translations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PathNode {

        /**
         * Sentinel used after mapping leaves the affected prefix trie.
         */
        @NotNull
        private static final PathNode EMPTY = new PathNode(null, -1);

        /**
         * Immediate prefix node, or {@code null} at the root.
         */
        @Nullable
        private final PathNode parent;

        /**
         * Original child index from the parent, or {@code -1} at the root.
         */
        private final int index;

        /**
         * Deterministically ordered affected child prefixes.
         */
        @NotNull
        private final NavigableMap<Integer, PathNode> children;

        /**
         * Application-local mutable parent state, dropped on freeze.
         */
        @Nullable
        private ParentEdit edit;

        /**
         * Frozen child-index translation, or {@code null} outside an affected path.
         */
        @Nullable
        private int[] mapping;

        /**
         * Creates one trie node.
         *
         * @param parent immediate prefix, or {@code null} for a root or sentinel
         * @param index child index from the prefix, or {@code -1}
         */
        private PathNode(@Nullable final PathNode parent, final int index) {
            this.parent = parent;
            this.index = index;
            this.children = new TreeMap<>();
        }

        /**
         * Returns or creates one affected child prefix.
         *
         * @param childIndex original child index
         * @return existing or new trie child
         */
        @NotNull
        private PathNode child(final int childIndex) {
            PathNode result = this.children.get(childIndex);
            if (result == null) {
                result = new PathNode(this, childIndex);
                this.children.put(childIndex, result);
            }
            return result;
        }

        /**
         * Returns one existing affected child prefix.
         *
         * @param childIndex original child index
         * @return trie child, or {@code null} outside affected paths
         */
        @Nullable
        @Contract(pure = true)
        private PathNode childIfPresent(final int childIndex) {
            return this.children.get(childIndex);
        }

        /**
         * Returns the immediate prefix node.
         *
         * @return parent prefix, or {@code null} at the root
         */
        @Nullable
        @Contract(pure = true)
        private PathNode parent() {
            return this.parent;
        }

        /**
         * Installs mutable state once for an affected original node.
         *
         * @param node positioned original node at this prefix
         */
        private void ensureEdit(@NotNull final SyntaxNode node) {
            if (this.edit == null) {
                this.edit = new ParentEdit(node);
            }
        }

        /**
         * Reports whether the prefix is affected.
         *
         * @return {@code true} while mutable parent state is present
         */
        @Contract(pure = true)
        private boolean hasEdit() {
            return this.edit != null;
        }

        /**
         * Returns application-local parent state.
         *
         * @return mutable parent accumulator
         * @throws IllegalStateException when the prefix is not affected or has been frozen
         */
        @NotNull
        private ParentEdit edit() {
            if (this.edit == null) {
                throw new IllegalStateException("path prefix is not an affected parent: " + this.index);
            }
            return this.edit;
        }

        /**
         * Returns children in descending index order so stack traversal visits ascending paths.
         *
         * @return deterministic descending child values
         */
        @NotNull
        @Contract(pure = true)
        private Iterable<PathNode> childrenDescending() {
            return this.children.descendingMap().values();
        }

        /**
         * Moves the completed translation into frozen mapping state and drops red cursors and operation slots.
         */
        private void freeze() {
            this.mapping = this.edit().oldToNew();
            this.edit = null;
        }

        /**
         * Returns a frozen child-index translation.
         *
         * @return translation array, or {@code null} when the prefix was unaffected
         */
        @Nullable
        @Contract(pure = true)
        private int[] mapping() {
            return this.mapping;
        }
    }

    /**
     * Counts work and performs cooperative cancellation checks at fixed intervals.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class VisitCounter {

        /**
         * Cancellation policy consulted at interval boundaries.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Number of counted path, red or green elements.
         */
        private int visited;

        /**
         * Creates a counter for one application attempt.
         *
         * @param cancellation cancellation policy
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        private VisitCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        }

        /**
         * Records one work item and checks at every documented interval.
         */
        private void visit() {
            this.visited++;
            if (this.visited % CANCELLATION_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
        }
    }
}

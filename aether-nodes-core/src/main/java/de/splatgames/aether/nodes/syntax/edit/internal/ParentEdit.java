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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Accumulates direct operations and the rebuilt value for one affected original parent.
 *
 * <p>A sparse slot array gives constant-time lookup while the parent's child list is streamed exactly once. Instances
 * exist only during one transactional application attempt.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParentEdit {

    /**
     * Original positioned node whose child sequence is rebuilt.
     */
    @NotNull
    private final SyntaxNode node;

    /**
     * Sparse direct operations indexed by gaps before original children.
     */
    @NotNull
    private final Slot[] slots;

    /**
     * Direct operations at the final gap after all original children.
     */
    @Nullable
    private Slot endSlot;

    /**
     * Translation from each original child index to its new index, or {@code -1} when replaced.
     */
    @NotNull
    private final int[] oldToNew;

    /**
     * Rebuilt green node, assigned after all affected descendants are complete.
     */
    @Nullable
    private GreenNode rebuilt;

    /**
     * Creates an empty accumulator sized to the original arity.
     *
     * @param node the affected original node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    ParentEdit(@NotNull final SyntaxNode node) {
        this.node = Objects.requireNonNull(node, "node");
        this.slots = new Slot[this.node.elementCount()];
        this.oldToNew = new int[this.node.elementCount()];
    }

    /**
     * Returns the original positioned node.
     *
     * @return the node whose children are rebuilt
     */
    @NotNull
    @Contract(pure = true)
    SyntaxNode node() {
        return this.node;
    }

    /**
     * Registers a direct operation in call order.
     *
     * @param operation the operation anchored in the node
     * @throws NullPointerException if {@code operation} is {@code null}
     */
    void register(@NotNull final EditOperation operation) {
        Objects.requireNonNull(operation, "operation");
        final int index = operation.childIndex();
        Slot slot = index == this.slots.length ? this.endSlot : this.slots[index];
        if (slot == null) {
            slot = new Slot();
            if (index == this.slots.length) {
                this.endSlot = slot;
            } else {
                this.slots[index] = slot;
            }
        }
        if (operation.kind() == EditOperation.Kind.INSERT) {
            slot.insertions.add(operation);
        } else {
            slot.replacement = operation;
        }
    }

    /**
     * Returns direct operations at one original gap.
     *
     * @param gap the gap in {@code 0..elementCount()}
     * @return the sparse slot, or {@code null} when the gap has no direct operation
     */
    @Nullable
    @Contract(pure = true)
    Slot slot(final int gap) {
        return gap == this.slots.length ? this.endSlot : this.slots[gap];
    }

    /**
     * Returns the child-index translation filled during rebuilding.
     *
     * @return the owned mutable translation array
     */
    @NotNull
    @Contract(pure = true)
    int[] oldToNew() {
        return this.oldToNew;
    }

    /**
     * Publishes the rebuilt green node to its affected parent.
     *
     * @param value the completed node
     * @throws NullPointerException if {@code value} is {@code null}
     */
    void rebuilt(@NotNull final GreenNode value) {
        this.rebuilt = Objects.requireNonNull(value, "value");
    }

    /**
     * Returns the completed green node.
     *
     * @return the rebuilt value
     * @throws IllegalStateException if a parent is processed before this node
     */
    @NotNull
    GreenNode rebuilt() {
        if (this.rebuilt == null) {
            throw new IllegalStateException("affected child has not been rebuilt");
        }
        return this.rebuilt;
    }

    /**
     * Groups insertion and replacement work sharing one child gap.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Slot {

        /**
         * Insertions retained in original call order.
         */
        @NotNull
        private final List<EditOperation> insertions = new ArrayList<>();

        /**
         * Replacement or deletion of the child after this gap, when present.
         */
        @Nullable
        private EditOperation replacement;

        /**
         * Creates an initially empty sparse slot.
         */
        Slot() {
        }

        /**
         * Returns insertions in original call order.
         *
         * @return the mutable application-local insertion list
         */
        @NotNull
        @Contract(pure = true)
        List<EditOperation> insertions() {
            return this.insertions;
        }

        /**
         * Returns the replacement of the following child.
         *
         * @return the replacement or deletion, or {@code null} when unchanged
         */
        @Nullable
        @Contract(pure = true)
        EditOperation replacement() {
            return this.replacement;
        }
    }
}

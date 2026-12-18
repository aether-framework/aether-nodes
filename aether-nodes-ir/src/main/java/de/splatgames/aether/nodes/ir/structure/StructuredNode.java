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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents target-neutral structured control flow as a frozen sum of eleven node kinds.
 *
 * <h2>Control semantics</h2>
 * A {@link Block} label continues after its body, while a {@link Loop} label continues at its body head. Every
 * {@link Branch#target()} and every {@link Switch} target names an enclosing block or loop. Structured regions carry no
 * stack values: block arguments are assigned by sequentialized {@link Moves} before a transfer. {@link If} maps
 * successor index zero to its true arm and index one to its false arm. A switch with a non-null block evaluates that
 * block's terminator; a switch with a null block evaluates the dispatch local reported by
 * {@link StructuredFunction#dispatchLocal()}.
 *
 * <h2>CFG lifetime</h2>
 * {@link Actions}, {@link If}, {@link Switch} and {@link Return} name blocks in the unchanged CFG from which the tree
 * was built. Their meaning is valid only together with that CFG and only while it remains unchanged.
 *
 * <h2>Tree operations</h2>
 * Nodes are immutable, thread-safe values with structural equality and hashing. A hand-built tree may place the same
 * instance in several positions; {@link Structurer} does not share instances between positions. Recursive node kinds
 * implement equality, hashing and text without the Java call stack. Nesting may grow linearly with CFG blocks, so
 * consumers use {@link StructuredFunction#shape()} with
 * {@link de.splatgames.aether.nodes.tree.Traversal} or another explicit stack rather than recursion. Text forms are
 * bounded one-line summaries and do not render child trees.
 *
 * <p>The permitted set is frozen. Adding another node kind would break exhaustive pattern switches in consumers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StructuredFunction
 * @see Structurer
 */
@Debug.Renderer(text = "toString()")
public sealed interface StructuredNode permits StructuredNode.Sequence, StructuredNode.Block, StructuredNode.Loop,
        StructuredNode.If, StructuredNode.Switch, StructuredNode.Actions, StructuredNode.Branch,
        StructuredNode.Return, StructuredNode.Unreachable, StructuredNode.Moves, StructuredNode.SetDispatch {

    /**
     * Executes child nodes in order and falls through after the last child.
     *
     * <p>An empty sequence performs no operation. The immutable child list never directly contains another sequence in
     * trees produced by {@link Structurer}; hand-built trees may use any valid node list.
     *
     * @param children the ordered nodes to execute
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sequence(@NotNull @Unmodifiable List<StructuredNode> children) implements StructuredNode {

        /**
         * Copies the child list and rejects null elements.
         *
         * @throws NullPointerException if {@code children} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sequence {
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }

        /**
         * Compares complete node trees without recursion.
         *
         * @param other the object to compare with
         * @return {@code true} when both trees have identical node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public boolean equals(@Nullable final Object other) {
            return StructureNodes.equalsTree(this, other);
        }

        /**
         * Hashes the complete node tree without recursion.
         *
         * @return a structural hash of node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return StructureNodes.hashTree(this);
        }

        /**
         * Returns a one-line summary without rendering children.
         *
         * @return the child count in record-like form
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return StructureNodes.sequenceText(this);
        }
    }

    /**
     * Opens a labelled region whose branch continuation is after its body.
     *
     * @param label the label targeted to leave the region
     * @param body the structured body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Block(@NotNull LabelId label, @NotNull StructuredNode body) implements StructuredNode {

        /**
         * Validates the label and body.
         *
         * @throws NullPointerException if {@code label} or {@code body} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Block {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(body, "body");
        }

        /**
         * Compares complete node trees without recursion.
         *
         * @param other the object to compare with
         * @return {@code true} when both trees have identical node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public boolean equals(@Nullable final Object other) {
            return StructureNodes.equalsTree(this, other);
        }

        /**
         * Hashes the complete node tree without recursion.
         *
         * @return a structural hash of node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return StructureNodes.hashTree(this);
        }

        /**
         * Returns a one-line summary without rendering the body.
         *
         * @return the label in record-like form
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return StructureNodes.blockText(this);
        }
    }

    /**
     * Opens a labelled loop whose branch continuation is at its body head.
     *
     * <p>Falling off the body leaves the loop rather than repeating it.
     *
     * @param label the label targeted to repeat the region
     * @param body the structured loop body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Loop(@NotNull LabelId label, @NotNull StructuredNode body) implements StructuredNode {

        /**
         * Validates the label and body.
         *
         * @throws NullPointerException if {@code label} or {@code body} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Loop {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(body, "body");
        }

        /**
         * Compares complete node trees without recursion.
         *
         * @param other the object to compare with
         * @return {@code true} when both trees have identical node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public boolean equals(@Nullable final Object other) {
            return StructureNodes.equalsTree(this, other);
        }

        /**
         * Hashes the complete node tree without recursion.
         *
         * @return a structural hash of node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return StructureNodes.hashTree(this);
        }

        /**
         * Returns a one-line summary without rendering the body.
         *
         * @return the label in record-like form
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return StructureNodes.loopText(this);
        }
    }

    /**
     * Evaluates a two-way CFG terminator and executes one structured arm.
     *
     * @param block the block whose terminator supplies the condition
     * @param whenTrue the arm for successor index zero
     * @param whenFalse the arm for successor index one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record If(@NotNull BlockId block,
            @NotNull StructuredNode whenTrue,
            @NotNull StructuredNode whenFalse) implements StructuredNode {

        /**
         * Validates the block and both arms.
         *
         * @throws NullPointerException if any component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public If {
            Objects.requireNonNull(block, "block");
            Objects.requireNonNull(whenTrue, "whenTrue");
            Objects.requireNonNull(whenFalse, "whenFalse");
        }

        /**
         * Compares complete node trees without recursion.
         *
         * @param other the object to compare with
         * @return {@code true} when both trees have identical node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public boolean equals(@Nullable final Object other) {
            return StructureNodes.equalsTree(this, other);
        }

        /**
         * Hashes the complete node tree without recursion.
         *
         * @return a structural hash of node kinds, scalars and ordered children
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return StructureNodes.hashTree(this);
        }

        /**
         * Returns a one-line summary without rendering either arm.
         *
         * @return the controlling block in record-like form
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return StructureNodes.ifText(this);
        }
    }

    /**
     * Transfers to one enclosing label selected by an integer index.
     *
     * <p>The target at position {@code i} handles selector index {@code i}. The list is non-empty and the default for
     * every out-of-range selector is exactly its last element. A non-null block means the block's multi-way terminator
     * supplies the selector. A null block means the function's dispatch local supplies it.
     *
     * @param block the block whose terminator selects, or {@code null} for dispatch-local selection
     * @param targets the non-empty label list in selector-index order
     * @param defaultTarget the last target, also used for an out-of-range selector
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Switch(@Nullable BlockId block,
            @NotNull @Unmodifiable List<LabelId> targets,
            @NotNull LabelId defaultTarget) implements StructuredNode {

        /**
         * Copies and validates target labels and their default relation.
         *
         * @throws NullPointerException if {@code targets}, an element or {@code defaultTarget} is {@code null}
         * @throws IllegalArgumentException if {@code targets} is empty or its last element is not
         *                                  {@code defaultTarget}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Switch {
            targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
            Objects.requireNonNull(defaultTarget, "defaultTarget");
            if (targets.isEmpty()) {
                throw new IllegalArgumentException("switch needs at least one target");
            }
            if (!defaultTarget.equals(targets.getLast())) {
                throw new IllegalArgumentException("default target must be the last target: " + defaultTarget);
            }
        }

        /**
         * Returns a bounded one-line summary of at most eight targets.
         *
         * @return the selector source and abbreviated targets in record-like form
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return StructureNodes.switchText(this);
        }
    }

    /**
     * Records entry to one CFG block and executes its non-terminator instructions in program order.
     *
     * <p>The structurer emits this node even when the block has no ordinary instruction, preserving the block entry
     * for consumers that account for execution steps.
     *
     * @param block the CFG block whose ordinary instructions execute
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Actions(@NotNull BlockId block) implements StructuredNode {

        /**
         * Validates the named block.
         *
         * @throws NullPointerException if {@code block} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Actions {
            Objects.requireNonNull(block, "block");
        }
    }

    /**
     * Transfers control to an enclosing block end or loop head.
     *
     * @param target the enclosing label receiving control
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Branch(@NotNull LabelId target) implements StructuredNode {

        /**
         * Validates the branch target.
         *
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Branch {
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Executes a CFG terminator that leaves the current function.
     *
     * <p>The named terminator may return, tail-call or trap and has no CFG successor.
     *
     * @param block the block whose terminal instruction executes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Return(@NotNull BlockId block) implements StructuredNode {

        /**
         * Validates the named block.
         *
         * @throws NullPointerException if {@code block} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Return {
            Objects.requireNonNull(block, "block");
        }
    }

    /**
     * Marks a point that control cannot reach.
     *
     * <p>{@link Structurer} never emits this node for a verified CFG. Emitters and callers may use it in hand-built
     * trees to represent a target-level unreachable operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unreachable() implements StructuredNode {
    }

    /**
     * Executes an already sequentialized list of local assignments in order.
     *
     * @param moves the ordered assignments, with no self move or duplicate target in structurer output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Moves(@NotNull @Unmodifiable List<Move> moves) implements StructuredNode {

        /**
         * Copies the move list and rejects null elements.
         *
         * @throws NullPointerException if {@code moves} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Moves {
            moves = List.copyOf(Objects.requireNonNull(moves, "moves"));
        }

        /**
         * Returns a bounded one-line summary of at most eight assignments.
         *
         * @return abbreviated assignments in execution order
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return StructureNodes.movesText(this);
        }
    }

    /**
     * Assigns a constant selector index to the function's dispatch local.
     *
     * @param local the dispatch local reported by the containing structured function
     * @param index the non-negative dispatch target index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SetDispatch(@NotNull ValueId local,
            @Range(from = 0, to = Integer.MAX_VALUE) int index) implements StructuredNode {

        /**
         * Validates the local and non-negative selector index.
         *
         * @throws NullPointerException if {@code local} is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SetDispatch {
            Objects.requireNonNull(local, "local");
            if (index < 0) {
                throw new IllegalArgumentException("dispatch index must not be negative: " + index);
            }
        }
    }
}

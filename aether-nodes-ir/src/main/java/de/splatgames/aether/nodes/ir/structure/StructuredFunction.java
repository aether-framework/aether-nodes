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

import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.tree.TreeShape;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Holds one structured control tree and the locals and counters needed to emit it.
 *
 * <h2>Contract</h2>
 * Label indices are exactly {@code 0..labelCount()-1}. A non-null {@link #dispatchLocal()} means the tree contains both
 * a dispatch {@link StructuredNode.Switch} and at least one {@link StructuredNode.SetDispatch}; every such assignment
 * uses that local. A null value means neither node form occurs. {@link #splitBlocks()} counts only added block
 * emissions; with zero, each reachable CFG block has exactly one {@link StructuredNode.Actions} occurrence.
 *
 * <p>The tree remains meaningful only with the unchanged CFG passed to {@link Structurer}. Instances deliberately keep
 * identity equality; callers compare {@link #root()} when structural equality is required.
 *
 * <h2>Traversal</h2>
 * The shared shape exposes sequence children, block and loop bodies, and true then false conditional arms. Every other
 * node is a leaf. It supports iterative traversal without depending on a particular function.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=structureWalk :
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
 * cfg.append(cfg.entry(), new DemoInst.Return(value));
 * final ValueId[] next = {new ValueId(cfg.valueCapacity())};
 * final StructuredFunction function = Structurer.structure(
 *         cfg,
 *         () -> next[0] = new ValueId(next[0].index() + 1));
 * return Traversal.over(StructuredFunction.shape()).size(function.root());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances and the shared shape are immutable and thread-safe. The paired CFG may impose a stricter confinement rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StructuredNode
 * @see Structurer
 */
@Debug.Renderer(text = "toString()")
public final class StructuredFunction {

    /**
     * Shared stateless shape for all structured trees.
     */
    @NotNull
    private static final TreeShape<StructuredNode> SHAPE = StructureNodes::children;

    /**
     * Root of the structured control tree.
     */
    @NotNull
    private final StructuredNode root;

    /**
     * Shared dispatch selector, or {@code null} when dispatch was unnecessary.
     */
    @Nullable
    private final ValueId dispatchLocal;

    /**
     * Number of dense labels allocated while emitting the tree.
     */
    private final int labelCount;

    /**
     * Number of extra block emissions introduced by splitting.
     */
    private final int splitBlocks;

    /**
     * Stores one completed structuring result.
     *
     * @param root the structured tree root
     * @param dispatchLocal the dispatch selector, or {@code null} when absent
     * @param labelCount the non-negative number of dense labels
     * @param splitBlocks the non-negative number of added block emissions
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalArgumentException if either count is negative
     */
    StructuredFunction(@NotNull final StructuredNode root,
            @Nullable final ValueId dispatchLocal,
            final int labelCount,
            final int splitBlocks) {
        this.root = Objects.requireNonNull(root, "root");
        this.dispatchLocal = dispatchLocal;
        if (labelCount < 0) {
            throw new IllegalArgumentException("labelCount must not be negative: " + labelCount);
        }
        if (splitBlocks < 0) {
            throw new IllegalArgumentException("splitBlocks must not be negative: " + splitBlocks);
        }
        this.labelCount = labelCount;
        this.splitBlocks = splitBlocks;
    }

    /**
     * Returns the root of the target-neutral structured control tree.
     *
     * @return the immutable root node
     */
    @NotNull
    @Contract(pure = true)
    public StructuredNode root() {
        return this.root;
    }

    /**
     * Returns the selector local used by dispatch regions.
     *
     * @return the shared dispatch local, or {@code null} when the tree contains no dispatch
     */
    @Nullable
    @Contract(pure = true)
    public ValueId dispatchLocal() {
        return this.dispatchLocal;
    }

    /**
     * Returns the size of the dense label index space.
     *
     * @return the number of labels, possibly zero
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int labelCount() {
        return this.labelCount;
    }

    /**
     * Returns the number of additional block emissions created by node splitting.
     *
     * @return zero when splitting was disabled or never affordable, otherwise a value no greater than the split budget
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int splitBlocks() {
        return this.splitBlocks;
    }

    /**
     * Returns the shared ordered-child shape for all structured node kinds.
     *
     * @return the same stateless shape instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static TreeShape<StructuredNode> shape() {
        return SHAPE;
    }

    /**
     * Returns a bounded summary without rendering the tree.
     *
     * @return label, split and dispatch-local information on one line
     */
    @NotNull
    @Override
    public String toString() {
        return "StructuredFunction[labels=" + this.labelCount
                + ", split=" + this.splitBlocks
                + ", dispatch=" + (this.dispatchLocal == null ? "none" : this.dispatchLocal) + "]";
    }
}

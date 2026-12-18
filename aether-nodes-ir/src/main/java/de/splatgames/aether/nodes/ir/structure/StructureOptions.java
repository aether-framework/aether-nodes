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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures bounded node splitting and cancellation for CFG structuring.
 *
 * <h2>Usage</h2>
 * The default performs no node splitting, so every irreducible region uses dispatch. A positive splitting budget lets
 * the structurer duplicate complete regions when the whole duplication fits; an unaffordable region silently uses
 * dispatch instead.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=structureIrreducible :
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final BlockId left = cfg.addBlock();
 * final BlockId right = cfg.addBlock();
 * final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
 * cfg.append(cfg.entry(), new DemoInst.Branch(
 *         condition,
 *         new BlockCall(left, List.of()),
 *         new BlockCall(right, List.of())));
 * cfg.append(left, new DemoInst.Jump(new BlockCall(right, List.of())));
 * cfg.append(right, new DemoInst.Jump(new BlockCall(left, List.of())));
 * final ValueId[] next = {new ValueId(cfg.valueCapacity())};
 * final StructuredFunction result = Structurer.structure(
 *         cfg,
 *         () -> next[0] = new ValueId(next[0].index() + 1),
 *         StructureOptions.defaults().withNodeSplitting(1));
 * return result.dispatchLocal() != null;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Budget</h2>
 * {@link #maxAddedBlocks()} counts every additional node in the expanded internal graph, including duplicated helper
 * and dispatch nodes. {@link StructuredFunction#splitBlocks()} reports only additional emitted block occurrences and
 * is therefore no greater than the configured budget. The maximum accepted budget is {@value #MAX_ADDED_BLOCKS}.
 *
 * <h2>Equality and thread safety</h2>
 * Instances deliberately keep identity equality; callers compare accessors. Instances are immutable and thread-safe,
 * subject to the configured token's own thread-safety contract. Every {@code with} method returns a new instance even
 * when its argument equals the current value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Structurer#structure(de.splatgames.aether.nodes.ir.cfg.Cfg, LocalAllocator, StructureOptions)
 */
public final class StructureOptions {

    /**
     * Largest accepted node-splitting budget.
     */
    private static final int MAX_ADDED_BLOCKS = 1_000_000;

    /**
     * Shared no-splitting, no-cancellation configuration.
     */
    @NotNull
    private static final StructureOptions DEFAULTS = new StructureOptions(0, Cancellation.NONE);

    /**
     * Maximum additional expanded-graph nodes available to splitting.
     */
    private final int maxAddedBlocks;

    /**
     * Cancellation token polled by proportional work.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Stores a validated immutable configuration.
     *
     * @param maxAddedBlocks the splitting budget in expanded-graph nodes
     * @param cancellation the token polled during structuring
     */
    private StructureOptions(final int maxAddedBlocks, @NotNull final Cancellation cancellation) {
        this.maxAddedBlocks = maxAddedBlocks;
        this.cancellation = cancellation;
    }

    /**
     * Returns the shared configuration that disables splitting and cancellation.
     *
     * @return the shared default instance
     */
    @NotNull
    @Contract(pure = true)
    public static StructureOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy with a bounded budget for duplicated internal graph nodes.
     *
     * <p>Zero disables splitting. A region is split only when its complete duplication fits the remaining budget;
     * otherwise that region uses dispatch without reporting an error.
     *
     * @param maxAddedBlocks the maximum additional internal nodes in {@code [0, 1000000]}
     * @return a new options instance
     * @throws IllegalArgumentException if {@code maxAddedBlocks} is outside {@code [0, 1000000]}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public StructureOptions withNodeSplitting(
            @Range(from = 0, to = MAX_ADDED_BLOCKS) final int maxAddedBlocks) {
        if (maxAddedBlocks < 0 || maxAddedBlocks > MAX_ADDED_BLOCKS) {
            throw new IllegalArgumentException(
                    "maxAddedBlocks must be between 0 and " + MAX_ADDED_BLOCKS + ": " + maxAddedBlocks);
        }
        return new StructureOptions(maxAddedBlocks, this.cancellation);
    }

    /**
     * Returns a copy using a cancellation token for all proportional work.
     *
     * @param cancellation the token to poll at bounded intervals
     * @return a new options instance
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public StructureOptions withCancellation(@NotNull final Cancellation cancellation) {
        return new StructureOptions(
                this.maxAddedBlocks,
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Returns the maximum number of additional expanded-graph nodes available to node splitting.
     *
     * @return zero when splitting is disabled, otherwise a value no greater than {@value #MAX_ADDED_BLOCKS}
     */
    @Range(from = 0, to = MAX_ADDED_BLOCKS)
    @Contract(pure = true)
    public int maxAddedBlocks() {
        return this.maxAddedBlocks;
    }

    /**
     * Returns the token polled by graph transformation and tree emission.
     *
     * @return the configured non-null token
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns a bounded summary of both configuration dimensions.
     *
     * @return text naming the split budget and cancellation token
     */
    @NotNull
    @Override
    public String toString() {
        return "StructureOptions[maxAddedBlocks=" + this.maxAddedBlocks
                + ", cancellation=" + this.cancellation + "]";
    }
}

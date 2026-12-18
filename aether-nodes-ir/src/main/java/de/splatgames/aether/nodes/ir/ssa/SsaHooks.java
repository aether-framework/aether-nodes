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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies language-specific values and notifications needed during SSA construction.
 *
 * <h2>Usage</h2>
 * The single abstract method makes a lambda sufficient when parameter notifications are not needed.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ssaHooks :
 * final Map<String, ValueId> undefined = new HashMap<>();
 * final SsaHooks<String, DemoInst> hooks = (variable, block, graph) -> {
 *     final ValueId cached = undefined.get(variable);
 *     if (cached != null) {
 *         return cached;
 *     }
 *     final DemoInst.Literal zero = new DemoInst.Literal(0);
 *     final List<InstId> entryInstructions = graph.instructions(graph.entry());
 *     final InstId instruction = entryInstructions.isEmpty()
 *             ? graph.append(graph.entry(), zero)
 *             : graph.insertBefore(entryInstructions.getFirst(), zero);
 *     final ValueId value = graph.result(instruction);
 *     undefined.put(variable, value);
 *     return value;
 * };
 * return hooks.undefined("missing", cfg.entry(), cfg).index();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * {@link #undefined} creates or locates a live CFG value that denotes an undefined variable read. The value normally
 * belongs at the start of the entry block so it dominates every reachable use. The method returns a value defined by
 * {@code cfg}; returning {@code null} or an undefined value makes the builder throw {@link IllegalStateException}.
 *
 * <p>Hooks may append or insert non-terminator instructions. They do not add or remove blocks, change parameters,
 * install or replace terminators, or call back into the active builder. The builder rejects block-count changes and
 * re-entrant builder operations; {@link de.splatgames.aether.nodes.ir.cfg.CfgVerifier} reports other structural
 * changes that violate the CFG contract.
 *
 * <p>Variables serve as hash-map keys for the builder. They are non-null, immutable values whose structural
 * {@link Object#equals(Object)} and {@link Object#hashCode()} remain stable for the builder's lifetime. Arrays compare
 * by identity and are therefore unsuitable when equal array contents are intended to name one variable.
 *
 * <h2>Thread safety</h2>
 * A hook is called only by the thread driving its builder. Implementations need not support concurrent calls.
 *
 * @param <V> the immutable variable-key type
 * @param <I> the language-defined immutable instruction type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SsaBuilder
 */
@ApiStatus.OverrideOnly
public interface SsaHooks<V, I> {

    /**
     * Returns a live CFG value for a read with no reaching definition.
     *
     * <p>The method is called for a sealed block without predecessors, a parameter whose operands refer only to
     * itself, or a cycle composed entirely of single-predecessor blocks. An implementation may cache one value per
     * variable.
     *
     * @param variable the variable whose read has no reaching definition
     * @param block the block at which construction discovered the undefined read
     * @param cfg the CFG being built
     * @return a value with a live definition in {@code cfg}
     * @throws NullPointerException if an implementation rejects a {@code null} argument supplied outside a builder
     * @throws IllegalStateException if the implementation cannot create a suitable value
     */
    @NotNull
    ValueId undefined(@NotNull final V variable,
            @NotNull final BlockId block,
            @NotNull final Cfg<I> cfg);

    /**
     * Observes a newly allocated SSA block parameter.
     *
     * <p>The notification occurs immediately after allocation. The default implementation does nothing.
     *
     * @param variable the variable represented by the parameter
     * @param block the block that owns the parameter
     * @param parameter the newly allocated live value
     */
    default void parameterAdded(@NotNull final V variable,
            @NotNull final BlockId block,
            @NotNull final ValueId parameter) {
    }

    /**
     * Observes a trivial SSA block parameter removed during construction.
     *
     * <p>The parameter is already aliased and removed when the notification occurs. {@code replacement} is the
     * terminal alias target. The default implementation does nothing.
     *
     * @param parameter the removed parameter value
     * @param replacement the live value replacing every use
     */
    default void parameterRemoved(@NotNull final ValueId parameter,
            @NotNull final ValueId replacement) {
    }
}

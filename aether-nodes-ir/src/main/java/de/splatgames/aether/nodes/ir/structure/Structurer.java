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

import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgProblem;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import org.jetbrains.annotations.NotNull;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;

/**
 * Transforms a verified CFG into target-neutral structured control flow.
 *
 * <h2>Usage</h2>
 * The short form verifies the CFG, uses dispatch for every irreducible region and allocates locals only when a dispatch
 * selector or parallel-move cycle is required. The resulting tree can be consumed by any iterative target emitter.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=structureIfElse :
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final BlockId exit = cfg.addBlock();
 * final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
 * cfg.append(cfg.entry(), new DemoInst.Branch(
 *         condition,
 *         new BlockCall(exit, List.of()),
 *         new BlockCall(exit, List.of())));
 * cfg.append(exit, new DemoInst.Return(condition));
 * final ValueId[] next = {new ValueId(cfg.valueCapacity())};
 * final StructuredFunction result = Structurer.structure(
 *         cfg,
 *         () -> next[0] = new ValueId(next[0].index() + 1));
 * return result.labelCount();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Verification is unconditional and covers unreachable live blocks as well as reachable structure. Only reachable,
 * live blocks appear in the result. Block-call arguments become sequentialized local moves. Irreducible control flow
 * is accepted normally: it uses one caller-allocated dispatch local unless complete region splitting fits the requested
 * budget. The input CFG is never mutated and must remain unchanged throughout the call.
 *
 * <h2>Determinism and cost</h2>
 * Identical CFG contents, allocator behaviour and options produce equal roots, label numbering and counters. Reachable
 * block and edge order, not hash-table iteration, controls output. Dominator construction is quadratic in the worst
 * case; reducible graphs need one graph analysis, while irreducible repair work is linear per irreducible nesting level
 * and bounded by the splitting budget. Cancellation is checked before and during graph snapshots, analyses,
 * transformations and tree emission outside CFG verification.
 *
 * <h2>Thread safety</h2>
 * The utility has no state and is safe to call concurrently for distinct confined CFGs and allocators. A particular CFG
 * and allocator remain confined to the calling thread for the duration of a call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StructuredFunction
 * @see StructureOptions
 */
public final class Structurer {

    /**
     * Prevents construction of the static utility.
     */
    private Structurer() {
    }

    /**
     * Structures a CFG with default dispatch-only options.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the verified, unchanged CFG to structure
     * @param locals the allocator for dispatch and parallel-move temporary locals
     * @return the immutable structured tree and its metadata
     * @throws NullPointerException if an argument, instruction-adapter result or allocator result is {@code null}
     * @throws IllegalArgumentException if CFG verification reports a problem or the allocator returns a colliding or
     *                                  repeated local
     * @throws ConcurrentModificationException if the CFG changes during the call
     * @throws IllegalStateException if an internal structuring invariant fails or the internal node limit is exceeded
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static <I> StructuredFunction structure(@NotNull final Cfg<I> cfg,
            @NotNull final LocalAllocator locals) {
        return structure(cfg, locals, StructureOptions.defaults());
    }

    /**
     * Structures a CFG with explicit splitting and cancellation options.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the verified, unchanged CFG to structure
     * @param locals the allocator for dispatch and parallel-move temporary locals
     * @param options the immutable splitting and cancellation configuration
     * @return the immutable structured tree and its metadata
     * @throws NullPointerException if an argument, instruction-adapter result or allocator result is {@code null}
     * @throws IllegalArgumentException if CFG verification reports a problem or the allocator returns a colliding or
     *                                  repeated local
     * @throws ConcurrentModificationException if the CFG changes during the call
     * @throws IllegalStateException if an internal structuring invariant fails or the internal node limit is exceeded
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static <I> StructuredFunction structure(@NotNull final Cfg<I> cfg,
            @NotNull final LocalAllocator locals,
            @NotNull final StructureOptions options) {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(locals, "locals");
        Objects.requireNonNull(options, "options");
        options.cancellation().checkCancelled();
        final List<CfgProblem> problems = CfgVerifier.verify(cfg);
        if (!problems.isEmpty()) {
            final String suffix = problems.size() == 1
                    ? ""
                    : " (and " + (problems.size() - 1) + " more problems)";
            throw new IllegalArgumentException(
                    "cannot structure an invalid CFG: " + problems.getFirst().render() + suffix);
        }
        final long expectedVersion = cfg.version();
        final ExpandedGraph<I> graph = ExpandedGraph.build(
                cfg,
                locals,
                expectedVersion,
                options.cancellation());
        graph.requireUnchanged("expanded graph construction");
        graph.makeReducible(options);
        graph.requireUnchanged("expanded graph analysis");
        final StructuredFunction result = new StructureEmitter<>(graph, options.cancellation()).emit();
        graph.requireUnchanged("structured tree emission");
        return result;
    }
}

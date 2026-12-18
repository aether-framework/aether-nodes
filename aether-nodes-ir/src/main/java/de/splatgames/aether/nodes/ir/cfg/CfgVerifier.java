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

package de.splatgames.aether.nodes.ir.cfg;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.IrCodes;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;

/**
 * Verifies CFG structure, block-call arity and SSA dominance.
 *
 * <p>Verification returns immutable {@link CfgProblem} values rather than throwing for malformed IR. It checks the
 * entry first, computes forward dominators once, then visits live blocks and instructions in identifier and program
 * order. Unreachable blocks still receive structural and value-lifecycle checks, but dominance is skipped because no
 * entry path defines a meaningful dominance requirement there.
 *
 * <h2>Ordering</h2>
 * An entry-predecessor problem comes first. Remaining problems follow ascending block id. Within a block, a missing
 * terminator comes first, then each instruction's ordinary operands and block-call arguments in order, followed by
 * dead-target and argument-count problems in successor order. Pending aliases are reported once per distinct value at
 * their first use; other broken uses produce one problem per occurrence.
 *
 * <h2>Consistency and cost</h2>
 * The CFG stays unchanged throughout a call. A changed {@link Cfg#version()} causes
 * {@link ConcurrentModificationException}. Work outside dominator construction is linear in blocks, instructions and
 * value uses; dominator computation is quadratic in the worst case. The operation walks a model already held in memory
 * and has no cancellation overload.
 *
 * <h2>Thread safety</h2>
 * The utility has no state and is safe to call from any thread whose CFG is confined to that thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CfgProblem
 * @see IrCodes#INVALID_IR
 */
public final class CfgVerifier {

    /**
     * Prevents construction of the static utility.
     */
    private CfgVerifier() {
    }

    /**
     * Verifies one CFG and returns all problems in deterministic order.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=cfgVerify :
     * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
     * final List<CfgProblem> problems = CfgVerifier.verify(cfg);
     * return problems.getFirst().kind().name();
     * }
     * <!-- @formatter:on -->
     *
     * @param <I> the language-defined instruction type
     * @param cfg the unchanged CFG to verify
     * @return an immutable ordered problem list
     * @throws NullPointerException if {@code cfg} or an instruction adapter result is {@code null}
     * @throws ConcurrentModificationException if the CFG version changes during verification
     * @throws IllegalArgumentException if the CFG's directed-graph invariants are internally inconsistent
     * @throws IllegalStateException if dominator construction cannot converge on the supplied graph
     */
    @NotNull
    @Unmodifiable
    public static <I> List<CfgProblem> verify(@NotNull final Cfg<I> cfg) {
        Objects.requireNonNull(cfg, "cfg");
        final long expectedVersion = cfg.version();
        final ArrayList<CfgProblem> problems = new ArrayList<>();
        final BlockId entry = cfg.entry();
        final int entryPredecessors = cfg.predecessors(entry).size();
        if (entryPredecessors != 0) {
            problems.add(new CfgProblem(
                    CfgProblem.Kind.ENTRY_HAS_PREDECESSORS,
                    entry,
                    null,
                    "the entry block has " + entryPredecessors + " predecessors"));
        }

        final Dominators dominators = Dominators.compute(cfg.asGraph());
        final int[] instructionPositions = new int[cfg.instructionCapacity()];
        Arrays.fill(instructionPositions, -1);
        final boolean[] reportedAliases = new boolean[cfg.valueCapacity()];
        final InstructionSet<I> instructionSet = cfg.instructionSet();
        final List<BlockId> blocks = cfg.blocks();
        for (final BlockId block : blocks) {
            final List<InstId> instructions = cfg.instructions(block);
            for (int position = 0; position < instructions.size(); position++) {
                instructionPositions[instructions.get(position).index()] = position;
            }
            final InstId terminator = cfg.terminator(block);
            if (terminator == null) {
                problems.add(new CfgProblem(
                        CfgProblem.Kind.MISSING_TERMINATOR,
                        block,
                        null,
                        "the block has no terminator"));
            }
            for (final InstId instruction : instructions) {
                final I value = cfg.instruction(instruction);
                final List<ValueId> operands = List.copyOf(Objects.requireNonNull(
                        instructionSet.operands(value),
                        "operands"));
                requireUnchanged(cfg, expectedVersion, "verification");
                for (final ValueId operand : operands) {
                    verifyUse(
                            cfg,
                            Objects.requireNonNull(operand, "operand"),
                            block,
                            instruction,
                            instructionPositions,
                            dominators,
                            reportedAliases,
                            problems);
                }
                if (instruction.equals(terminator)) {
                    for (final BlockCall call : cfg.successors(block)) {
                        for (final ValueId argument : call.arguments()) {
                            verifyUse(
                                    cfg,
                                    argument,
                                    block,
                                    instruction,
                                    instructionPositions,
                                    dominators,
                                    reportedAliases,
                                    problems);
                        }
                    }
                }
            }
            for (final BlockCall call : cfg.successors(block)) {
                if (!cfg.isLive(call.target())) {
                    problems.add(new CfgProblem(
                            CfgProblem.Kind.DEAD_BLOCK_REFERENCE,
                            block,
                            terminator,
                            call.target() + " is not a live block"));
                    continue;
                }
                final int actual = call.arguments().size();
                final int expected = cfg.parameters(call.target()).size();
                if (actual != expected) {
                    problems.add(new CfgProblem(
                            CfgProblem.Kind.ARGUMENT_COUNT,
                            block,
                            terminator,
                            "the call to " + call.target() + " passes " + actual
                                    + " arguments but the block declares " + expected + " parameters"));
                }
            }
        }
        requireUnchanged(cfg, expectedVersion, "verification");
        return List.copyOf(problems);
    }

    /**
     * Verifies a CFG and reports one {@code AN0550} bug diagnostic per problem.
     *
     * <p>IR values have no source span, so diagnostics use a {@code null} span and identify the unit in their message.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=cfgReport :
     * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
     * final Diagnostics diagnostics = Diagnostics.create();
     * final int count = CfgVerifier.report(cfg, "demo", diagnostics);
     * diagnostics.finish();
     * return count;
     * }
     * <!-- @formatter:on -->
     *
     * @param <I> the language-defined instruction type
     * @param cfg the unchanged CFG to verify
     * @param unitName the unit name rendered as code in each diagnostic
     * @param diagnostics the open collector receiving diagnostics
     * @return the number of diagnostics reported
     * @throws NullPointerException if an argument is {@code null}
     * @throws ConcurrentModificationException if the CFG changes during verification
     * @throws IllegalStateException if {@code diagnostics} is finished
     */
    public static <I> int report(@NotNull final Cfg<I> cfg,
            @NotNull final String unitName,
            @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(unitName, "unitName");
        Objects.requireNonNull(diagnostics, "diagnostics");
        return report(verify(cfg), unitName, diagnostics);
    }

    /**
     * Reports an already computed problem list without verifying the CFG again.
     *
     * <p>Each problem becomes one {@code AN0550} bug diagnostic with no source span. List order is preserved.
     *
     * @param problems the ordered problems to report
     * @param unitName the unit name rendered as code in each diagnostic
     * @param diagnostics the open collector receiving diagnostics
     * @return the number of diagnostics reported
     * @throws NullPointerException if an argument or problem is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished
     */
    public static int report(@NotNull final List<CfgProblem> problems,
            @NotNull final String unitName,
            @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(problems, "problems");
        Objects.requireNonNull(unitName, "unitName");
        Objects.requireNonNull(diagnostics, "diagnostics");
        int count = 0;
        for (final CfgProblem problem : problems) {
            final CfgProblem checked = Objects.requireNonNull(problem, "problem");
            diagnostics.report(
                    IrCodes.INVALID_IR,
                    null,
                    Arg.code("unit", unitName),
                    Arg.text("problem", checked.render()));
            count++;
        }
        return count;
    }

    /**
     * Verifies one value occurrence and appends at most one problem for that occurrence.
     *
     * @param <I> the language-defined instruction type
     * @param cfg the CFG being verified
     * @param value the used value identifier
     * @param usingBlock the block containing the occurrence
     * @param usingInstruction the instruction containing the occurrence
     * @param instructionPositions program-order positions indexed by instruction id
     * @param dominators the forward dominator result for the unchanged graph
     * @param reportedAliases deduplication flags indexed by value id
     * @param problems the ordered mutable result list
     */
    private static <I> void verifyUse(@NotNull final Cfg<I> cfg,
            @NotNull final ValueId value,
            @NotNull final BlockId usingBlock,
            @NotNull final InstId usingInstruction,
            @NotNull final int[] instructionPositions,
            @NotNull final Dominators dominators,
            @NotNull final boolean[] reportedAliases,
            @NotNull final List<CfgProblem> problems) {
        if (value.index() >= cfg.valueCapacity()) {
            problems.add(new CfgProblem(
                    CfgProblem.Kind.UNDEFINED_VALUE,
                    usingBlock,
                    usingInstruction,
                    value + " was never defined"));
            return;
        }
        if (!cfg.isDefined(value)) {
            problems.add(new CfgProblem(
                    CfgProblem.Kind.REMOVED_VALUE_USED,
                    usingBlock,
                    usingInstruction,
                    value + " was removed"));
            return;
        }
        final ValueId resolved = cfg.resolve(value);
        if (!resolved.equals(value)) {
            if (!reportedAliases[value.index()]) {
                reportedAliases[value.index()] = true;
                problems.add(new CfgProblem(
                        CfgProblem.Kind.UNCOMPACTED_ALIAS,
                        usingBlock,
                        usingInstruction,
                        value + " is aliased to " + resolved));
            }
            return;
        }
        if (!dominators.isReachable(usingBlock.index())) {
            return;
        }
        final ValueDef definition = cfg.definition(resolved);
        final boolean dominates;
        if (definition instanceof ValueDef.Parameter parameter) {
            dominates = dominators.dominates(parameter.block().index(), usingBlock.index());
        } else {
            final ValueDef.Result result = (ValueDef.Result) definition;
            final BlockId definingBlock = cfg.blockOf(result.instruction());
            if (definingBlock.equals(usingBlock)) {
                dominates = instructionPositions[result.instruction().index()]
                        < instructionPositions[usingInstruction.index()];
            } else {
                dominates = dominators.dominates(definingBlock.index(), usingBlock.index());
            }
        }
        if (!dominates) {
            problems.add(new CfgProblem(
                    CfgProblem.Kind.USE_NOT_DOMINATED,
                    usingBlock,
                    usingInstruction,
                    value + " is not defined on every path to this use"));
        }
    }

    /**
     * Rejects a version change observed across one read-only algorithm.
     *
     * @param cfg the CFG whose version is checked
     * @param expectedVersion the version captured before the algorithm
     * @param operation the operation named in the exception
     * @throws ConcurrentModificationException if the version differs
     */
    private static void requireUnchanged(@NotNull final Cfg<?> cfg,
            final long expectedVersion,
            @NotNull final String operation) {
        if (cfg.version() != expectedVersion) {
            throw new ConcurrentModificationException("CFG changed during " + operation + ": " + cfg);
        }
    }
}

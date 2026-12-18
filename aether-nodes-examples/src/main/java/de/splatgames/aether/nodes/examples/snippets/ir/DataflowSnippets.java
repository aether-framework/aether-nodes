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

package de.splatgames.aether.nodes.examples.snippets.ir;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.dataflow.DataflowAnalysis;
import de.splatgames.aether.nodes.ir.dataflow.DataflowOptions;
import de.splatgames.aether.nodes.ir.dataflow.DataflowResult;
import de.splatgames.aether.nodes.ir.dataflow.DataflowSolver;
import de.splatgames.aether.nodes.ir.dataflow.DenseBits;
import de.splatgames.aether.nodes.ir.dataflow.Direction;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete dataflow examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DataflowSnippets {

    /**
     * Stateless instruction adapter shared by all examples.
     */
    @NotNull
    private static final DemoInstructions INSTRUCTIONS = new DemoInstructions();

    /**
     * Prevents construction of the snippet container.
     */
    private DataflowSnippets() {
    }

    /**
     * Applies persistent dense-set operations.
     *
     * @return {@code DenseBits[cardinality=2, bits={3, 5}]}
     */
    @NotNull
    public static String denseBits() {
        // @formatter:off
        // @start region="denseBits"
        final DenseBits live = DenseBits.of(1, 3).with(5).minus(DenseBits.of(1));
        return live.toString();
        // @end
        // @formatter:on
    }

    /**
     * Defines backward liveness and reads the live-in state of one return.
     *
     * @return {@code 1}
     */
    public static int dataflowLiveness() {
        // @formatter:off
        // @start region="dataflowLiveness"
        final DataflowAnalysis<DemoInst, DenseBits> liveness = new DataflowAnalysis<>() {
            @NotNull
            @Override
            public String name() {
                return "liveness";
            }

            @NotNull
            @Override
            public Direction direction() {
                return Direction.BACKWARD;
            }

            @NotNull
            @Override
            public DenseBits bottom() {
                return DenseBits.empty();
            }

            @NotNull
            @Override
            public DenseBits boundary() {
                return DenseBits.empty();
            }

            @NotNull
            @Override
            public DenseBits join(@NotNull final DenseBits left, @NotNull final DenseBits right) {
                return left.union(right);
            }

            @NotNull
            @Override
            public DenseBits transfer(@NotNull final Cfg<DemoInst> cfg,
                    @NotNull final InstId instruction,
                    @NotNull final DenseBits state) {
                DenseBits live = state;
                for (final ValueId result : cfg.results(instruction)) {
                    live = live.without(result.index());
                }
                for (final ValueId operand : cfg.instructionSet().operands(cfg.instruction(instruction))) {
                    live = live.with(operand.index());
                }
                return live;
            }

            @NotNull
            @Override
            public DenseBits atBlockStart(@NotNull final Cfg<DemoInst> cfg,
                    @NotNull final BlockId block,
                    @NotNull final DenseBits state) {
                DenseBits live = state;
                for (final ValueId parameter : cfg.parameters(block)) {
                    live = live.without(parameter.index());
                }
                return live;
            }
        };
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final ValueId parameter = cfg.addParameter(cfg.entry());
        final InstId returned = cfg.append(cfg.entry(), new DemoInst.Return(parameter));
        final DataflowOptions options = DataflowOptions.defaults().withInstructionStates(true);
        return DataflowSolver.solve(cfg, liveness, options).beforeInstruction(returned).cardinality();
        // @end
        // @formatter:on
    }

    /**
     * Solves a compact forward constant analysis.
     *
     * @return {@code 42}
     */
    public static int dataflowConstants() {
        // @formatter:off
        // @start region="dataflowConstants"
        final DataflowAnalysis<DemoInst, Integer> constants = new DataflowAnalysis<>() {
            @NotNull
            @Override
            public String name() {
                return "constants";
            }

            @NotNull
            @Override
            public Direction direction() {
                return Direction.FORWARD;
            }

            @NotNull
            @Override
            public Integer bottom() {
                return Integer.MIN_VALUE;
            }

            @NotNull
            @Override
            public Integer boundary() {
                return Integer.MIN_VALUE;
            }

            @NotNull
            @Override
            public Integer join(@NotNull final Integer left, @NotNull final Integer right) {
                return left.equals(right) ? left : Integer.MIN_VALUE;
            }

            @NotNull
            @Override
            public Integer transfer(@NotNull final Cfg<DemoInst> cfg,
                    @NotNull final InstId instruction,
                    @NotNull final Integer state) {
                return cfg.instruction(instruction) instanceof DemoInst.Literal literal
                        ? Math.toIntExact(literal.value())
                        : state;
            }
        };
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(42)));
        cfg.append(cfg.entry(), new DemoInst.Return(value));
        return DataflowSolver.solve(cfg, constants).atBlockEnd(cfg.entry());
        // @end
        // @formatter:on
    }

    /**
     * Reports a deliberately visit-limited fixpoint.
     *
     * @return {@code true}
     */
    public static boolean dataflowNotConverged() {
        // @formatter:off
        // @start region="dataflowNotConverged"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(cfg.entry(), List.of())));
        final DataflowAnalysis<DemoInst, Integer> counter = new DataflowAnalysis<>() {
            @NotNull
            @Override
            public String name() {
                return "counter";
            }

            @NotNull
            @Override
            public Direction direction() {
                return Direction.FORWARD;
            }

            @NotNull
            @Override
            public Integer bottom() {
                return 0;
            }

            @NotNull
            @Override
            public Integer boundary() {
                return 0;
            }

            @NotNull
            @Override
            public Integer join(@NotNull final Integer left, @NotNull final Integer right) {
                return Math.max(left, right);
            }

            @NotNull
            @Override
            public Integer transfer(@NotNull final Cfg<DemoInst> graph,
                    @NotNull final InstId instruction,
                    @NotNull final Integer state) {
                return state + 1;
            }
        };
        final DataflowResult<Integer> result = DataflowSolver.solve(
                cfg,
                counter,
                DataflowOptions.defaults().withMaxBlockVisits(3));
        final Diagnostics diagnostics = Diagnostics.create();
        final boolean reported = result.reportIfNotConverged(diagnostics, "counter", "demo");
        diagnostics.finish();
        return reported;
        // @end
        // @formatter:on
    }
}

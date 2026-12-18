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

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgProblem;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import de.splatgames.aether.nodes.ir.graph.StronglyConnectedComponents;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Generates small deterministic verified CFGs with a stable irreducible subset.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RandomCfgs {

    /**
     * Prevents construction of the generator utility.
     */
    private RandomCfgs() {
    }

    /**
     * Generates a verified graph from one seed.
     *
     * <p>Seeds produce two to eight blocks with return, jump, branch and switch terminators. Block zero is never a
     * branch target. Every operand and call argument is defined in its source block, so SSA dominance holds without
     * filtering generated cases.
     *
     * @param seed the deterministic seed
     * @return a complete verified CFG
     * @throws AssertionError if the generator produces an invalid CFG
     */
    @NotNull
    static Cfg<StructInst> of(final long seed) {
        final SplittableRandom random = new SplittableRandom(seed);
        final int blockCount = 2 + random.nextInt(7);
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId[] blocks = new BlockId[blockCount];
        blocks[0] = cfg.entry();
        for (int index = 1; index < blockCount; index++) {
            blocks[index] = cfg.addBlock();
        }
        final ArrayList<List<ValueId>> available = new ArrayList<>(blockCount);
        for (int index = 0; index < blockCount; index++) {
            final ArrayList<ValueId> values = new ArrayList<>();
            final int parameterCount = index == 0 ? 0 : random.nextInt(3);
            for (int parameter = 0; parameter < parameterCount; parameter++) {
                values.add(cfg.addParameter(blocks[index]));
            }
            available.add(values);
        }
        for (int index = 0; index < blockCount; index++) {
            final ArrayList<ValueId> values = new ArrayList<>(available.get(index));
            values.add(cfg.result(cfg.append(blocks[index], new StructInst.Const(random.nextLong(-5, 6)))));
            values.add(cfg.result(cfg.append(blocks[index], new StructInst.Const(random.nextLong(-5, 6)))));
            if (random.nextBoolean()) {
                values.add(cfg.result(cfg.append(
                        blocks[index],
                        new StructInst.Add(values.get(values.size() - 2), values.getLast()))));
            }
            available.set(index, List.copyOf(values));
        }
        for (int index = 0; index < blockCount; index++) {
            final int choice = random.nextInt(100);
            if (choice < 20) {
                cfg.append(blocks[index], new StructInst.Return(randomValue(random, available.get(index))));
            } else if (choice < 50) {
                cfg.append(blocks[index], new StructInst.Jump(randomCall(random, cfg, blocks, available.get(index))));
            } else if (choice < 80) {
                cfg.append(blocks[index], new StructInst.Branch(
                        randomValue(random, available.get(index)),
                        randomCall(random, cfg, blocks, available.get(index)),
                        randomCall(random, cfg, blocks, available.get(index))));
            } else {
                final int targets = 3 + random.nextInt(2);
                final ArrayList<BlockCall> calls = new ArrayList<>(targets);
                for (int target = 0; target < targets; target++) {
                    calls.add(randomCall(random, cfg, blocks, available.get(index)));
                }
                cfg.append(blocks[index], new StructInst.Switch(
                        randomValue(random, available.get(index)),
                        calls));
            }
        }
        final List<CfgProblem> problems = CfgVerifier.verify(cfg);
        if (!problems.isEmpty()) {
            throw new AssertionError("generated invalid CFG: " + problems);
        }
        return cfg;
    }

    /**
     * Hashes arbitrary fuzzer bytes into a deterministic generator seed.
     *
     * @param bytes the fuzzer-provided bytes
     * @return a complete verified CFG
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    static Cfg<StructInst> fromBytes(@NotNull final byte[] bytes) {
        long seed = 0xcbf29ce484222325L;
        for (final byte value : bytes) {
            seed ^= Byte.toUnsignedLong(value);
            seed *= 0x100000001b3L;
        }
        return of(seed);
    }

    /**
     * Reports whether the entry-reachable graph contains a multi-entry strongly connected component.
     *
     * @param cfg the verified CFG to inspect
     * @return {@code true} for irreducible control flow
     */
    static boolean isIrreducible(@NotNull final Cfg<StructInst> cfg) {
        final GraphOrder order = GraphOrder.of(cfg.asGraph());
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(cfg.asGraph());
        for (int component = 0; component < components.componentCount(); component++) {
            if (components.isTrivial(component)) {
                continue;
            }
            final int[] members = components.members(component);
            final boolean[] inside = new boolean[cfg.blockCapacity()];
            boolean reachable = false;
            for (final int member : members) {
                inside[member] = true;
                reachable |= order.isReachable(member);
            }
            if (!reachable) {
                continue;
            }
            int entries = 0;
            for (final int member : members) {
                boolean isEntry = false;
                for (final de.splatgames.aether.nodes.ir.cfg.Edge edge :
                        cfg.predecessors(new BlockId(member))) {
                    if (!inside[edge.from().index()] && order.isReachable(edge.from().index())) {
                        isEntry = true;
                        break;
                    }
                }
                if (isEntry) {
                    entries++;
                }
            }
            if (entries >= 2) {
                return true;
            }
        }
        return false;
    }

    /**
     * Chooses one source-local value.
     *
     * @param random the deterministic generator
     * @param values the non-empty source-local values
     * @return one value from the list
     */
    @NotNull
    private static ValueId randomValue(@NotNull final SplittableRandom random,
            @NotNull final List<ValueId> values) {
        return values.get(random.nextInt(values.size()));
    }

    /**
     * Builds one call to a non-entry block with correctly sized source-local arguments.
     *
     * @param random the deterministic generator
     * @param cfg the graph whose target parameters determine arity
     * @param blocks all blocks in index order
     * @param values non-empty values defined in the source block
     * @return the compatible block call
     */
    @NotNull
    private static BlockCall randomCall(@NotNull final SplittableRandom random,
            @NotNull final Cfg<StructInst> cfg,
            @NotNull final BlockId[] blocks,
            @NotNull final List<ValueId> values) {
        final BlockId target = blocks[1 + random.nextInt(blocks.length - 1)];
        final int argumentCount = cfg.parameters(target).size();
        final ArrayList<ValueId> arguments = new ArrayList<>(argumentCount);
        for (int position = 0; position < argumentCount; position++) {
            arguments.add(randomValue(random, values));
        }
        return new BlockCall(target, arguments);
    }
}

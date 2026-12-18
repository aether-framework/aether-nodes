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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgProblem;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Generates deterministic verified CFGs for differential structuring tests.
 *
 * <p>This intentionally mirrors the IR module's test-only {@code RandomCfgs}. The examples module cannot import that
 * helper and uses a different instruction set, so the small generator is duplicated here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlowCfgs {

    /**
     * Prevents construction of the generator.
     */
    private FlowCfgs() {
    }

    /**
     * Generates one graph whose values never escape their defining block except as block-call arguments.
     *
     * @param seed deterministic random seed
     * @return new verified mutable CFG
     */
    @NotNull
    static Cfg<SsaLoop.Inst> of(final long seed) {
        final SplittableRandom random = new SplittableRandom(seed);
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final int blockCount = 2 + random.nextInt(9);
        final List<BlockId> blocks = new ArrayList<>(blockCount);
        blocks.add(cfg.entry());
        for (int index = 1; index < blockCount; index++) {
            blocks.add(cfg.addBlock());
        }
        final List<List<ValueId>> parameters = new ArrayList<>(blockCount);
        for (int blockIndex = 0; blockIndex < blockCount; blockIndex++) {
            final int count = blockIndex == 0 ? 2 : random.nextInt(3);
            final List<ValueId> values = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                values.add(cfg.addParameter(blocks.get(blockIndex)));
            }
            parameters.add(List.copyOf(values));
        }
        for (int blockIndex = 0; blockIndex < blockCount; blockIndex++) {
            final BlockId block = blocks.get(blockIndex);
            final List<ValueId> values = new ArrayList<>(parameters.get(blockIndex));
            final long constant = random.nextInt(8) == 0
                    ? 4_294_967_296L + random.nextLong(0L, 3L)
                    : random.nextLong(-5L, 6L);
            values.add(cfg.result(cfg.append(block, new SsaLoop.Const(constant))));
            final int operationCount = random.nextInt(3);
            for (int index = 0; index < operationCount; index++) {
                final ValueId left = choose(random, values);
                final ValueId right = choose(random, values);
                final SsaLoop.Inst instruction = random.nextBoolean()
                        ? new SsaLoop.Add(left, right)
                        : new SsaLoop.Less(left, right);
                values.add(cfg.result(cfg.append(block, instruction)));
            }
            final int choice = random.nextInt(100);
            if (choice < 20) {
                cfg.append(block, new SsaLoop.Return(choose(random, values)));
            } else if (choice < 45) {
                cfg.append(block, new SsaLoop.Jump(call(random, blocks, parameters, values)));
            } else if (choice < 80) {
                cfg.append(block, new SsaLoop.Branch(
                        choose(random, values),
                        call(random, blocks, parameters, values),
                        call(random, blocks, parameters, values)));
            } else {
                final int targetCount = 2 + random.nextInt(3);
                final List<BlockCall> targets = new ArrayList<>(targetCount);
                for (int index = 0; index < targetCount; index++) {
                    targets.add(call(random, blocks, parameters, values));
                }
                cfg.append(block, new SsaLoop.Switch(choose(random, values), targets));
            }
        }
        final List<CfgProblem> problems = CfgVerifier.verify(cfg);
        if (!problems.isEmpty()) {
            throw new AssertionError("generated invalid CFG for seed " + seed + ": " + problems);
        }
        return cfg;
    }

    /**
     * Creates a target call to a non-entry block with correctly shaped arguments.
     *
     * @param random deterministic source
     * @param blocks all CFG blocks
     * @param parameters block parameters by block index
     * @param values values available in the source block
     * @return new compatible block call
     */
    @NotNull
    private static BlockCall call(@NotNull final SplittableRandom random, @NotNull final List<BlockId> blocks,
                                  @NotNull final List<List<ValueId>> parameters,
                                  @NotNull final List<ValueId> values) {
        final int targetIndex = 1 + random.nextInt(blocks.size() - 1);
        final List<ValueId> arguments = new ArrayList<>(parameters.get(targetIndex).size());
        for (int index = 0; index < parameters.get(targetIndex).size(); index++) {
            arguments.add(choose(random, values));
        }
        return new BlockCall(blocks.get(targetIndex), arguments);
    }

    /**
     * Selects one available value.
     *
     * @param random deterministic source
     * @param values nonempty value list
     * @return selected value
     */
    @NotNull
    private static ValueId choose(@NotNull final SplittableRandom random, @NotNull final List<ValueId> values) {
        return values.get(random.nextInt(values.size()));
    }
}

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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Builds deterministic CFG shapes shared by dataflow tests and fuzz seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DfPrograms {

    /**
     * Prevents construction of the fixture container.
     */
    private DfPrograms() {
    }

    /**
     * Builds a four-block diamond whose join has one parameter.
     *
     * @return a closed structurally valid CFG
     */
    @NotNull
    static Cfg<DfInst> diamond() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId joined = cfg.addParameter(join);
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        final ValueId leftValue = cfg.result(cfg.append(left, new DfInst.Const(10)));
        cfg.append(left, new DfInst.Jump(new BlockCall(join, List.of(leftValue))));
        final ValueId rightValue = cfg.result(cfg.append(right, new DfInst.Const(20)));
        cfg.append(right, new DfInst.Jump(new BlockCall(join, List.of(rightValue))));
        cfg.append(join, new DfInst.Return(joined));
        return cfg;
    }

    /**
     * Builds a single-header counting loop with one loop-carried parameter.
     *
     * @return a closed structurally valid CFG
     */
    @NotNull
    static Cfg<DfInst> loop() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId carried = cfg.addParameter(header);
        final ValueId returned = cfg.addParameter(exit);
        final ValueId zero = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(0)));
        final ValueId one = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Jump(new BlockCall(header, List.of(zero))));
        cfg.append(header, new DfInst.Branch(
                carried,
                new BlockCall(body, List.of()),
                new BlockCall(exit, List.of(carried))));
        final ValueId next = cfg.result(cfg.append(body, new DfInst.Add(carried, one)));
        cfg.append(body, new DfInst.Jump(new BlockCall(header, List.of(next))));
        cfg.append(exit, new DfInst.Return(returned));
        return cfg;
    }

    /**
     * Builds two nested back edges around one shared body.
     *
     * @return a closed CFG with an outer and inner loop header
     */
    @NotNull
    static Cfg<DfInst> nestedLoop() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId outer = cfg.addBlock();
        final BlockId inner = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Jump(new BlockCall(outer, List.of())));
        cfg.append(outer, new DfInst.Branch(
                condition,
                new BlockCall(inner, List.of()),
                new BlockCall(exit, List.of())));
        cfg.append(inner, new DfInst.Branch(
                condition,
                new BlockCall(body, List.of()),
                new BlockCall(outer, List.of())));
        cfg.append(body, new DfInst.Jump(new BlockCall(inner, List.of())));
        cfg.append(exit, new DfInst.Return(condition));
        return cfg;
    }

    /**
     * Builds an irreducible two-entry cycle.
     *
     * @return a closed CFG with two edges entering the cycle
     */
    @NotNull
    static Cfg<DfInst> irreducible() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Branch(
                condition,
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of())));
        cfg.append(first, new DfInst.Jump(new BlockCall(second, List.of())));
        cfg.append(second, new DfInst.Branch(
                condition,
                new BlockCall(first, List.of()),
                new BlockCall(exit, List.of())));
        cfg.append(exit, new DfInst.Return(condition));
        return cfg;
    }

    /**
     * Builds a graph whose entry has a self-edge and an exit edge.
     *
     * @return a closed CFG with a back edge into the entry
     */
    @NotNull
    static Cfg<DfInst> selfLoop() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId exit = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Branch(
                condition,
                new BlockCall(cfg.entry(), List.of()),
                new BlockCall(exit, List.of())));
        cfg.append(exit, new DfInst.Return(condition));
        return cfg;
    }

    /**
     * Builds a live entry whose terminator names a block removed before installation.
     *
     * @return a structurally invalid but graph-traversable CFG
     */
    @NotNull
    static Cfg<DfInst> deadTarget() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId removed = cfg.addBlock();
        cfg.removeBlock(removed);
        cfg.append(cfg.entry(), new DfInst.Const(1));
        cfg.append(cfg.entry(), new DfInst.Jump(new BlockCall(removed, List.of())));
        return cfg;
    }

    /**
     * Builds an entry block with no terminator.
     *
     * @return an open one-block CFG
     */
    @NotNull
    static Cfg<DfInst> open() {
        return Cfg.create(DfInsts.INSTANCE);
    }

    /**
     * Builds two parallel branch arms targeting one parameterized block.
     *
     * @return a closed CFG with distinct successor indices for one target
     */
    @NotNull
    static Cfg<DfInst> parallelEdges() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId join = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(join);
        final ValueId first = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        final ValueId second = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(2)));
        cfg.append(cfg.entry(), new DfInst.Branch(
                first,
                new BlockCall(join, List.of(first)),
                new BlockCall(join, List.of(second))));
        cfg.append(join, new DfInst.Return(parameter));
        return cfg;
    }

    /**
     * Builds a chain with exactly the requested positive number of blocks.
     *
     * @param blockCount the positive block count
     * @return a closed linear CFG
     * @throws IllegalArgumentException if {@code blockCount} is less than one
     */
    @NotNull
    static Cfg<DfInst> linear(final int blockCount) {
        if (blockCount < 1) {
            throw new IllegalArgumentException("blockCount must be at least 1: " + blockCount);
        }
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        BlockId current = cfg.entry();
        for (int index = 1; index < blockCount; index++) {
            final BlockId next = cfg.addBlock();
            cfg.append(current, new DfInst.Jump(new BlockCall(next, List.of())));
            current = next;
        }
        cfg.append(current, new DfInst.Return(value));
        return cfg;
    }
}

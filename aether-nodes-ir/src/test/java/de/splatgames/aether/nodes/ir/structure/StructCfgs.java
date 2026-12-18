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
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Builds deterministic valid CFG fixtures covering structured and irreducible control shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructCfgs {

    /**
     * Prevents construction of the fixture utility.
     */
    private StructCfgs() {
    }

    /**
     * Builds one block that returns the constant forty-two.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> singleBlock() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final ValueId value = constant(cfg, cfg.entry(), 42);
        cfg.append(cfg.entry(), new StructInst.Return(value));
        return cfg;
    }

    /**
     * Builds an if/else whose two arms pass distinct values to one join.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> ifElseJoin() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId whenTrue = cfg.addBlock();
        final BlockId whenFalse = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId joined = cfg.addParameter(join);
        final ValueId condition = constant(cfg, cfg.entry(), 1);
        cfg.append(cfg.entry(), new StructInst.Branch(
                condition,
                call(whenTrue),
                call(whenFalse)));
        final ValueId trueValue = constant(cfg, whenTrue, 10);
        cfg.append(whenTrue, new StructInst.Jump(call(join, trueValue)));
        final ValueId falseValue = constant(cfg, whenFalse, 20);
        cfg.append(whenFalse, new StructInst.Jump(call(join, falseValue)));
        final ValueId one = constant(cfg, join, 1);
        final ValueId result = cfg.result(cfg.append(join, new StructInst.Add(joined, one)));
        cfg.append(join, new StructInst.Return(result));
        return cfg;
    }

    /**
     * Builds a counting loop with a parameter and an exit value.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> whileLoop() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId current = cfg.addParameter(header);
        final ValueId answer = cfg.addParameter(exit);
        final ValueId zero = constant(cfg, cfg.entry(), 0);
        cfg.append(cfg.entry(), new StructInst.Jump(call(header, zero)));
        final ValueId limit = constant(cfg, header, 3);
        final ValueId condition = cfg.result(cfg.append(header, new StructInst.Less(current, limit)));
        cfg.append(header, new StructInst.Branch(condition, call(body), call(exit, current)));
        final ValueId one = constant(cfg, body, 1);
        final ValueId next = cfg.result(cfg.append(body, new StructInst.Add(current, one)));
        cfg.append(body, new StructInst.Jump(call(header, next)));
        final ValueId identity = constant(cfg, exit, 0);
        final ValueId returned = cfg.result(cfg.append(exit, new StructInst.Add(answer, identity)));
        cfg.append(exit, new StructInst.Return(returned));
        return cfg;
    }

    /**
     * Builds a loop with one continuing arm and one early exit arm.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> loopWithBreakAndContinue() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId current = cfg.addParameter(header);
        final ValueId answer = cfg.addParameter(exit);
        final ValueId zero = constant(cfg, cfg.entry(), 0);
        cfg.append(cfg.entry(), new StructInst.Jump(call(header, zero)));
        final ValueId limit = constant(cfg, header, 5);
        final ValueId keepGoing = cfg.result(cfg.append(header, new StructInst.Less(current, limit)));
        cfg.append(header, new StructInst.Branch(keepGoing, call(body), call(exit, current)));
        final ValueId one = constant(cfg, body, 1);
        final ValueId next = cfg.result(cfg.append(body, new StructInst.Add(current, one)));
        final ValueId breakAt = constant(cfg, body, 3);
        final ValueId continueLoop = cfg.result(cfg.append(body, new StructInst.Less(next, breakAt)));
        cfg.append(body, new StructInst.Branch(
                continueLoop,
                call(header, next),
                call(exit, next)));
        final ValueId identity = constant(cfg, exit, 0);
        final ValueId returned = cfg.result(cfg.append(exit, new StructInst.Add(answer, identity)));
        cfg.append(exit, new StructInst.Return(returned));
        return cfg;
    }

    /**
     * Builds a four-way switch whose targets return distinct constants.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> switchFour() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final BlockId third = cfg.addBlock();
        final BlockId fourth = cfg.addBlock();
        final ValueId selector = constant(cfg, cfg.entry(), 2);
        cfg.append(cfg.entry(), new StructInst.Switch(
                selector,
                List.of(call(first), call(second), call(third), call(fourth))));
        appendConstantReturn(cfg, first, 10);
        appendConstantReturn(cfg, second, 20);
        appendConstantReturn(cfg, third, 30);
        appendConstantReturn(cfg, fourth, 40);
        return cfg;
    }

    /**
     * Builds a switch whose duplicate target occurrences pass distinct block arguments.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> switchWithArguments() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId join = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(join);
        final ValueId selector = constant(cfg, cfg.entry(), 1);
        final ValueId first = constant(cfg, cfg.entry(), 10);
        final ValueId second = constant(cfg, cfg.entry(), 20);
        final ValueId third = constant(cfg, cfg.entry(), 30);
        cfg.append(cfg.entry(), new StructInst.Switch(
                selector,
                List.of(call(join, first), call(join, second), call(join, third))));
        final ValueId identity = constant(cfg, join, 0);
        final ValueId result = cfg.result(cfg.append(join, new StructInst.Add(parameter, identity)));
        cfg.append(join, new StructInst.Return(result));
        return cfg;
    }

    /**
     * Builds the canonical two-entry, two-node irreducible cycle.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> irreducibleDiamond() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final ValueId condition = constant(cfg, cfg.entry(), 1);
        cfg.append(cfg.entry(), new StructInst.Branch(condition, call(left), call(right)));
        constant(cfg, left, 11);
        cfg.append(left, new StructInst.Jump(call(right)));
        constant(cfg, right, 22);
        cfg.append(right, new StructInst.Jump(call(left)));
        return cfg;
    }

    /**
     * Builds two interacting multi-entry cycles for nested-region coverage.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> nestedIrreducible() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId a = cfg.addBlock();
        final BlockId b = cfg.addBlock();
        final BlockId c = cfg.addBlock();
        final BlockId d = cfg.addBlock();
        final ValueId rootCondition = constant(cfg, cfg.entry(), 1);
        cfg.append(cfg.entry(), new StructInst.Branch(rootCondition, call(a), call(c)));
        final ValueId aCondition = constant(cfg, a, 1);
        cfg.append(a, new StructInst.Branch(aCondition, call(b), call(c)));
        final ValueId bCondition = constant(cfg, b, 1);
        cfg.append(b, new StructInst.Branch(bCondition, call(a), call(d)));
        final ValueId cCondition = constant(cfg, c, 1);
        cfg.append(c, new StructInst.Branch(cCondition, call(d), call(a)));
        final ValueId dCondition = constant(cfg, d, 1);
        cfg.append(d, new StructInst.Branch(dCondition, call(c), call(b)));
        return cfg;
    }

    /**
     * Builds a self loop whose back edge swaps two block parameters.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> selfLoopWithSwap() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId loop = cfg.addBlock();
        final ValueId left = cfg.addParameter(loop);
        final ValueId right = cfg.addParameter(loop);
        final ValueId first = constant(cfg, cfg.entry(), 1);
        final ValueId second = constant(cfg, cfg.entry(), 2);
        cfg.append(cfg.entry(), new StructInst.Jump(call(loop, first, second)));
        cfg.append(loop, new StructInst.Add(left, right));
        cfg.append(loop, new StructInst.Jump(call(loop, right, left)));
        return cfg;
    }

    /**
     * Builds a merge-heavy ladder whose structured depth is linear in block count.
     *
     * @param blocks the number of blocks, at least three
     * @return the complete CFG
     * @throws IllegalArgumentException if {@code blocks} is less than three
     */
    @NotNull
    static Cfg<StructInst> ladder(final int blocks) {
        if (blocks < 3) {
            throw new IllegalArgumentException("blocks must be at least 3: " + blocks);
        }
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId[] ids = new BlockId[blocks];
        ids[0] = cfg.entry();
        for (int index = 1; index < blocks; index++) {
            ids[index] = cfg.addBlock();
        }
        for (int index = 0; index < blocks - 3; index++) {
            final ValueId condition = constant(cfg, ids[index], index & 1);
            cfg.append(ids[index], new StructInst.Branch(
                    condition,
                    call(ids[index + 1]),
                    call(ids[index + 2])));
        }
        constant(cfg, ids[blocks - 3], blocks - 3L);
        cfg.append(ids[blocks - 3], new StructInst.Jump(call(ids[blocks - 2])));
        constant(cfg, ids[blocks - 2], blocks - 2L);
        cfg.append(ids[blocks - 2], new StructInst.Jump(call(ids[blocks - 1])));
        appendConstantReturn(cfg, ids[blocks - 1], blocks - 1L);
        return cfg;
    }

    /**
     * Builds one reachable return and one unreachable but valid return block.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> unreachableBlock() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId unreachable = cfg.addBlock();
        appendConstantReturn(cfg, cfg.entry(), 1);
        appendConstantReturn(cfg, unreachable, 2);
        return cfg;
    }

    /**
     * Builds a branch whose two successor occurrences name the same target.
     *
     * @return the complete CFG
     */
    @NotNull
    static Cfg<StructInst> duplicateSuccessor() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId exit = cfg.addBlock();
        final ValueId condition = constant(cfg, cfg.entry(), 1);
        cfg.append(cfg.entry(), new StructInst.Branch(condition, call(exit), call(exit)));
        appendConstantReturn(cfg, exit, 7);
        return cfg;
    }

    /**
     * Appends a constant and returns its sole result.
     *
     * @param cfg the CFG to mutate
     * @param block the receiving block
     * @param value the constant payload
     * @return the produced value id
     */
    @NotNull
    private static ValueId constant(@NotNull final Cfg<StructInst> cfg,
            @NotNull final BlockId block,
            final long value) {
        return cfg.result(cfg.append(block, new StructInst.Const(value)));
    }

    /**
     * Appends a constant followed by a return.
     *
     * @param cfg the CFG to mutate
     * @param block the receiving block
     * @param value the returned constant
     */
    private static void appendConstantReturn(@NotNull final Cfg<StructInst> cfg,
            @NotNull final BlockId block,
            final long value) {
        final ValueId result = constant(cfg, block, value);
        cfg.append(block, new StructInst.Return(result));
    }

    /**
     * Builds a block call without arguments.
     *
     * @param target the target block
     * @return the call value
     */
    @NotNull
    private static BlockCall call(@NotNull final BlockId target) {
        return new BlockCall(target, List.of());
    }

    /**
     * Builds a block call with ordered arguments.
     *
     * @param target the target block
     * @param arguments ordered argument values
     * @return the call value
     */
    @NotNull
    private static BlockCall call(@NotNull final BlockId target,
            @NotNull final ValueId... arguments) {
        return new BlockCall(target, List.of(arguments));
    }
}

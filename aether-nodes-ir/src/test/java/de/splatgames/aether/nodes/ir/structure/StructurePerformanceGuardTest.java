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
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.tree.Traversal;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards large control shapes against accidental per-node edge scans.
 *
 * <p>The guard counts cancellation polls instead of timing ordinary work. Its poll ceiling deterministically detects
 * repeated scans that observe cancellation. The preemptive timeout only prevents a non-terminating test from hanging;
 * it intentionally does not claim to detect finite work that fails to poll. Individual scans choose their own bounded
 * checkpoints, so the guard makes no claim that every scan has the same polling cadence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructurePerformanceGuardTest {

    /**
     * Maximum cancellation polls permitted while structuring the deep loop nest.
     */
    private static final long MAX_CANCELLATION_POLLS = 400_000L;

    @Test
    @Tag("deep-nesting")
    @DisplayName("twenty-thousand-block ladder completes with the exact linear label count")
    void structuresWideLadder() {
        final Cfg<StructInst> cfg = StructCfgs.ladder(20_000);
        final StructuredFunction function = Structurer.structure(
                cfg,
                () -> new ValueId(cfg.valueCapacity()));
        assertThat(function.labelCount()).isEqualTo(19_997);
        assertThat(Traversal.over(StructuredFunction.shape()).size(function.root())).isEqualTo(119_987);
    }

    @Test
    @Tag("deep-nesting")
    @Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("forty-thousand-block nested loop chain avoids per-loop whole-graph scans")
    void structuresLargeLoopNest() {
        final Cfg<StructInst> cfg = loopNest(20_000);
        final AtomicLong polls = new AtomicLong();
        final Cancellation counting = () -> polls.incrementAndGet() >= MAX_CANCELLATION_POLLS;
        final StructuredFunction function = Structurer.structure(
                cfg,
                () -> new ValueId(cfg.valueCapacity()),
                StructureOptions.defaults().withCancellation(counting));
        assertThat(function.splitBlocks()).isZero();
        assertThat(Traversal.over(StructuredFunction.shape()).size(function.root())).isGreaterThan(40_000);
        // The structuring of this graph polls 296,506 times; dominator intersection along the 20,000-deep loop
        // nest dominates that count. One additional scan of the 40,002-block graph per loop adds about 500,000
        // polls, so the ceiling leaves room for small changes and still fails on that regression.
        assertThat(polls.get()).as("cancellation polls while structuring").isLessThan(MAX_CANCELLATION_POLLS);
    }

    /**
     * Builds properly nested reducible loops with distinct headers and tails.
     *
     * <p>Each tail can either repeat its matching header or leave to the next enclosing tail. The graph is reducible
     * and its dominator tree is as deep as the nesting, so the emitter opens one loop per nesting level.
     *
     * @param loops number of nested loops, at least one
     * @return a complete reducible CFG
     */
    @NotNull
    private static Cfg<StructInst> loopNest(final int loops) {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId[] headers = new BlockId[loops];
        final BlockId[] tails = new BlockId[loops];
        for (int index = 0; index < loops; index++) {
            headers[index] = cfg.addBlock();
        }
        for (int index = 0; index < loops; index++) {
            tails[index] = cfg.addBlock();
        }
        final BlockId exit = cfg.addBlock();
        final ValueId result = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(1)));
        cfg.append(cfg.entry(), new StructInst.Jump(new BlockCall(headers[0], List.of())));
        for (int index = 0; index < loops - 1; index++) {
            cfg.append(headers[index], new StructInst.Jump(new BlockCall(headers[index + 1], List.of())));
        }
        cfg.append(headers[loops - 1], new StructInst.Jump(new BlockCall(tails[loops - 1], List.of())));
        for (int index = loops - 1; index >= 0; index--) {
            final ValueId condition = cfg.result(cfg.append(tails[index], new StructInst.Const(index & 1)));
            final BlockId leave = index == 0 ? exit : tails[index - 1];
            cfg.append(tails[index], new StructInst.Branch(
                    condition,
                    new BlockCall(headers[index], List.of()),
                    new BlockCall(leave, List.of())));
        }
        cfg.append(exit, new StructInst.Return(result));
        return cfg;
    }
}

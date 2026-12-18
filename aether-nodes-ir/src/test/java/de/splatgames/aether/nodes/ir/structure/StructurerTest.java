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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ConcurrentModificationException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies structurer API contracts, misuse failures and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructurerTest {

    @Test
    @DisplayName("public overloads reject null arguments by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Cfg<StructInst> cfg = StructCfgs.singleBlock();
        final LocalAllocator locals = () -> new ValueId(cfg.valueCapacity());
        assertThatNullPointerException().isThrownBy(() -> Structurer.structure(null, locals)).withMessage("cfg");
        assertThatNullPointerException().isThrownBy(() -> Structurer.structure(cfg, null)).withMessage("locals");
        assertThatNullPointerException()
                .isThrownBy(() -> Structurer.structure(cfg, locals, null))
                .withMessage("options");
    }

    @Test
    @DisplayName("missing terminator is rejected with the first verifier rendering")
    void rejectsMissingTerminator() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final String problem = CfgVerifier.verify(cfg).getFirst().render();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Structurer.structure(cfg, () -> new ValueId(0)))
                .withMessage("cannot structure an invalid CFG: " + problem);
    }

    @Test
    @DisplayName("wrong block-call arity is rejected with the first verifier rendering")
    void rejectsWrongArgumentCount() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId target = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(target);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(1)));
        cfg.append(cfg.entry(), new StructInst.Jump(new BlockCall(target, List.of())));
        cfg.append(target, new StructInst.Return(parameter));
        final String problem = CfgVerifier.verify(cfg).getFirst().render();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Structurer.structure(cfg, () -> new ValueId(value.index() + 1)))
                .withMessage("cannot structure an invalid CFG: " + problem);
    }

    @Test
    @DisplayName("an entry predecessor is rejected with the first verifier rendering")
    void rejectsEntryPredecessor() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId body = cfg.addBlock();
        cfg.append(cfg.entry(), new StructInst.Const(1));
        cfg.append(cfg.entry(), new StructInst.Jump(new BlockCall(body, List.of())));
        cfg.append(body, new StructInst.Const(2));
        cfg.append(body, new StructInst.Jump(new BlockCall(cfg.entry(), List.of())));
        final String problem = CfgVerifier.verify(cfg).getFirst().render();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Structurer.structure(cfg, () -> new ValueId(cfg.valueCapacity())))
                .withMessage("cannot structure an invalid CFG: " + problem);
    }

    @Test
    @DisplayName("allocator values inside the CFG value space are rejected")
    void rejectsCfgValueFromAllocator() {
        final Cfg<StructInst> cfg = StructCfgs.irreducibleDiamond();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Structurer.structure(cfg, () -> new ValueId(0)))
                .withMessage("local allocator returned CFG value %0");
    }

    @Test
    @DisplayName("repeated allocator values are rejected")
    void rejectsRepeatedAllocatorValue() {
        final Cfg<StructInst> cfg = twoCycleMoves();
        final ValueId repeated = new ValueId(cfg.valueCapacity());
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Structurer.structure(cfg, () -> repeated))
                .withMessage("local allocator returned repeated value " + repeated);
    }

    @Test
    @DisplayName("null allocator values are rejected")
    void rejectsNullAllocatorValue() {
        final Cfg<StructInst> cfg = StructCfgs.irreducibleDiamond();
        assertThatNullPointerException()
                .isThrownBy(() -> Structurer.structure(cfg, () -> null))
                .withMessage("newLocal result");
    }

    @Test
    @DisplayName("allocator mutation of the CFG is reported as concurrent modification")
    void detectsAllocatorMutation() {
        final Cfg<StructInst> cfg = StructCfgs.irreducibleDiamond();
        assertThatThrownBy(() -> Structurer.structure(cfg, () -> cfg.addParameter(new BlockId(1))))
                .isInstanceOf(ConcurrentModificationException.class)
                .hasMessageContaining("local allocation");
    }

    @Test
    @DisplayName("cancellation requested before the call aborts before verification")
    void cancelsBeforeWork() {
        final Cfg<StructInst> cfg = StructCfgs.singleBlock();
        final StructureOptions options = StructureOptions.defaults().withCancellation(() -> true);
        assertThatThrownBy(() -> Structurer.structure(
                cfg,
                () -> new ValueId(cfg.valueCapacity()),
                options)).isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("cancellation requested during proportional work aborts without a result")
    void cancelsDuringWork() {
        final Cfg<StructInst> cfg = StructCfgs.ladder(200);
        final int[] polls = {0};
        final Cancellation cancellation = () -> ++polls[0] >= 3;
        final StructureOptions options = StructureOptions.defaults().withCancellation(cancellation);
        assertThatThrownBy(() -> Structurer.structure(
                cfg,
                () -> new ValueId(cfg.valueCapacity()),
                options)).isInstanceOf(CancelledException.class);
        assertThat(polls[0]).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("cancellation interrupts a large expanded-graph snapshot")
    void cancelsDuringExpandedGraphSnapshot() {
        final Cfg<StructInst> cfg = StructCfgs.ladder(10_000);
        final ExpandedGraph<StructInst> graph = ExpandedGraph.build(
                cfg,
                () -> new ValueId(cfg.valueCapacity()),
                cfg.version(),
                Cancellation.NONE);
        final int[] polls = {0};
        final Cancellation cancellation = () -> ++polls[0] >= 2;
        assertThatThrownBy(() -> graph.asDirectedGraph(cancellation)).isInstanceOf(CancelledException.class);
        assertThat(polls[0]).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("identical inputs allocator behavior and options produce equal roots")
    void outputIsDeterministic() {
        final Cfg<StructInst> cfg = StructCfgs.switchWithArguments();
        final int[] firstNext = {cfg.valueCapacity()};
        final int[] secondNext = {cfg.valueCapacity()};
        final StructuredFunction first = Structurer.structure(cfg, () -> new ValueId(firstNext[0]++));
        final StructuredFunction second = Structurer.structure(cfg, () -> new ValueId(secondNext[0]++));
        assertThat(first.root()).isEqualTo(second.root()).hasSameHashCodeAs(second.root());
        assertThat(first.labelCount()).isEqualTo(second.labelCount());
        assertThat(first.splitBlocks()).isEqualTo(second.splitBlocks());
        assertThat(first.dispatchLocal()).isEqualTo(second.dispatchLocal());
    }

    @Test
    @DisplayName("two-argument overload equals explicit defaults")
    void shortOverloadUsesDefaults() {
        final Cfg<StructInst> cfg = StructCfgs.irreducibleDiamond();
        final int[] firstNext = {cfg.valueCapacity()};
        final int[] secondNext = {cfg.valueCapacity()};
        final StructuredFunction first = Structurer.structure(cfg, () -> new ValueId(firstNext[0]++));
        final StructuredFunction second = Structurer.structure(
                cfg,
                () -> new ValueId(secondNext[0]++),
                StructureOptions.defaults());
        assertThat(first.root()).isEqualTo(second.root());
        assertThat(first.dispatchLocal()).isEqualTo(second.dispatchLocal());
    }

    /**
     * Builds a self loop with two independent parameter-swap cycles.
     *
     * @return a verified graph that requests two move temporaries
     */
    @NotNull
    private static Cfg<StructInst> twoCycleMoves() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId loop = cfg.addBlock();
        final ValueId a = cfg.addParameter(loop);
        final ValueId b = cfg.addParameter(loop);
        final ValueId c = cfg.addParameter(loop);
        final ValueId d = cfg.addParameter(loop);
        final ValueId one = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(1)));
        final ValueId two = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(2)));
        final ValueId three = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(3)));
        final ValueId four = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(4)));
        cfg.append(cfg.entry(), new StructInst.Jump(new BlockCall(loop, List.of(one, two, three, four))));
        cfg.append(loop, new StructInst.Add(a, b));
        cfg.append(loop, new StructInst.Jump(new BlockCall(loop, List.of(b, a, d, c))));
        return cfg;
    }
}

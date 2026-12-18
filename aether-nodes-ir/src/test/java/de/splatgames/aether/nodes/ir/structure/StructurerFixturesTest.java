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
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins deterministic structured text and metadata for representative CFG fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructurerFixturesTest {

    @Test
    @DisplayName("single return block emits actions followed by return without labels")
    void structuresSingleBlock() {
        final StructuredFunction function = structure(StructCfgs.singleBlock());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 2
                  actions bb0
                  return bb0
                """);
        assertThat(function.labelCount()).isZero();
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("if else join opens one block and places argument moves in both arms")
    void structuresIfElseJoin() {
        final StructuredFunction function = structure(StructCfgs.ifElseJoin());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 3
                  block L0
                    sequence 2
                      actions bb0
                      if bb0
                        sequence 3
                          actions bb1
                          moves [Move[target=%0, source=%2]]
                          branch L0
                        sequence 3
                          actions bb2
                          moves [Move[target=%0, source=%3]]
                          branch L0
                  actions bb3
                  return bb3
                """);
        assertThat(function.labelCount()).isOne();
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("while loop emits one loop label with back-edge moves")
    void structuresWhileLoop() {
        final StructuredFunction function = structure(StructCfgs.whileLoop());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 3
                  actions bb0
                  moves [Move[target=%0, source=%2]]
                  loop L0
                    sequence 2
                      actions bb1
                      if bb1
                        sequence 3
                          actions bb2
                          moves [Move[target=%0, source=%6]]
                          branch L0
                        sequence 3
                          moves [Move[target=%1, source=%0]]
                          actions bb3
                          return bb3
                """);
        assertThat(function.labelCount()).isOne();
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("loop break and continue use separate block and loop labels")
    void structuresBreakAndContinue() {
        final StructuredFunction function = structure(StructCfgs.loopWithBreakAndContinue());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 3
                  actions bb0
                  moves [Move[target=%0, source=%2]]
                  loop L0
                    sequence 3
                      block L1
                        sequence 2
                          actions bb1
                          if bb1
                            sequence 2
                              actions bb2
                              if bb2
                                sequence 2
                                  moves [Move[target=%0, source=%6]]
                                  branch L0
                                sequence 2
                                  moves [Move[target=%1, source=%6]]
                                  branch L1
                            sequence 2
                              moves [Move[target=%1, source=%0]]
                              branch L1
                      actions bb3
                      return bb3
                """);
        assertThat(function.labelCount()).isEqualTo(2);
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("four-way switch keeps one target entry per successor index")
    void structuresFourWaySwitch() {
        final StructuredFunction function = structure(StructCfgs.switchFour());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 3
                  block L0
                    sequence 3
                      block L1
                        sequence 3
                          block L2
                            sequence 3
                              block L3
                                sequence 2
                                  actions bb0
                                  switch bb0 [L0, L1, L2, L3]
                              actions bb4
                              return bb4
                          actions bb3
                          return bb3
                      actions bb2
                      return bb2
                  actions bb1
                  return bb1
                """);
        assertThat(function.labelCount()).isEqualTo(4);
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("switch arguments execute in successor-specific helper nodes")
    void structuresSwitchArguments() {
        final StructuredFunction function = structure(StructCfgs.switchWithArguments());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 3
                  block L0
                    sequence 2
                      block L1
                        sequence 3
                          block L2
                            sequence 3
                              block L3
                                sequence 2
                                  actions bb0
                                  switch bb0 [L1, L2, L3]
                              moves [Move[target=%0, source=%4]]
                              branch L0
                          moves [Move[target=%0, source=%3]]
                          branch L0
                      moves [Move[target=%0, source=%2]]
                  actions bb1
                  return bb1
                """);
        assertThat(function.labelCount()).isEqualTo(4);
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("irreducible diamond uses one shared dispatch switch by default")
    void structuresIrreducibleDiamondWithDispatch() {
        final StructuredFunction function = structure(StructCfgs.irreducibleDiamond());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 2
                  block L0
                    sequence 2
                      actions bb0
                      if bb0
                        dispatch %3 = 0
                        dispatch %3 = 1
                  loop L1
                    sequence 4
                      block L2
                        sequence 4
                          block L3
                            switch dispatch [L2, L3]
                          actions bb2
                          dispatch %3 = 0
                          branch L1
                      actions bb1
                      dispatch %3 = 1
                      branch L1
                """);
        assertThat(function.labelCount()).isEqualTo(4);
        assertThat(function.dispatchLocal()).isEqualTo(new ValueId(3));
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("self-loop swap uses one typed temporary before its back branch")
    void structuresSelfLoopSwap() {
        final StructuredFunction function = structure(StructCfgs.selfLoopWithSwap());
        assertThat(StructureText.print(function.root())).isEqualTo("""
                sequence 3
                  actions bb0
                  moves [Move[target=%0, source=%2], Move[target=%1, source=%3]]
                  loop L0
                    sequence 3
                      actions bb1
                      moves [Move[target=%5, source=%0], Move[target=%0, source=%1], Move[target=%1, source=%5]]
                      branch L0
                """);
        assertThat(function.labelCount()).isOne();
        assertThat(function.dispatchLocal()).isNull();
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("nested irreducible cycles use the shared dispatch local and preserve execution")
    void structuresNestedIrreducibleRegions() {
        final Cfg<StructInst> cfg = StructCfgs.nestedIrreducible();
        final StructuredFunction function = structure(cfg);
        assertThat(function.dispatchLocal()).isNotNull();
        assertThat(StructureText.print(function.root())).contains("switch dispatch");
        assertThat(TreeInterpreter.run(function, cfg, java.util.Map.of(), 30))
                .isEqualTo(CfgInterpreter.run(cfg, java.util.Map.of(), 30));
    }

    @Test
    @DisplayName("unreachable live blocks do not occur in the structured tree")
    void omitsUnreachableBlocks() {
        final StructuredFunction function = structure(StructCfgs.unreachableBlock());
        assertThat(StructureText.print(function.root()))
                .contains("actions bb0", "return bb0")
                .doesNotContain("bb1");
        assertThat(function.splitBlocks()).isZero();
    }

    @Test
    @DisplayName("duplicate successor occurrences retain both conditional arms")
    void structuresDuplicateSuccessorOccurrences() {
        final Cfg<StructInst> cfg = StructCfgs.duplicateSuccessor();
        final StructuredFunction function = structure(cfg);
        assertThat(StructureText.print(function.root()))
                .contains("if bb0", "actions bb1", "return bb1");
        assertThat(function.labelCount()).isOne();
        assertThat(TreeInterpreter.run(function, cfg, java.util.Map.of(), 10))
                .isEqualTo(CfgInterpreter.run(cfg, java.util.Map.of(), 10));
    }

    @Test
    @DisplayName("node splitting occurs at the exact cost and falls back one below it")
    void respectsNodeSplittingBudgetBoundary() {
        final Cfg<StructInst> splitCfg = StructCfgs.irreducibleDiamond();
        final StructuredFunction split = structure(
                splitCfg,
                StructureOptions.defaults().withNodeSplitting(2));
        final String splitText = StructureText.print(split.root());
        assertThat(split.dispatchLocal()).isNull();
        assertThat(split.splitBlocks()).isEqualTo(2);
        assertThat(splitText).contains("loop L0", "loop L1");
        assertThat(occurrences(splitText, "actions bb1")).isEqualTo(2);
        assertThat(occurrences(splitText, "actions bb2")).isEqualTo(2);

        final Cfg<StructInst> dispatchCfg = StructCfgs.irreducibleDiamond();
        final StructuredFunction dispatch = structure(
                dispatchCfg,
                StructureOptions.defaults().withNodeSplitting(1));
        assertThat(dispatch.dispatchLocal()).isNotNull();
        assertThat(dispatch.splitBlocks()).isZero();
        assertThat(StructureText.print(dispatch.root())).contains("switch dispatch");
    }

    /**
     * Structures a fixture with a consecutive allocator and default options.
     *
     * @param cfg the complete fixture
     * @return the structured result after invariant checks
     */
    @NotNull
    private static StructuredFunction structure(@NotNull final Cfg<StructInst> cfg) {
        return structure(cfg, StructureOptions.defaults());
    }

    /**
     * Structures a fixture with a consecutive allocator and explicit options.
     *
     * @param cfg the complete fixture
     * @param options options under test
     * @return the structured result after invariant checks
     */
    @NotNull
    private static StructuredFunction structure(@NotNull final Cfg<StructInst> cfg,
            @NotNull final StructureOptions options) {
        final int[] next = {cfg.valueCapacity()};
        final StructuredFunction function = Structurer.structure(
                cfg,
                () -> new ValueId(next[0]++),
                options);
        StructureChecks.check(cfg, function);
        return function;
    }

    /**
     * Counts non-overlapping occurrences of one literal substring.
     *
     * @param text the text to scan
     * @param needle the non-empty substring
     * @return the occurrence count
     */
    private static int occurrences(@NotNull final String text, @NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while ((offset = text.indexOf(needle, offset)) >= 0) {
            count++;
            offset += needle.length();
        }
        return count;
    }
}

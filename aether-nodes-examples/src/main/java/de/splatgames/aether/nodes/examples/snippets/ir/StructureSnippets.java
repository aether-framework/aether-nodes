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

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.structure.Move;
import de.splatgames.aether.nodes.ir.structure.ParallelMoves;
import de.splatgames.aether.nodes.ir.structure.StructureOptions;
import de.splatgames.aether.nodes.ir.structure.StructuredFunction;
import de.splatgames.aether.nodes.ir.structure.Structurer;
import de.splatgames.aether.nodes.tree.Traversal;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete CFG-structuring examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StructureSnippets {

    /**
     * Adapts the demo instruction records shared by IR snippets.
     */
    @NotNull
    private static final DemoInstructions INSTRUCTIONS = new DemoInstructions();

    /**
     * Prevents construction of the snippet container.
     */
    private StructureSnippets() {
    }

    /**
     * Structures a two-way branch that converges on one exit.
     *
     * @return {@code 1}, the number of required labels
     */
    public static int structureIfElse() {
        // @formatter:off
        // @start region="structureIfElse"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId exit = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
        cfg.append(cfg.entry(), new DemoInst.Branch(
                condition,
                new BlockCall(exit, List.of()),
                new BlockCall(exit, List.of())));
        cfg.append(exit, new DemoInst.Return(condition));
        final ValueId[] next = {new ValueId(cfg.valueCapacity())};
        final StructuredFunction result = Structurer.structure(
                cfg,
                () -> next[0] = new ValueId(next[0].index() + 1));
        return result.labelCount();
        // @end
        // @formatter:on
    }

    /**
     * Walks a structured one-block function with the shared tree shape.
     *
     * @return {@code 3}, counting sequence, actions and return nodes
     */
    public static int structureWalk() {
        // @formatter:off
        // @start region="structureWalk"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
        cfg.append(cfg.entry(), new DemoInst.Return(value));
        final ValueId[] next = {new ValueId(cfg.valueCapacity())};
        final StructuredFunction function = Structurer.structure(
                cfg,
                () -> next[0] = new ValueId(next[0].index() + 1));
        return Traversal.over(StructuredFunction.shape()).size(function.root());
        // @end
        // @formatter:on
    }

    /**
     * Requests an unaffordable split and observes the dispatch fallback.
     *
     * @return {@code true} when the shared dispatch local is present
     */
    public static boolean structureIrreducible() {
        // @formatter:off
        // @start region="structureIrreducible"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
        cfg.append(cfg.entry(), new DemoInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        cfg.append(left, new DemoInst.Jump(new BlockCall(right, List.of())));
        cfg.append(right, new DemoInst.Jump(new BlockCall(left, List.of())));
        final ValueId[] next = {new ValueId(cfg.valueCapacity())};
        final StructuredFunction result = Structurer.structure(
                cfg,
                () -> next[0] = new ValueId(next[0].index() + 1),
                StructureOptions.defaults().withNodeSplitting(1));
        return result.dispatchLocal() != null;
        // @end
        // @formatter:on
    }

    /**
     * Sequentializes a two-value swap with one temporary.
     *
     * @return the literal ordered move list
     */
    @NotNull
    public static String parallelMovesSwap() {
        // @formatter:off
        // @start region="parallelMovesSwap"
        final ValueId left = new ValueId(0);
        final ValueId right = new ValueId(1);
        final ValueId temporary = new ValueId(2);
        final List<Move> ordered = ParallelMoves.sequentialize(
                List.of(new Move(left, right), new Move(right, left)),
                () -> temporary);
        return ordered.toString();
        // @end
        // @formatter:on
    }
}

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
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.ssa.SsaBuilder;
import de.splatgames.aether.nodes.ir.ssa.SsaHooks;
import de.splatgames.aether.nodes.ir.ssa.SsaMinimizer;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Supplies complete SSA examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SsaSnippets {

    /**
     * Instruction adapter shared by the SSA snippets.
     */
    @NotNull
    private static final DemoInstructions INSTRUCTIONS = new DemoInstructions();

    /**
     * Undefined-value hook shared by the loop snippet.
     */
    @NotNull
    private static final SsaHooks<String, DemoInst> ZERO_HOOK = zeroHook();

    /**
     * Prevents construction of the snippet container.
     */
    private SsaSnippets() {
    }

    /**
     * Creates an undefined-value hook as a lambda and invokes it once.
     *
     * @return the first allocated value index, {@code 0}
     */
    public static int ssaHooks() {
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        // @formatter:off
        // @start region="ssaHooks"
        final Map<String, ValueId> undefined = new HashMap<>();
        final SsaHooks<String, DemoInst> hooks = (variable, block, graph) -> {
            final ValueId cached = undefined.get(variable);
            if (cached != null) {
                return cached;
            }
            final DemoInst.Literal zero = new DemoInst.Literal(0);
            final List<InstId> entryInstructions = graph.instructions(graph.entry());
            final InstId instruction = entryInstructions.isEmpty()
                    ? graph.append(graph.entry(), zero)
                    : graph.insertBefore(entryInstructions.getFirst(), zero);
            final ValueId value = graph.result(instruction);
            undefined.put(variable, value);
            return value;
        };
        return hooks.undefined("missing", cfg.entry(), cfg).index();
        // @end
        // @formatter:on
    }

    /**
     * Builds one loop with a late-sealed header parameter.
     *
     * @return the number of parameters created, {@code 1}
     */
    public static int ssaLoop() {
        // @formatter:off
        // @start region="ssaLoop"
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, DemoInst> ssa = SsaBuilder.create(cfg, ZERO_HOOK);
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId limit = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(10)));
        final ValueId initial = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(0)));
        ssa.define("counter", cfg.entry(), initial);
        cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(header, List.of())));
        ssa.seal(cfg.entry());
        final ValueId counter = ssa.use("counter", header);
        final ValueId condition = cfg.result(cfg.append(header, new DemoInst.Add(counter, limit)));
        cfg.append(header, new DemoInst.Branch(
                condition,
                new BlockCall(body, List.of()),
                new BlockCall(exit, List.of())));
        ssa.seal(body);
        final ValueId one = cfg.result(cfg.append(body, new DemoInst.Literal(1)));
        final ValueId next = cfg.result(cfg.append(body, new DemoInst.Add(counter, one)));
        ssa.define("counter", body, next);
        cfg.append(body, new DemoInst.Jump(new BlockCall(header, List.of())));
        ssa.seal(header);
        ssa.seal(exit);
        cfg.append(exit, new DemoInst.Return(ssa.use("counter", exit)));
        return ssa.finish().parametersCreated();
        // @end
        // @formatter:on
    }

    /**
     * Removes one hand-built redundant parameter and observes alias compaction.
     *
     * @return {@code 1:false}
     */
    @NotNull
    public static String ssaMinimize() {
        final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId join = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(join);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(1)));
        cfg.append(cfg.entry(), new DemoInst.Branch(
                value,
                new BlockCall(join, List.of(value)),
                new BlockCall(join, List.of(value))));
        cfg.append(join, new DemoInst.Return(parameter));
        // @formatter:off
        // @start region="ssaMinimize"
        final int removed = SsaMinimizer.minimize(cfg);
        return removed + ":" + cfg.hasAliases();
        // @end
        // @formatter:on
    }

    /**
     * Creates a hook that caches one entry-block zero value per variable.
     *
     * @return the fresh stateful hook
     */
    @NotNull
    private static SsaHooks<String, DemoInst> zeroHook() {
        final Map<String, ValueId> undefined = new HashMap<>();
        return (variable, block, cfg) -> {
            final ValueId cached = undefined.get(variable);
            if (cached != null) {
                return cached;
            }
            final DemoInst.Literal zero = new DemoInst.Literal(0);
            final List<InstId> entryInstructions = cfg.instructions(cfg.entry());
            final InstId instruction = entryInstructions.isEmpty()
                    ? cfg.append(cfg.entry(), zero)
                    : cfg.insertBefore(entryInstructions.getFirst(), zero);
            final ValueId value = cfg.result(instruction);
            undefined.put(variable, value);
            return value;
        };
    }
}

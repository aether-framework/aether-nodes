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

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.structure.LabelId;
import de.splatgames.aether.nodes.ir.structure.LocalAllocator;
import de.splatgames.aether.nodes.ir.structure.Move;
import de.splatgames.aether.nodes.ir.structure.StructureOptions;
import de.splatgames.aether.nodes.ir.structure.StructuredFunction;
import de.splatgames.aether.nodes.ir.structure.StructuredNode;
import de.splatgames.aether.nodes.ir.structure.Structurer;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Compiles a structured view of an {@link SsaLoop} CFG to WebAssembly.
 *
 * <p>The structurer handles reducible regions directly and may use a dispatch loop for irreducible control flow. Every
 * CFG value and allocator temporary maps to an i64 local. The tree walk is iterative and does not modify the CFG.
 * Identical inputs and options produce identical modules.
 *
 * <h2>Thread safety</h2>
 * The compiler is stateless and thread-safe. A call reads its CFG for the duration of structuring and emission; callers
 * must not mutate that CFG concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.ir.structure.Structurer
 */
public final class WasmFromStructure {

    /**
     * Prevents construction of the stateless compiler.
     */
    private WasmFromStructure() {
    }

    /**
     * Structures one verified CFG and exports it as a same-named WebAssembly function.
     *
     * <p>Entry block parameters become i64 function parameters and the function returns one i64. CFG and temporary
     * locals start at zero, matching {@link SsaLoop.Undef}. The returned module uses the WebAssembly 2 feature profile.
     *
     * @param name strict UTF-8 function and export name
     * @param cfg verified CFG that remains unchanged
     * @param options structuring and node-splitting options
     * @return immutable deterministic module bytes and layout metadata
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the CFG does not verify or {@code name} contains malformed UTF-16
     * @throws IllegalStateException if a structured node contradicts the instruction semantics
     * @throws de.splatgames.aether.nodes.wasm.WasmBuildException if emitted instructions violate WebAssembly contracts
     */
    @NotNull
    public static WasmBinary compile(@NotNull final String name, @NotNull final Cfg<SsaLoop.Inst> cfg,
                                     @NotNull final StructureOptions options) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(cfg, "cfg");
        Objects.requireNonNull(options, "options");
        // @formatter:off
        // @start region="tinyStructureCall"
        final int[] nextLocal = {cfg.valueCapacity()};
        final LocalAllocator allocator = () -> new ValueId(nextLocal[0]++);
        final StructuredFunction function = Structurer.structure(cfg, allocator, options);
        // @end
        // @formatter:on
        final WasmModuleBuilder module = WasmModuleBuilder.create(WasmFeatures.wasm2())
                .debug(DebugOptions.none().withNames(true));
        final List<ValType> parameters = Collections.nCopies(cfg.parameters(cfg.entry()).size(), NumType.I64);
        final FuncHandle handle = module.function(
                name,
                FuncType.of(parameters, List.of(NumType.I64)),
                code -> emit(code, cfg, function));
        module.exportFunction(name, handle);
        return module.build();
    }

    /**
     * Walks one structured tree with explicit phase frames.
     *
     * @param code checked WebAssembly body builder
     * @param cfg unchanged source CFG
     * @param function structured function and optional dispatch local
     */
    private static void emit(@NotNull final CodeBuilder code, @NotNull final Cfg<SsaLoop.Inst> cfg,
                             @NotNull final StructuredFunction function) {
        final Map<ValueId, Local> locals = new HashMap<>();
        final List<ValueId> parameters = cfg.parameters(cfg.entry());
        for (int index = 0; index < parameters.size(); index++) {
            locals.put(parameters.get(index), code.param(index));
        }
        final Map<LabelId, Label> labels = new HashMap<>();
        final Deque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(function.root(), 0));
        while (!stack.isEmpty()) {
            final Frame frame = stack.pop();
            switch (frame.node()) {
                case StructuredNode.Sequence sequence -> {
                    final List<StructuredNode> children = sequence.children();
                    for (int index = children.size() - 1; index >= 0; index--) {
                        stack.push(new Frame(children.get(index), 0));
                    }
                }
                // @formatter:off
                // @start region="tinyStructureBlocks"
                case StructuredNode.Block block -> {
                    if (frame.phase() == 0) {
                        labels.put(block.label(), code.beginBlock(BlockType.empty()));
                        stack.push(new Frame(block, 1));
                        stack.push(new Frame(block.body(), 0));
                    } else {
                        code.end();
                    }
                }
                case StructuredNode.Loop loop -> {
                    if (frame.phase() == 0) {
                        labels.put(loop.label(), code.beginLoop(BlockType.empty()));
                        stack.push(new Frame(loop, 1));
                        stack.push(new Frame(loop.body(), 0));
                    } else {
                        code.end();
                    }
                }
                // @end
                // @formatter:on
                case StructuredNode.If conditional -> emitIf(code, cfg, conditional, frame.phase(), stack, locals);
                case StructuredNode.Switch branch -> emitSwitch(code, cfg, function, branch, labels, locals);
                case StructuredNode.Actions actions -> emitActions(code, cfg, actions.block(), locals);
                case StructuredNode.Branch branch -> code.br(requireLabel(branch.target(), labels));
                case StructuredNode.Return returned -> emitReturn(code, cfg, returned.block(), locals);
                case StructuredNode.Unreachable _ -> code.unreachable();
                case StructuredNode.Moves moves -> {
                    for (final Move move : moves.moves()) {
                        code.localGet(local(code, move.source(), locals));
                        code.localSet(local(code, move.target(), locals));
                    }
                }
                case StructuredNode.SetDispatch dispatch -> {
                    code.i64Const(dispatch.index());
                    code.localSet(local(code, dispatch.local(), locals));
                }
            }
        }
        code.unreachable();
    }

    /**
     * Emits one structured conditional in three explicit phases.
     *
     * @param code active body builder
     * @param cfg source CFG
     * @param conditional structured conditional
     * @param phase zero before true, one before false, two after false
     * @param stack traversal stack
     * @param locals CFG-to-WebAssembly local map
     * @throws IllegalStateException if the phase or terminator is incompatible
     */
    private static void emitIf(@NotNull final CodeBuilder code, @NotNull final Cfg<SsaLoop.Inst> cfg,
                               @NotNull final StructuredNode.If conditional, final int phase,
                               @NotNull final Deque<Frame> stack,
                               @NotNull final Map<ValueId, Local> locals) {
        if (phase == 0) {
            final SsaLoop.Inst terminator = cfg.instruction(cfg.terminator(conditional.block()));
            switch (terminator) {
                case SsaLoop.Branch branch -> {
                    code.localGet(local(code, branch.condition(), locals));
                    code.i64Const(0L);
                    code.numeric(NumericOp.I64_NE);
                }
                case SsaLoop.Switch branch when branch.targets().size() == 2 -> {
                    code.localGet(local(code, branch.selector(), locals));
                    code.numeric(NumericOp.I64_EQZ);
                }
                default -> throw new IllegalStateException(
                        "two-way structured conditional has incompatible terminator " + terminator);
            }
            code.beginIf(BlockType.empty());
            stack.push(new Frame(conditional, 2));
            stack.push(new Frame(conditional.whenFalse(), 0));
            stack.push(new Frame(conditional, 1));
            stack.push(new Frame(conditional.whenTrue(), 0));
        } else if (phase == 1) {
            code.elseBranch();
        } else if (phase == 2) {
            code.end();
        } else {
            throw new IllegalStateException("invalid conditional phase " + phase);
        }
    }

    /**
     * Emits a clamped 64-bit selector followed by one WebAssembly branch table.
     *
     * @param code active body builder
     * @param cfg source CFG
     * @param function structured function providing a dispatch local
     * @param branch structured switch
     * @param labels enclosing label map
     * @param locals CFG-to-WebAssembly local map
     * @throws IllegalStateException if the switch has an incompatible terminator or label
     */
    private static void emitSwitch(@NotNull final CodeBuilder code, @NotNull final Cfg<SsaLoop.Inst> cfg,
                                   @NotNull final StructuredFunction function,
                                   @NotNull final StructuredNode.Switch branch,
                                   @NotNull final Map<LabelId, Label> labels,
                                   @NotNull final Map<ValueId, Local> locals) {
        final ValueId selector;
        if (branch.block() == null) {
            selector = Objects.requireNonNull(function.dispatchLocal(), "dispatch local");
        } else {
            final SsaLoop.Inst terminator = cfg.instruction(cfg.terminator(branch.block()));
            if (!(terminator instanceof SsaLoop.Switch source)) {
                throw new IllegalStateException("structured switch has incompatible terminator " + terminator);
            }
            selector = source.selector();
        }
        final long last = branch.targets().size() - 1L;
        code.localGet(local(code, selector, locals));
        code.i64Const(last);
        code.localGet(local(code, selector, locals));
        code.i64Const(last);
        code.numeric(NumericOp.I64_LT_U);
        code.select();
        code.numeric(NumericOp.I32_WRAP_I64);
        final List<Label> targets = new ArrayList<>(branch.targets().size());
        for (final LabelId target : branch.targets()) {
            targets.add(requireLabel(target, labels));
        }
        code.brTable(targets, requireLabel(branch.defaultTarget(), labels));
    }

    /**
     * Emits every non-terminator instruction of one CFG block.
     *
     * @param code active body builder
     * @param cfg source CFG
     * @param block block whose actions execute
     * @param locals CFG-to-WebAssembly local map
     * @throws IllegalStateException if a terminator appears among the block actions
     */
    private static void emitActions(@NotNull final CodeBuilder code, @NotNull final Cfg<SsaLoop.Inst> cfg,
                                    @NotNull final BlockId block,
                                    @NotNull final Map<ValueId, Local> locals) {
        final InstId terminator = cfg.terminator(block);
        for (final InstId id : cfg.instructions(block)) {
            if (id.equals(terminator)) {
                continue;
            }
            final SsaLoop.Inst instruction = cfg.instruction(id);
            final Local result = local(code, cfg.result(id), locals);
            switch (instruction) {
                case SsaLoop.Const constant -> code.i64Const(constant.value()).localSet(result);
                case SsaLoop.Add add -> code.localGet(local(code, add.left(), locals))
                        .localGet(local(code, add.right(), locals)).i64Add().localSet(result);
                case SsaLoop.Less less -> code.localGet(local(code, less.left(), locals))
                        .localGet(local(code, less.right(), locals)).numeric(NumericOp.I64_LT_S)
                        .numeric(NumericOp.I64_EXTEND_I32_U).localSet(result);
                case SsaLoop.Undef _ -> code.i64Const(0L).localSet(result);
                case SsaLoop.Jump _, SsaLoop.Branch _, SsaLoop.Switch _, SsaLoop.Return _ ->
                        throw new IllegalStateException("terminator present in structured actions: " + instruction);
            }
        }
    }

    /**
     * Emits the return terminator of one structured return block.
     *
     * @param code active body builder
     * @param cfg source CFG
     * @param block block whose terminator returns
     * @param locals CFG-to-WebAssembly local map
     * @throws IllegalStateException if the block does not end in a return
     */
    private static void emitReturn(@NotNull final CodeBuilder code, @NotNull final Cfg<SsaLoop.Inst> cfg,
                                   @NotNull final BlockId block,
                                   @NotNull final Map<ValueId, Local> locals) {
        final SsaLoop.Inst instruction = cfg.instruction(cfg.terminator(block));
        if (!(instruction instanceof SsaLoop.Return returned)) {
            throw new IllegalStateException("structured return has incompatible terminator " + instruction);
        }
        code.localGet(local(code, returned.value(), locals)).returnValue();
    }

    /**
     * Returns or lazily allocates the i64 local representing one structured value.
     *
     * @param code active body builder
     * @param value CFG value or structurer temporary
     * @param locals local lookup map
     * @return stable local for {@code value}
     */
    @NotNull
    private static Local local(@NotNull final CodeBuilder code, @NotNull final ValueId value,
                               @NotNull final Map<ValueId, Local> locals) {
        return locals.computeIfAbsent(value, _ -> code.newLocal(NumType.I64, null));
    }

    /**
     * Resolves a structured label after its enclosing block or loop has opened.
     *
     * @param id structured label id
     * @param labels currently open labels
     * @return WebAssembly control label
     * @throws IllegalStateException if the tree targets a label before it opens
     */
    @NotNull
    private static Label requireLabel(@NotNull final LabelId id, @NotNull final Map<LabelId, Label> labels) {
        final Label label = labels.get(id);
        if (label == null) {
            throw new IllegalStateException("structured target is not open: " + id);
        }
        return label;
    }

    /**
     * Carries one structured node and continuation phase on the explicit traversal stack.
     *
     * @param node structured node
     * @param phase node-specific continuation phase
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull StructuredNode node, int phase) {

        /**
         * Rejects a missing node or negative phase.
         *
         * @throws NullPointerException if {@code node} is {@code null}
         * @throws IllegalArgumentException if {@code phase} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        Frame {
            Objects.requireNonNull(node, "node");
            if (phase < 0) {
                throw new IllegalArgumentException("phase must not be negative: " + phase);
            }
        }
    }
}

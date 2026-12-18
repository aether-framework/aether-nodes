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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Arith;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.CallInst;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Const;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Inst;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Lowered;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Ret;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;

/**
 * Emits complete WebAssembly 2 modules from verified tiny CFGs.
 *
 * <p>Every function is declared before any body is encoded, so calls may point forward. Identical lowered input
 * produces identical declarations, instructions and exports. The backend is stateless and thread-safe; each call owns
 * its module builder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TinyWasm {

    /**
     * Prevents construction of the stateless backend.
     */
    private TinyWasm() {
    }

    // @formatter:off
    // @start region="tinyEmitWasm"
    /**
     * Emits one named and exported WebAssembly function per source declaration.
     *
     * <p>{@code lowered} must come from {@link TinyIr#lower(List,
     * de.splatgames.aether.nodes.diagnostic.report.Diagnostics,
     * de.splatgames.aether.nodes.control.Cancellation)} without errors. A non-null mapping URL is embedded exactly in
     * the module's {@code sourceMappingURL} custom section. Violating the lowering precondition or encountering an
     * unsupported arithmetic kind is a compiler bug and throws rather than becoming a source diagnostic.
     *
     * @param lowered successfully lowered declarations and bodies
     * @param sourceMappingUrl source-map URL stored in the module, or {@code null} to omit that section
     * @return immutable deterministic WebAssembly bytes, source marks and layout metadata
     * @throws NullPointerException if {@code lowered} is {@code null}
     * @throws IllegalArgumentException if {@code sourceMappingUrl} contains malformed UTF-16
     * @throws IllegalStateException if a body, callee or arithmetic kind violates the lowering contract
     * @throws de.splatgames.aether.nodes.wasm.WasmBuildException if emitted instructions violate WebAssembly contracts
     */
    @NotNull
    static WasmBinary emit(@NotNull final Lowered lowered, @Nullable final String sourceMappingUrl) {
        Objects.requireNonNull(lowered, "lowered");
        final WasmModuleBuilder module = WasmModuleBuilder.create(WasmFeatures.wasm2())
                .debug(DebugOptions.none().withNames(true).withSourceMappingUrl(sourceMappingUrl));
        final Map<Name, DeferredFunction> functions = new HashMap<>();
        for (final FunctionDecl function : lowered.functions()) {
            final FuncType type = FuncType.of(
                    java.util.Collections.nCopies(function.parameters().size(), NumType.I64),
                    List.of(NumType.I64));
            functions.put(function.name(), module.deferredFunction(function.name().text(), type));
        }
        for (final FunctionDecl function : lowered.functions()) {
            final DeferredFunction deferred = requireFunction(function.name(), functions);
            final Cfg<Inst> cfg = lowered.bodies().get(function.name());
            if (cfg == null) {
                throw new IllegalStateException("missing body for function " + function.name().text());
            }
            deferred.encode(code -> encodeBody(code, cfg, function.parameters().size(), functions));
            module.exportFunction(function.name().text(), deferred.handle());
        }
        return module.build();
    }
    // @end
    // @formatter:on

    /**
     * Encodes one straight-line function body while reusing locals after their final SSA use.
     *
     * <p>The source CFG keeps every instruction result distinct, but an emitted local has no source-level identity.
     * Reuse keeps long expression chains within the WebAssembly validator's local limit without changing instruction
     * order or evaluation semantics.
     *
     * @param code checked WebAssembly body builder
     * @param cfg verified single-block CFG
     * @param parameterCount source parameter count
     * @param functions declarations used by direct calls
     * @throws IllegalStateException if an instruction violates the lowering contract
     */
    private static void encodeBody(@NotNull final CodeBuilder code, @NotNull final Cfg<Inst> cfg,
                                   final int parameterCount,
                                   @NotNull final Map<Name, DeferredFunction> functions) {
        final Map<ValueId, Local> locals = new HashMap<>();
        final Map<ValueId, Integer> remainingUses = remainingUses(cfg);
        final Deque<Local> available = new ArrayDeque<>();
        for (int index = 0; index < parameterCount; index++) {
            final ValueId value = cfg.parameters(cfg.entry()).get(index);
            final Local local = code.param(index);
            locals.put(value, local);
            if (remainingUses.getOrDefault(value, 0) == 0) {
                locals.remove(value);
                available.addLast(local);
            }
        }
        for (final InstId id : cfg.instructions(cfg.entry())) {
            final Inst instruction = cfg.instruction(id);
            code.mark(instruction.span());
            switch (instruction) {
                case Const constant -> {
                    code.i64Const(constant.value());
                    storeResult(code, cfg, id, locals, remainingUses, available);
                }
                case Arith arithmetic -> {
                    loadUse(code, arithmetic.left(), locals, remainingUses, available);
                    loadUse(code, arithmetic.right(), locals, remainingUses, available);
                    switch (TinyKind.KINDS.require(arithmetic.operator())) {
                        case PLUS -> code.i64Add();
                        case MINUS -> code.i64Sub();
                        case STAR -> code.i64Mul();
                        default -> throw new IllegalStateException(
                                "unsupported arithmetic kind " + arithmetic.operator());
                    }
                    storeResult(code, cfg, id, locals, remainingUses, available);
                }
                case CallInst call -> {
                    for (final ValueId argument : call.arguments()) {
                        loadUse(code, argument, locals, remainingUses, available);
                    }
                    code.call(requireFunction(call.callee(), functions).handle());
                    storeResult(code, cfg, id, locals, remainingUses, available);
                }
                case Ret ret -> {
                    loadUse(code, ret.value(), locals, remainingUses, available);
                    code.returnValue();
                }
            }
        }
    }

    /**
     * Counts the remaining uses of every value in the only block of a tiny function.
     *
     * @param cfg verified single-block CFG
     * @return mutable counts for operands and return values
     */
    @NotNull
    private static Map<ValueId, Integer> remainingUses(@NotNull final Cfg<Inst> cfg) {
        final Map<ValueId, Integer> counts = new HashMap<>();
        for (final InstId id : cfg.instructions(cfg.entry())) {
            switch (cfg.instruction(id)) {
                case Const _ -> {
                }
                case Arith arithmetic -> {
                    countUse(counts, arithmetic.left());
                    countUse(counts, arithmetic.right());
                }
                case CallInst call -> {
                    for (final ValueId argument : call.arguments()) {
                        countUse(counts, argument);
                    }
                }
                case Ret ret -> countUse(counts, ret.value());
            }
        }
        return counts;
    }

    /**
     * Increments the counted uses of one SSA value.
     *
     * @param counts mutable use-count table
     * @param value referenced SSA value
     */
    private static void countUse(@NotNull final Map<ValueId, Integer> counts, @NotNull final ValueId value) {
        counts.merge(value, 1, Integer::sum);
    }

    /**
     * Loads one value and frees its local when this was its final use.
     *
     * @param code active body builder
     * @param value value to load
     * @param locals CFG-to-WebAssembly local map
     * @param remainingUses mutable remaining-use counts
     * @param available locals eligible for deterministic reuse
     * @throws IllegalStateException if {@code value} is not defined or has no remaining use
     */
    private static void loadUse(@NotNull final CodeBuilder code, @NotNull final ValueId value,
                                @NotNull final Map<ValueId, Local> locals,
                                @NotNull final Map<ValueId, Integer> remainingUses,
                                @NotNull final Deque<Local> available) {
        final Local local = requireLocal(value, locals);
        code.localGet(local);
        final Integer uses = remainingUses.get(value);
        if (uses == null || uses < 1) {
            throw new IllegalStateException("no remaining WebAssembly use for " + value);
        }
        if (uses == 1) {
            remainingUses.remove(value);
            locals.remove(value);
            available.addLast(local);
        } else {
            remainingUses.put(value, uses - 1);
        }
    }

    /**
     * Stores a result in a reusable i64 local and releases it immediately when it has no uses.
     *
     * @param code active body builder
     * @param cfg source CFG
     * @param instruction result-producing instruction id
     * @param locals CFG-to-WebAssembly local map
     * @param remainingUses mutable remaining-use counts
     * @param available locals eligible for deterministic reuse
     */
    private static void storeResult(@NotNull final CodeBuilder code, @NotNull final Cfg<Inst> cfg,
                                    @NotNull final InstId instruction,
                                    @NotNull final Map<ValueId, Local> locals,
                                    @NotNull final Map<ValueId, Integer> remainingUses,
                                    @NotNull final Deque<Local> available) {
        final ValueId value = cfg.result(instruction);
        final Local local = available.isEmpty() ? code.newLocal(NumType.I64, null) : available.removeLast();
        locals.put(value, local);
        code.localSet(local);
        if (remainingUses.getOrDefault(value, 0) == 0) {
            locals.remove(value);
            available.addLast(local);
        }
    }

    /**
     * Resolves a CFG value to the local assigned by parameters or an earlier instruction.
     *
     * @param value CFG value to load
     * @param locals local lookup map
     * @return assigned local
     * @throws IllegalStateException if the CFG references a value before its definition
     */
    @NotNull
    private static Local requireLocal(@NotNull final ValueId value,
                                      @NotNull final Map<ValueId, Local> locals) {
        final Local local = locals.get(value);
        if (local == null) {
            throw new IllegalStateException("no WebAssembly local for " + value);
        }
        return local;
    }

    /**
     * Resolves a source function to its first-pass declaration.
     *
     * @param name function name
     * @param functions declaration lookup map
     * @return deferred function declaration
     * @throws IllegalStateException if lowering retained an undeclared callee
     */
    @NotNull
    private static DeferredFunction requireFunction(@NotNull final Name name,
                                                    @NotNull final Map<Name, DeferredFunction> functions) {
        final DeferredFunction function = functions.get(name);
        if (function == null) {
            throw new IllegalStateException("no WebAssembly declaration for " + name.text());
        }
        return function;
    }
}

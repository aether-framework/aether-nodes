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

package de.splatgames.aether.nodes.wasm;

import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.runtime.TrapException;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.binary.OffsetMark;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete executable instruction-builder scenarios and concurrent body determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeBuilderScenarioTest {

    /**
     * Number of deferred functions in the deterministic concurrency scenario.
     */
    private static final int FUNCTION_COUNT = 32;

    /**
     * Number of encoding threads in the concurrent scenario.
     */
    private static final int ENCODER_THREADS = 8;

    /**
     * Maximum wait for each in-process synchronization point.
     */
    private static final long WAIT_MILLIS = 60_000L;

    @Test
    @DisplayName("executes callback-loop summation and begin-form maximum functions")
    void executesDocumentedFunctions() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle sum = addSum(module);
        final FuncHandle max = addMax(module);
        module.exportFunction("sum", sum);
        module.exportFunction("max", max);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "sum", 10)).containsExactly(55L),
                () -> assertThat(ChicoryOracle.run(bytes, "sum", 0)).containsExactly(0L),
                () -> assertThat(ChicoryOracle.run(bytes, "max", 3, 7)).containsExactly(7L),
                () -> assertThat(ChicoryOracle.run(bytes, "max", -1, -5)).containsExactly(-1L));
    }

    @Test
    @DisplayName("dispatches branch-table inputs zero through four to literal results")
    void executesBranchTableDispatcher() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle dispatch = module.function(
                "dispatch",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)),
                code -> emitDispatcher(code));
        module.exportFunction("dispatch", dispatch);
        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "dispatch", 0)).containsExactly(0L),
                () -> assertThat(ChicoryOracle.run(bytes, "dispatch", 1)).containsExactly(1L),
                () -> assertThat(ChicoryOracle.run(bytes, "dispatch", 2)).containsExactly(2L),
                () -> assertThat(ChicoryOracle.run(bytes, "dispatch", 3)).containsExactly(3L),
                () -> assertThat(ChicoryOracle.run(bytes, "dispatch", 4)).containsExactly(4L));
    }

    @Test
    @DisplayName("updates one mutable global across repeated calls")
    void executesMutableGlobalCounter() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final GlobalHandle counter = module.global(
                "counter",
                new GlobalType(NumType.I32, Mutability.VAR),
                init -> init.i32Const(0));
        final FuncHandle increment = module.function(
                "increment",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.globalGet(counter)
                        .i32Const(1)
                        .i32Add()
                        .globalSet(counter)
                        .globalGet(counter));
        module.exportFunction("increment", increment);
        final byte[] bytes = module.build().bytes();
        final Instance instance = ChicoryOracle.instantiate(bytes);

        assertAll(
                () -> assertThat(instance.export("increment").apply()).containsExactly(1L),
                () -> assertThat(instance.export("increment").apply()).containsExactly(2L),
                () -> assertThat(instance.export("increment").apply()).containsExactly(3L));
    }

    @Test
    @DisplayName("executes call_indirect through an active element segment")
    void executesIndirectCall() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType resultType = FuncType.of(List.of(), List.of(NumType.I32));
        final TypeHandle type = module.functionType(resultType);
        final FuncHandle target = module.function("target", resultType, code -> code.i32Const(9));
        final TableHandle table = module.table(
                "table", new TableType(RefType.FUNCREF, Limits.of(1)));
        module.activeElements(table, offset -> offset.i32Const(0), List.of(target));
        final FuncHandle run = module.function(
                "run", resultType, code -> code.i32Const(0).callIndirect(table, type));
        module.exportFunction("run", run);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "run")).containsExactly(9L));
    }

    @Test
    @DisplayName("parallel deferred bodies with calls blocks and memory match sequential bytes")
    void encodesDeferredBodiesDeterministically() throws InterruptedException {
        final byte[] sequential = buildDeferred(false);
        final byte[] parallel = buildDeferred(true);

        assertAll(
                () -> assertThat(parallel).containsExactly(sequential),
                () -> assertThat(ChicoryOracle.validationError(parallel)).isNull());
    }

    @Test
    @DisplayName("maps a trapping instruction byte back to its last source mark")
    void mapsTrappingInstruction() {
        final Span span = Span.of(0, 4, 9);
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle run = module.function("run", FuncType.empty(), code -> {
            code.nop();
            code.mark(span);
            code.unreachable();
        });
        module.exportFunction("run", run);
        final WasmBinary binary = module.build();
        final FunctionLayout layout = binary.functions().getFirst();
        final OffsetMark mark = layout.marks().getFirst();
        final long moduleOffset = layout.moduleOffset(mark);

        assertAll(
                () -> assertThatThrownBy(() -> ChicoryOracle.run(binary.bytes(), "run"))
                        .isInstanceOf(TrapException.class)
                        .hasMessage("Trapped on unreachable instruction"),
                () -> assertThat(layout.marks()).containsExactly(mark),
                () -> assertThat(binary.bytes()[(int) moduleOffset]).isZero(),
                () -> assertThat(binary.spanAt(moduleOffset)).isEqualTo(span));
    }

    /**
     * Adds the documented summation function.
     *
     * @param module destination module
     * @return symbolic function handle
     */
    @NotNull
    private static FuncHandle addSum(@NotNull final WasmModuleBuilder module) {
        return module.function(
                "sum",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)),
                code -> {
                    final Local n = code.param(0);
                    final Local total = code.newLocal(NumType.I32, "total");
                    code.block(BlockType.empty(), exit -> exit.loop(BlockType.empty(), again -> again
                            .localGet(n).i32Eqz().brIf(exit.breakLabel())
                            .localGet(total).localGet(n).i32Add().localSet(total)
                            .localGet(n).i32Const(1).i32Sub().localSet(n)
                            .br(again.breakLabel())));
                    code.localGet(total);
                });
    }

    /**
     * Adds the documented two-argument maximum function.
     *
     * @param module destination module
     * @return symbolic function handle
     */
    @NotNull
    private static FuncHandle addMax(@NotNull final WasmModuleBuilder module) {
        final FuncType binary = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I32));
        return module.function("max", binary, code -> {
            code.localGet(code.param(0)).localGet(code.param(1)).numeric(NumericOp.I32_GT_S);
            code.beginIf(BlockType.of(NumType.I32));
            code.localGet(code.param(0));
            code.elseBranch();
            code.localGet(code.param(1));
            code.end();
        });
    }

    /**
     * Emits a five-way branch table into one local result.
     *
     * @param code destination body
     */
    private static void emitDispatcher(@NotNull final CodeBuilder code) {
        final Local result = code.newLocal(NumType.I32, "result");
        final Label exit = code.beginBlock(BlockType.empty());
        final Label caseFour = code.beginBlock(BlockType.empty());
        final Label caseThree = code.beginBlock(BlockType.empty());
        final Label caseTwo = code.beginBlock(BlockType.empty());
        final Label caseOne = code.beginBlock(BlockType.empty());
        final Label caseZero = code.beginBlock(BlockType.empty());
        code.localGet(code.param(0)).brTable(
                List.of(caseZero, caseOne, caseTwo, caseThree), caseFour);
        code.end().i32Const(0).localSet(result).br(exit);
        code.end().i32Const(1).localSet(result).br(exit);
        code.end().i32Const(2).localSet(result).br(exit);
        code.end().i32Const(3).localSet(result).br(exit);
        code.end().i32Const(4).localSet(result);
        code.end().localGet(result);
    }

    /**
     * Builds one deterministic deferred-function module.
     *
     * @param parallel whether eight threads encode bodies in a permuted order
     * @return complete module bytes
     * @throws InterruptedException if the test thread is interrupted while joining an encoder
     */
    private static byte @NotNull [] buildDeferred(final boolean parallel) throws InterruptedException {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", new MemoryType(Limits.of(1)));
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        final List<DeferredFunction> functions = new ArrayList<>();
        for (int index = 0; index < FUNCTION_COUNT; index++) {
            functions.add(module.deferredFunction("f" + index, type));
        }
        module.exportFunction("run", functions.getLast().handle());
        if (parallel) {
            encodeParallel(functions, memory);
        } else {
            for (int index = 0; index < functions.size(); index++) {
                encodeBody(functions.get(index), index, functions, memory);
            }
        }
        return module.build().bytes();
    }

    /**
     * Encodes all deferred bodies on eight daemon threads in a fixed permutation.
     *
     * @param functions deferred functions in declaration order
     * @param memory shared module memory
     * @throws InterruptedException if the test thread is interrupted while joining an encoder
     */
    private static void encodeParallel(@NotNull final List<DeferredFunction> functions,
            @NotNull final MemoryHandle memory) throws InterruptedException {
        final List<Integer> order = new ArrayList<>();
        for (int position = 0; position < functions.size(); position++) {
            order.add(position * 17 % functions.size());
        }
        final AtomicInteger cursor = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch start = new CountDownLatch(1);
        final List<Thread> threads = new ArrayList<>();
        for (int worker = 0; worker < ENCODER_THREADS; worker++) {
            final Thread thread = new Thread(() -> {
                try {
                    if (!start.await(WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
                        throw new AssertionError("encoder start was not released within " + WAIT_MILLIS + " ms");
                    }
                    int position;
                    while ((position = cursor.getAndIncrement()) < order.size()) {
                        final int index = order.get(position);
                        encodeBody(functions.get(index), index, functions, memory);
                    }
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    failure.compareAndSet(null, interrupted);
                } catch (final Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                }
            }, "wasm-scenario-" + worker);
            thread.setDaemon(true);
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        for (final Thread thread : threads) {
            thread.join(WAIT_MILLIS);
            assertThat(thread.isAlive()).as("encoder thread %s ended", thread.getName()).isFalse();
        }
        assertThat(failure.get()).isNull();
    }

    /**
     * Encodes one body containing a block, memory round trip and optional direct call.
     *
     * @param deferred function whose body is encoded
     * @param index declaration index and literal addend
     * @param functions all deferred functions
     * @param memory shared module memory
     */
    private static void encodeBody(@NotNull final DeferredFunction deferred,
            final int index,
            @NotNull final List<DeferredFunction> functions,
            @NotNull final MemoryHandle memory) {
        deferred.encode(code -> {
            final Local value = code.param(0);
            code.block(BlockType.empty(), block -> block.localGet(value)
                    .i32Const(index)
                    .i32Add()
                    .localSet(value));
            code.i32Const(0)
                    .localGet(value)
                    .memory(MemoryOp.I32_STORE, memory, new MemArg(2, 0))
                    .i32Const(0)
                    .memory(MemoryOp.I32_LOAD, memory, new MemArg(2, 0));
            if (index > 0) {
                code.call(functions.get(index - 1).handle());
            }
        });
    }
}

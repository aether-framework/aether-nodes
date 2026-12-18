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

package de.splatgames.aether.nodes.benchmarks.wasm;

import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Measures deterministic WebAssembly body encoding sequentially and through deferred parallel work.
 *
 * <p>Each function sums its input down to one in a structured loop, round-trips the result through one shared memory
 * and invokes the preceding function when present. The full state declares 20,000 functions; every invocation builds
 * a fresh module, including declarations, checked bodies and final section layout.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class WasmEncodeBenchmark {

    /**
     * Function count used by the full benchmark.
     */
    private static final int FUNCTION_COUNT = 20_000;

    /**
     * Number of daemon encoding workers.
     */
    private static final int THREADS = 4;

    /**
     * Bound for each deferred body task.
     */
    private static final long TASK_SECONDS = 60L;

    /**
     * Number of functions selected for this benchmark state.
     */
    private final int functions;

    /**
     * Trial-owned worker pool, present between setup and teardown.
     */
    @Nullable
    private ExecutorService executor;

    /**
     * Creates the full benchmark state.
     */
    public WasmEncodeBenchmark() {
        this(FUNCTION_COUNT);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param functions positive function count
     * @throws IllegalArgumentException if {@code functions} is less than one
     */
    WasmEncodeBenchmark(final int functions) {
        if (functions < 1) {
            throw new IllegalArgumentException("functions must be at least 1: " + functions);
        }
        this.functions = functions;
    }

    /**
     * Creates the fixed daemon worker pool once per JMH trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final AtomicInteger serial = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(THREADS, task -> {
            final Thread thread = new Thread(task, "wasm-encode-" + serial.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Stops every worker and requires termination within ten seconds.
     *
     * @throws IllegalStateException if setup did not run, the wait is interrupted or workers do not terminate
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final ExecutorService current = requireExecutor();
        current.shutdownNow();
        try {
            if (!current.awaitTermination(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "the WebAssembly benchmark workers did not terminate within 10 seconds");
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "interrupted while stopping the WebAssembly benchmark workers", interrupted);
        } finally {
            this.executor = null;
        }
    }

    /**
     * Builds every body on the benchmark thread.
     *
     * @return complete module size in bytes
     */
    @Benchmark
    public int buildSequential() {
        return sequentialBytes().length;
    }

    /**
     * Builds one body per bounded worker-pool task.
     *
     * @return complete module size in bytes
     * @throws IllegalStateException if setup did not run or a body task fails, times out or is interrupted
     */
    @Benchmark
    public int buildDeferredParallel() {
        return parallelBytes().length;
    }

    /**
     * Builds and returns the sequential module for smoke-test byte comparison.
     *
     * @return complete deterministic module bytes
     */
    byte @NotNull [] sequentialBytes() {
        final BuildState state = declareModule();
        for (int index = 0; index < state.functions().size(); index++) {
            body(state.functions().get(index), index, state.functions(), state.memory());
        }
        return state.module().build().bytes();
    }

    /**
     * Builds and returns the parallel module for smoke-test byte comparison.
     *
     * @return complete deterministic module bytes
     * @throws IllegalStateException if setup did not run or a body task fails, times out or is interrupted
     */
    byte @NotNull [] parallelBytes() {
        final ExecutorService current = requireExecutor();
        final BuildState state = declareModule();
        final List<Future<?>> futures = new ArrayList<>(state.functions().size());
        for (int index = 0; index < state.functions().size(); index++) {
            final int functionIndex = index;
            futures.add(current.submit(() -> body(
                    state.functions().get(functionIndex),
                    functionIndex,
                    state.functions(),
                    state.memory())));
        }
        for (final Future<?> future : futures) {
            await(future);
        }
        return state.module().build().bytes();
    }

    /**
     * Declares one memory and every deferred function in stable index order.
     *
     * @return module state ready for body encoding
     */
    @NotNull
    private BuildState declareModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", new MemoryType(Limits.of(1)));
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        final List<DeferredFunction> deferred = new ArrayList<>(this.functions);
        for (int index = 0; index < this.functions; index++) {
            deferred.add(module.deferredFunction("f" + index, type));
        }
        final FuncHandle run = deferred.getLast().handle();
        module.exportFunction("run", run);
        return new BuildState(module, List.copyOf(deferred), memory);
    }

    /**
     * Emits one benchmark body with the measured control, memory and call mix.
     *
     * @param deferred destination deferred function
     * @param index declaration index
     * @param functions every deferred function in declaration order
     * @param memory shared memory
     */
    private static void body(@NotNull final DeferredFunction deferred,
            final int index,
            @NotNull final List<DeferredFunction> functions,
            @NotNull final MemoryHandle memory) {
        deferred.encode(code -> body(code, index, functions, memory));
    }

    /**
     * Writes one benchmark body's exact instruction sequence.
     *
     * @param code destination instruction builder
     * @param index declaration index
     * @param functions every deferred function in declaration order
     * @param memory shared memory
     */
    private static void body(@NotNull final CodeBuilder code,
            final int index,
            @NotNull final List<DeferredFunction> functions,
            @NotNull final MemoryHandle memory) {
        final Local n = code.param(0);
        final Local total = code.newLocal(NumType.I32, "total");
        code.block(BlockType.empty(), exit -> exit.loop(BlockType.empty(), again -> again
                .localGet(n).i32Eqz().brIf(exit.breakLabel())
                .localGet(total).localGet(n).i32Add().localSet(total)
                .localGet(n).i32Const(1).i32Sub().localSet(n)
                .br(again.breakLabel())));
        code.i32Const(0)
                .localGet(total)
                .memory(MemoryOp.I32_STORE, memory, new MemArg(2, 0))
                .i32Const(0)
                .memory(MemoryOp.I32_LOAD, memory, new MemArg(2, 0));
        if (index > 0) {
            code.call(functions.get(index - 1).handle());
        }
    }

    /**
     * Waits for one body task under the benchmark's finite bound.
     *
     * @param future submitted body task
     * @throws IllegalStateException if the task fails, times out or the wait is interrupted
     */
    private static void await(@NotNull final Future<?> future) {
        try {
            future.get(TASK_SECONDS, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for a WebAssembly body", interrupted);
        } catch (final ExecutionException failure) {
            throw new IllegalStateException("a WebAssembly body task failed", failure.getCause());
        } catch (final TimeoutException timeout) {
            throw new IllegalStateException(
                    "a WebAssembly body task did not finish within " + TASK_SECONDS + " seconds",
                    timeout);
        }
    }

    /**
     * Returns the trial worker pool after checking setup state.
     *
     * @return active executor
     * @throws IllegalStateException if setup did not run or teardown already completed
     */
    @NotNull
    private ExecutorService requireExecutor() {
        final ExecutorService current = this.executor;
        if (current == null) {
            throw new IllegalStateException("the WebAssembly benchmark is not set up");
        }
        return current;
    }

    /**
     * Carries one fully declared benchmark module into an encoding strategy.
     *
     * @param module destination module
     * @param functions deferred functions in declaration order
     * @param memory shared memory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BuildState(@NotNull WasmModuleBuilder module,
            @NotNull List<DeferredFunction> functions,
            @NotNull MemoryHandle memory) {

        /**
         * Copies the function list and rejects absent components.
         *
         * @throws NullPointerException if a component or function is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private BuildState {
            java.util.Objects.requireNonNull(module, "module");
            functions = List.copyOf(functions);
            java.util.Objects.requireNonNull(memory, "memory");
        }
    }
}

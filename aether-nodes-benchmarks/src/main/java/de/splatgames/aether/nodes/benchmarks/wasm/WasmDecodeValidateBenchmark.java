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

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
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
import org.openjdk.jmh.annotations.Warmup;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * Measures decoding, validation and their combined cost for one large generated module.
 *
 * <p>The full benchmark contains 65,536 sequential functions. Trial setup constructs the deterministic bytes once and
 * retains one decoded module so the validation benchmark excludes decoding.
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
public class WasmDecodeValidateBenchmark {

    /**
     * Function count used by the full benchmark.
     */
    private static final int FUNCTION_COUNT = 65_536;

    /**
     * Function count selected for this benchmark state.
     */
    private final int functions;

    /**
     * Deterministic encoded module initialized for the trial.
     */
    private byte @Nullable [] bytes;

    /**
     * Decoded module retained for validation-only measurements.
     */
    @Nullable
    private DecodedModule module;

    /**
     * Creates the full benchmark state.
     */
    public WasmDecodeValidateBenchmark() {
        this(FUNCTION_COUNT);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param functions positive function count
     * @throws IllegalArgumentException if {@code functions} is less than one
     */
    WasmDecodeValidateBenchmark(final int functions) {
        if (functions < 1) {
            throw new IllegalArgumentException("functions must be at least 1: " + functions);
        }
        this.functions = functions;
    }

    /**
     * Builds and decodes the deterministic module once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.bytes = new WasmEncodeBenchmark(this.functions).sequentialBytes();
        this.module = WasmReader.read(this.bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }

    /**
     * Decodes the retained module bytes.
     *
     * @return number of decoded function bodies
     */
    @Benchmark
    public int decode() {
        return WasmReader.read(requireBytes(), WasmFeatures.wasm3()).moduleOrThrow().functions().size();
    }

    /**
     * Validates the retained decoded module.
     *
     * @return number of validation problems
     */
    @Benchmark
    public int validate() {
        return WasmValidator.validate(requireModule(), WasmFeatures.wasm3()).size();
    }

    /**
     * Decodes and then validates the retained bytes.
     *
     * @return number of validation problems
     */
    @Benchmark
    public int decodeAndValidate() {
        final DecodedModule decoded = WasmReader.read(requireBytes(), WasmFeatures.wasm3()).moduleOrThrow();
        return WasmValidator.validate(decoded, WasmFeatures.wasm3()).size();
    }

    /**
     * Returns a copy of the trial module bytes for smoke tests.
     *
     * @return fresh complete module bytes
     * @throws IllegalStateException if setup did not run
     */
    byte @NotNull [] moduleBytes() {
        final byte[] current = requireBytes();
        return Arrays.copyOf(current, current.length);
    }

    /**
     * Returns the initialized module bytes.
     *
     * @return trial-owned module bytes
     * @throws IllegalStateException if setup did not run
     */
    private byte @NotNull [] requireBytes() {
        final byte[] current = this.bytes;
        if (current == null) {
            throw new IllegalStateException("the WebAssembly decode benchmark is not set up");
        }
        return current;
    }

    /**
     * Returns the initialized decoded module.
     *
     * @return retained immutable decoded module
     * @throws IllegalStateException if setup did not run
     */
    @NotNull
    private DecodedModule requireModule() {
        final DecodedModule current = this.module;
        if (current == null) {
            throw new IllegalStateException("the WebAssembly decode benchmark is not set up");
        }
        return current;
    }
}

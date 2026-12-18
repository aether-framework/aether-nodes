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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.internal.ModuleDecoder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Decodes untrusted WebAssembly 3.0 binaries into immutable offset-preserving models.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmReader :
 * final WasmModuleBuilder builder = WasmModuleBuilder.create();
 * final FuncHandle answer = builder.function(
 *         "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
 * builder.exportFunction("answer", answer);
 * final DecodeResult result = WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3());
 * final DecodedModule module = result.moduleOrThrow();
 * return result.isSuccess() + " " + module.exports().getFirst().name() + " " + module.functions().size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Arbitrary byte content never escapes as a Java exception. The first binary-grammar, feature or resource error stops
 * decoding and appears as the final problem with a null module. Feature profiles gate binary encodings, not only their
 * decoded values: long-form reference prefixes require function references, and expression element-segment flag
 * {@code 4} requires reference types. Malformed or repeated name custom sections produce {@code AN0758} warnings and
 * do not invalidate the core module. Null arguments are API misuse, and cancellation propagates as
 * {@link de.splatgames.aether.nodes.control.CancelledException} rather than becoming a problem.
 *
 * <p>The input-length limit is checked before any copy. Accepted input is copied once, so later caller mutation cannot
 * affect the result. Decoding is iterative and linear in the byte length. Cancellation is polled at every section and
 * code entry and after every 65,536 counted elements or checked instructions.
 *
 * <h2>Thread safety</h2>
 * The utility is stateless and thread-safe. Concurrent calls share no mutable decoder state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodeLimits
 * @see DecodeResult
 * @see de.splatgames.aether.nodes.wasm.validate.WasmValidator
 */
public final class WasmReader {

    /**
     * Prevents construction of the static facade.
     */
    private WasmReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Decodes with {@link DecodeLimits#defaults()} and {@link Cancellation#NONE}.
     *
     * @param bytes the untrusted complete module bytes
     * @param features the explicit encoding feature profile
     * @return success with an immutable module or failure with one terminal error
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static DecodeResult read(@NotNull final byte @NotNull [] bytes, @NotNull final WasmFeatures features) {
        return read(bytes, features, DecodeLimits.defaults(), Cancellation.NONE);
    }

    /**
     * Decodes with explicit resource limits and cooperative cancellation.
     *
     * @param bytes the untrusted complete module bytes
     * @param features the explicit encoding feature profile
     * @param limits the decoder resource bounds
     * @param cancellation the token polled at documented bounded intervals
     * @return success with an immutable module and warnings, or failure with warnings followed by one terminal error
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if {@code cancellation} requests cancellation at a
     * poll point
     */
    @NotNull
    public static DecodeResult read(@NotNull final byte @NotNull [] bytes, @NotNull final WasmFeatures features,
                                    @NotNull final DecodeLimits limits,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(features, "features");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(cancellation, "cancellation");
        if (bytes.length > limits.maxModuleBytes()) {
            final WasmProblem problem = new WasmProblem(
                    WasmCodes.DECODE_LIMIT_EXCEEDED,
                    0,
                    List.of(
                            Arg.text("limit", "module size in bytes"),
                            Arg.number("actual", bytes.length),
                            Arg.number("maximum", limits.maxModuleBytes())));
            return new DecodeResult(null, List.of(problem));
        }
        return new ModuleDecoder(bytes.clone(), features, limits, cancellation).decode();
    }
}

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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.DecodeLimits;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Validates the WebAssembly 3.0 validity rules of an already decoded binary module.
 *
 * <h2>Usage</h2>
 * {@link WasmReader} first checks the binary grammar and retains a lossless immutable model. Validation then checks
 * type definitions, module declarations, constant expressions and every function body. A module is valid for the
 * selected features exactly when the returned list contains no
 * {@link de.splatgames.aether.nodes.diagnostic.Severity#ERROR} problem. The default profile may
 * still return {@code AN0760} implementation-limit warnings.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmValidator :
 * final WasmModuleBuilder builder = WasmModuleBuilder.create();
 * final FuncHandle answer = builder.function(
 *         "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
 * builder.exportFunction("answer", answer);
 * final DecodedModule module = WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
 * final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm3());
 * final boolean valid = problems.stream().noneMatch(
 *         problem -> problem.severity() == de.splatgames.aether.nodes.diagnostic.Severity.ERROR);
 * return problems.isEmpty() + " " + valid;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Problems are immutable values in deterministic module-visiting order. The validator reports {@code AN0755} for a
 * disabled feature, {@code AN0756} for invalid code in a function body, {@code AN0757} for an invalid module-level
 * construct, {@code AN0760} or {@code AN0761} for the JavaScript-interface limits, and {@code AN0764} when a hard
 * validator resource bound stops the call. A function body or constant expression contributes at most its first typing
 * error. Independent module items continue after an error until {@link #MAX_ERRORS} error-severity problems have been
 * recorded. Warnings do not count toward that cap.
 *
 * <p>The requested features always control the result. If they differ from {@link DecodedModule#features()}, the
 * original bytes are decoded again with the requested profile and permissive decoder resource limits. A failed re-read
 * returns only its first error, normally {@code AN0755}; its warnings are not retained. Invalid module content is
 * represented by problems and does not throw.
 *
 * <h2>Limits</h2>
 * JavaScript-interface limits are warnings by default and become errors through the long overload. Operand-stack height
 * is bounded by {@link #MAX_OPERAND_STACK_HEIGHT}; subtype depth is bounded by
 * {@link WasmLimits#maxSubtypeDepth()}. Exceeding either bound adds {@code AN0764} as the final problem and stops
 * validation. Cooperative cancellation is checked on entry, at every function body, and after each 65,536 charged work
 * units. Cancellation throws {@link de.splatgames.aether.nodes.control.CancelledException} without returning a
 * partial list.
 *
 * <h2>Performance</h2>
 * For a module of {@code S} bytes and largest referenced function or aggregate arity {@code A}, validation takes
 * {@code O(S * (1 + A))} time. Retained state takes {@code O(S)} memory plus at most
 * {@code MAX_OPERAND_STACK_HEIGHT} operand references and one instruction's results. Declared locals remain run-length
 * encoded. Callers validating untrusted modules supply a deadline-backed {@link Cancellation}.
 *
 * <h2>Thread safety</h2>
 * Validation is stateless: every invocation owns its mutable stacks and index tables. A decoded module may be validated
 * concurrently by any number of threads. Returned lists and their problems are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedModule
 * @see WasmReader
 */
public final class WasmValidator {

    /**
     * Largest number of error-severity problems returned by one validation call.
     */
    public static final int MAX_ERRORS = 100;

    /**
     * Largest explicit operand-stack height tracked for one function body or constant expression.
     */
    public static final int MAX_OPERAND_STACK_HEIGHT = 1_000_000;

    /**
     * Prevents construction of the static facade.
     */
    private WasmValidator() {
        throw new AssertionError("no instances");
    }

    /**
     * Validates with the JavaScript-interface profile, warnings for its limits and no cancellation.
     *
     * <p>This form is exactly equivalent to calling the long overload with {@link WasmLimits#jsApi()},
     * {@code false}, and {@link Cancellation#NONE}.
     *
     * @param module decoded immutable module
     * @param features feature profile against which validity is checked
     * @return an immutable deterministic problem list; empty means valid without limit warnings
     * @throws NullPointerException if {@code module} or {@code features} is {@code null}
     * @see #validate(DecodedModule, WasmFeatures, WasmLimits, boolean, Cancellation)
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static List<WasmProblem> validate(@NotNull final DecodedModule module,
            @NotNull final WasmFeatures features) {
        return validate(module, features, WasmLimits.jsApi(), false, Cancellation.NONE);
    }

    /**
     * Validates with explicit implementation-limit and cancellation policies.
     *
     * <p>The result contains no more than {@link #MAX_ERRORS} errors and at most one implementation-limit problem per
     * measured limit kind. Setting {@code limitsAsErrors} changes {@code AN0760} warnings into {@code AN0761} errors;
     * it does not change WebAssembly validity rules or the hard operand-stack and subtype-depth bounds.
     *
     * @param module decoded immutable module
     * @param features feature profile against which validity is checked
     * @param limits JavaScript-interface limits and maximum subtype depth
     * @param limitsAsErrors whether implementation-limit excesses use error severity
     * @param cancellation cooperative cancellation token checked at bounded intervals
     * @return an immutable deterministic problem list
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed before or during
     *         validation
     */
    @NotNull
    @Unmodifiable
    public static List<WasmProblem> validate(@NotNull final DecodedModule module,
            @NotNull final WasmFeatures features,
            @NotNull final WasmLimits limits,
            final boolean limitsAsErrors,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(features, "features");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        DecodedModule selected = module;
        if (!features.equals(module.features())) {
            final DecodeLimits decodeLimits = DecodeLimits.defaults()
                    .withMaxModuleBytes(Long.MAX_VALUE)
                    .withMaxControlDepth(1_000_000)
                    .withMaxFunctionLocals(0xFFFF_FFFFL)
                    .withMaxNameSectionBytes(0);
            final DecodeResult decoded = WasmReader.read(module.bytes(), features, decodeLimits, cancellation);
            if (!decoded.isSuccess()) {
                return List.of(Objects.requireNonNull(decoded.findError(), "failed decode error"));
            }
            selected = Objects.requireNonNull(decoded.module(), "successful decoded module");
        }
        return new ModuleValidator(selected, features, limits, limitsAsErrors, cancellation).run();
    }
}

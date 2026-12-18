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
import com.dylibso.chicory.tools.wasm.Validate;
import com.dylibso.chicory.tools.wasm.Wast2Json;
import com.dylibso.chicory.tools.wasm.Wat2Wasm;
import com.dylibso.chicory.tools.wasm.WatParseException;
import com.dylibso.chicory.wasm.Parser;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Adapts Chicory's JVM-compiled wasm-tools validator and interpreter as an independent test oracle.
 *
 * <p>The first validation in a test JVM loads the bundled validator classes and is materially slower than subsequent
 * calls. The helper holds no mutable state; any caches are owned by Chicory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ChicoryOracle {

    /**
     * Prevents construction of the test oracle.
     */
    private ChicoryOracle() {
    }

    /**
     * Validates one binary module through wasm-tools.
     *
     * @param module the complete WebAssembly binary
     * @return {@code null} when accepted, otherwise the first line of the validation error
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @Nullable
    public static String validationError(@NotNull final byte @NotNull [] module) {
        Objects.requireNonNull(module, "module");
        final String error = wasmToolsValidationError(module);
        assertAgreement(module, error);
        return error;
    }

    /**
     * Compiles validated WebAssembly text to its deterministic binary representation.
     *
     * @param text the complete text-format module
     * @return the compiled binary module
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static byte @NotNull [] wat(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final byte[] module = Wat2Wasm.parse(text);
        assertAgreement(module, null);
        return module;
    }

    /**
     * Converts any number of text modules in one wasm-tools invocation.
     *
     * <p>Batching all modules into one script avoids paying wasm-tools startup once per module. Output modules are
     * returned in script order as {@code spec.0.wasm}, {@code spec.1.wasm}, and so on.
     *
     * @param directory caller-owned temporary directory
     * @param script complete WAST script containing zero or more modules
     * @return fresh module byte arrays in script order
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if temporary input or generated output cannot be read or written
     */
    @NotNull
    public static List<byte[]> wast(@NotNull final Path directory, @NotNull final String script) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(script, "script");
        final Path input = directory.resolve("spec.wast");
        final Path output = directory.resolve("wast-output");
        try {
            Files.writeString(input, script, StandardCharsets.UTF_8);
            Wast2Json.builder()
                    .withFile(input.toFile())
                    .withOutput(output.toFile())
                    .build()
                    .process();
            final List<byte[]> modules = new ArrayList<>();
            for (int index = 0; ; index++) {
                final Path module = output.resolve("spec." + index + ".wasm");
                if (!Files.isRegularFile(module)) {
                    break;
                }
                modules.add(Files.readAllBytes(module));
            }
            return List.copyOf(modules);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot convert WAST in " + directory, exception);
        }
    }

    /**
     * Gets the first wasm-tools validation error without applying the differential oracle.
     *
     * @param module complete binary module
     * @return first error line, or {@code null} when accepted
     */
    @Nullable
    private static String wasmToolsValidationError(@NotNull final byte @NotNull [] module) {
        try {
            Validate.validate(new ByteArrayInputStream(module));
            return null;
        } catch (final WatParseException exception) {
            final String message = exception.getMessage();
            if (message == null) {
                return exception.getClass().getSimpleName();
            }
            final int lineFeed = message.indexOf('\n');
            final int carriageReturn = message.indexOf('\r');
            final int end;
            if (lineFeed < 0) {
                end = carriageReturn < 0 ? message.length() : carriageReturn;
            } else if (carriageReturn < 0) {
                end = lineFeed;
            } else {
                end = Math.min(lineFeed, carriageReturn);
            }
            return message.substring(0, end);
        }
    }

    /**
     * Checks agreement between wasm-tools and the Nodes decoder and validator.
     *
     * @param module complete binary module
     * @param wasmToolsError first wasm-tools error, or {@code null} when accepted
     * @throws AssertionError when the two validity verdicts disagree
     */
    private static void assertAgreement(@NotNull final byte @NotNull [] module,
            @Nullable final String wasmToolsError) {
        final DecodeResult decoded = WasmReader.read(module, WasmFeatures.wasm3());
        final List<WasmProblem> problems = decoded.isSuccess()
                ? WasmValidator.validate(decoded.moduleOrThrow(), WasmFeatures.wasm3())
                : decoded.problems();
        final boolean nodesError = problems.stream()
                .anyMatch(problem -> problem.severity() == Severity.ERROR);
        final boolean webLimitWarning = problems.stream()
                .anyMatch(problem -> problem.code() == WasmCodes.WEB_LIMIT_EXCEEDED);
        if (wasmToolsError == null && nodesError) {
            throw new AssertionError("wasm-tools accepted but Nodes rejected: " + problems);
        }
        if (wasmToolsError != null && !nodesError && !webLimitWarning) {
            throw new AssertionError(
                    "wasm-tools rejected ('" + wasmToolsError + "') but Nodes accepted: " + problems);
        }
    }

    /**
     * Instantiates one binary module without imports.
     *
     * @param module the complete WebAssembly binary
     * @return the initialized Chicory instance
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    public static Instance instantiate(@NotNull final byte @NotNull [] module) {
        Objects.requireNonNull(module, "module");
        return Instance.builder(Parser.parse(module)).build();
    }

    /**
     * Instantiates a binary module and invokes one exported function.
     *
     * @param module the complete WebAssembly binary
     * @param export the exact export name
     * @param args raw machine-word arguments
     * @return the raw machine-word results in result order
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public static long @NotNull [] run(@NotNull final byte @NotNull [] module, @NotNull final String export,
                                @NotNull final long @NotNull ... args) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(export, "export");
        Objects.requireNonNull(args, "args");
        return instantiate(module).export(export).apply(args);
    }
}

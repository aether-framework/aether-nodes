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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Carries either an immutable decoded module or an ordered terminal decoding error, plus optional warnings.
 *
 * <p>A successful result has a non-null module and warnings only. A failed decoder result has zero or more warnings
 * followed by exactly one error; the public constructor enforces the broader invariant that a module is present exactly
 * when no error is present. The problem list is defensively copied. Instances are immutable and thread-safe.
 *
 * @param module the decoded module, or {@code null} when any problem has error severity
 * @param problems the deterministic warning and error sequence
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmReader
 */
public record DecodeResult(@Nullable DecodedModule module,
        @NotNull @Unmodifiable List<WasmProblem> problems) {

    /**
     * Copies the problem list and enforces the module/error invariant.
     *
     * @throws NullPointerException if {@code problems} or an element is {@code null}
     * @throws IllegalArgumentException if a module and an error are both present or both absent
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DecodeResult {
        problems = List.copyOf(problems);
        boolean hasError = false;
        for (final WasmProblem problem : problems) {
            if (problem.severity().isError()) {
                hasError = true;
                break;
            }
        }
        if ((module == null) != hasError) {
            throw new IllegalArgumentException("a decoded module is present exactly when no error problem is present");
        }
    }

    /**
     * Reports whether decoding produced a module.
     *
     * @return {@code true} exactly when {@link #module()} is non-null
     */
    @Contract(pure = true)
    public boolean isSuccess() {
        return module() != null;
    }

    /**
     * Finds the first error problem in deterministic order.
     *
     * @return the first error, or {@code null} for a successful result
     */
    @Nullable
    @Contract(pure = true)
    public WasmProblem findError() {
        for (final WasmProblem problem : problems()) {
            if (problem.severity().isError()) {
                return problem;
            }
        }
        return null;
    }

    /**
     * Returns the decoded module or crosses the fail-fast diagnostic boundary.
     *
     * @return the non-null decoded module
     * @throws DiagnosticException if decoding failed; the exception carries {@link #diagnostics()}
     */
    @NotNull
    public DecodedModule moduleOrThrow() {
        final DecodedModule decoded = module();
        if (decoded != null) {
            return decoded;
        }
        throw DiagnosticException.of(diagnostics(), null);
    }

    /**
     * Converts every problem to a locationless framework diagnostic in the same order.
     *
     * @return a fresh immutable diagnostic list
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        final List<Diagnostic> converted = new ArrayList<>(problems().size());
        for (final WasmProblem problem : problems()) {
            converted.add(problem.toDiagnostic());
        }
        return DiagnosticList.of(converted);
    }

    /**
     * Returns a bounded success flag and problem count.
     *
     * @return a compact result summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodeResult[success=" + isSuccess() + ", problems=" + problems().size() + ']';
    }
}

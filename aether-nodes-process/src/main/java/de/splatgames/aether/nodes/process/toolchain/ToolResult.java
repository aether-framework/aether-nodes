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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Represents the complete value result of one or more external-tool invocations.
 *
 * <h2>Variants</h2>
 * {@link Succeeded} means the tool exited with code zero and every declared output exists. {@link Failed} covers
 * launch, timeout, output-limit, ordinary non-zero exit, and missing-output failures. {@link Crashed} records a
 * tool-reported internal error or POSIX signal-shaped exit. {@link Unavailable} means no usable installation could be
 * started. The
 * permitted set is frozen and supports exhaustive switches:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=invokeExternalTool :
 * final Invocation invocation = Invocation.builder(compiler)
 *         .arguments("-c", "-o", object.toString(), source.toString())
 *         .input(source)
 *         .output(object)
 *         .build();
 * final ToolResult result = InvocationRunner.builder().build().run(invocation);
 * return switch (result) {
 *     case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().size() + " file";
 *     case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
 *     case ToolResult.Crashed crashed -> "crashed";
 *     case ToolResult.Unavailable unavailable -> "missing " + unavailable.kind();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@code AN0785} reports unavailability, {@code AN0787} rejected generated code, {@code AN0788} a warning about
 * generated code, {@code AN0789} a crash, {@code AN0790} an undefined linker symbol, and {@code AN0791} unparsed
 * failed-run output. Results are immutable and
 * thread-safe. Their generated equality includes the identity of {@link ExecResult}; operation results are not intended
 * as map keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InvocationRunner
 */
public sealed interface ToolResult permits ToolResult.Succeeded, ToolResult.Failed, ToolResult.Crashed,
        ToolResult.Unavailable {

    /**
     * Returns diagnostics in stable tool and invocation order.
     *
     * @return immutable diagnostic sequence
     */
    @NotNull
    @Unmodifiable
    List<Diagnostic> diagnostics();

    /**
     * Reports whether every requested invocation succeeded.
     *
     * @return {@code true} only for {@link Succeeded}
     */
    @Contract(pure = true)
    default boolean succeeded() {
        return this instanceof Succeeded;
    }

    /**
     * Builds an unavailable result from an ordered discovery report.
     *
     * <p>The {@code AN0785} diagnostic includes at most sixteen rejected candidates, an omitted count, and installation
     * help. Accepted candidates are not repeated.
     *
     * @param kind required tool kind
     * @param candidates ordered discovery candidates
     * @return a new unavailable value
     * @throws NullPointerException if {@code kind}, {@code candidates}, or an element is {@code null}
     */
    @NotNull
    static Unavailable unavailable(@NotNull final ToolKind kind, @NotNull final List<ProbeCandidate> candidates) {
        Objects.requireNonNull(kind, "kind");
        final List<ProbeCandidate> snapshot = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
        Diagnostic.Builder builder = Diagnostic.builder(
                ToolchainCodes.TOOL_UNAVAILABLE,
                ToolchainCodes.TOOL_UNAVAILABLE.template().bind(Arg.code("tool", kind.programName())));
        final int maximumNotes = 16;
        int rejected = 0;
        int shown = 0;
        for (final ProbeCandidate candidate : snapshot) {
            if (!candidate.accepted()) {
                rejected++;
                if (shown < maximumNotes) {
                    builder = builder.note(
                            candidate.source() + ": " + candidate.path() + ": " + candidate.reason());
                    shown++;
                }
            }
        }
        if (rejected > shown) {
            builder = builder.note("and " + (rejected - shown) + " more");
        }
        builder = builder.help("install it, put it on PATH, or configure its location");
        return new Unavailable(List.of(builder.build()), kind);
    }

    /**
     * Reports a zero exit for which every declared output exists.
     *
     * @param outputs absolute declared outputs in declaration order
     * @param diagnostics tool diagnostics, normally warnings
     * @param exec underlying settled execution
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Succeeded(@NotNull @Unmodifiable List<Path> outputs,
            @NotNull @Unmodifiable List<Diagnostic> diagnostics,
            @NotNull ExecResult exec) implements ToolResult {

        /**
         * Snapshots all collections and rejects absent components.
         *
         * @throws NullPointerException if a component or collection element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Succeeded {
            outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            Objects.requireNonNull(exec, "exec");
        }
    }

    /**
     * Reports an invocation that ran or settled but did not satisfy success conditions.
     *
     * <p>The diagnostic list contains at least one {@link de.splatgames.aether.nodes.diagnostic.Severity#ERROR} or
     * {@link de.splatgames.aether.nodes.diagnostic.Severity#BUG} when produced by {@link InvocationRunner}.
     *
     * @param diagnostics deterministic failure diagnostics
     * @param exec underlying settled execution
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull @Unmodifiable List<Diagnostic> diagnostics,
            @NotNull ExecResult exec) implements ToolResult {

        /**
         * Snapshots diagnostics and rejects absent components.
         *
         * @throws NullPointerException if a component or diagnostic is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            Objects.requireNonNull(exec, "exec");
        }
    }

    /**
     * Reports a tool's own internal error or signal-shaped termination.
     *
     * @param diagnostics crash diagnostics, headed by {@code AN0789}
     * @param exec underlying settled execution
     * @param preservedInputs reproduction directory, or {@code null} when preservation was disabled or failed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Crashed(@NotNull @Unmodifiable List<Diagnostic> diagnostics,
            @NotNull ExecResult exec,
            @Nullable Path preservedInputs) implements ToolResult {

        /**
         * Snapshots diagnostics and rejects required absent components.
         *
         * @throws NullPointerException if {@code diagnostics}, a diagnostic, or {@code exec} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Crashed {
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            Objects.requireNonNull(exec, "exec");
        }
    }

    /**
     * Reports that no usable installation of a required tool is available.
     *
     * @param diagnostics immutable {@code AN0785} diagnostics
     * @param kind unavailable tool kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unavailable(@NotNull @Unmodifiable List<Diagnostic> diagnostics,
            @NotNull ToolKind kind) implements ToolResult {

        /**
         * Snapshots diagnostics and rejects absent components.
         *
         * @throws NullPointerException if a component or diagnostic is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unavailable {
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            Objects.requireNonNull(kind, "kind");
        }
    }
}

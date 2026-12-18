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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs immutable tool invocations and converts every external failure into a {@link ToolResult} value.
 *
 * <h2>Usage</h2>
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
 * <h2>Results and diagnostics</h2>
 * A failed tool run is a value, not an exception. {@code AN0785} reports an unavailable installation, {@code AN0787}
 * rejected generated code, {@code AN0788} a warning about generated code, {@code AN0789} a crash, {@code AN0790} an
 * undefined linker symbol, and {@code AN0791} unparsed output. Cancellation is not a diagnostic failure and throws
 * {@link CancelledException}; interruption keeps the thread interrupt flag set and follows the same path. Exceptions
 * from a caller-supplied parser, mapper, or demangler propagate after private temporary files have been removed.
 *
 * <h2>Response files and preservation</h2>
 * Long GNU-style command lines can move operation arguments into a private UTF-8 response file. The installation prefix
 * remains on the command line. A configured preservation parent receives bounded reproduction bundles for crashes and
 * failed generated-code runs; successful runs are never preserved.
 *
 * <h2>Thread safety</h2>
 * Runners are immutable and thread-safe. Concurrent runs are independent. Builders are reusable and confined to one
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invocation
 * @see ToolResult
 */
public final class InvocationRunner {

    /**
     * Default tool completion timeout of ten minutes.
     */
    @NotNull
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);

    /**
     * Maximum entries removed from one private response-file directory.
     */
    private static final int TEMP_CLEANUP_ENTRIES = 1_024;

    /**
     * Execution and capture limits.
     */
    @NotNull
    private final ExecLimits limits;

    /**
     * Optional caller-owned parent for failure reproductions.
     */
    @Nullable
    private final Path preservedInputsDirectory;

    /**
     * Copies one builder snapshot.
     *
     * @param builder source builder
     */
    private InvocationRunner(@NotNull final Builder builder) {
        this.limits = builder.limits;
        this.preservedInputsDirectory = builder.preservedInputsDirectory == null
                ? null
                : builder.preservedInputsDirectory.toAbsolutePath().normalize();
    }

    /**
     * Returns execution defaults with the tool timeout set to ten minutes.
     *
     * @return immutable limits retaining default capture, output, kill, and drain bounds
     */
    @NotNull
    @Contract(pure = true)
    public static ExecLimits defaultLimits() {
        return ExecLimits.defaults().withTimeout(DEFAULT_TIMEOUT);
    }

    /**
     * Creates a reusable builder with default limits and no preservation directory.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Runs one invocation without a cancellation request.
     *
     * @param invocation immutable invocation
     * @return settled tool result
     * @throws NullPointerException if {@code invocation} is {@code null}
     * @throws CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public ToolResult run(@NotNull final Invocation invocation) {
        return this.run(invocation, Cancellation.NONE);
    }

    /**
     * Runs one invocation with cooperative cancellation.
     *
     * <p>The token is checked before response-file work and passed to process execution. A cancelled or interrupted run
     * throws rather than returning a failed result. Caller callback exceptions propagate.
     *
     * @param invocation immutable invocation
     * @param cancellation cooperative cancellation token
     * @return settled tool result
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation or interruption is observed
     */
    @Blocking
    @NotNull
    public ToolResult run(@NotNull final Invocation invocation,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        Path temporary = null;
        try {
            final ResponseFiles.Plan plan = ResponseFiles.plan(OsFamily.current(), invocation);
            List<String> arguments = invocation.arguments();
            if (plan.responseFileText() != null) {
                try {
                    temporary = TempDirectories.create("aether-nodes-tool");
                    final Path responseFile = temporary.resolve(ResponseFiles.FILE_NAME);
                    Files.writeString(responseFile, plan.responseFileText(), StandardCharsets.UTF_8);
                    final List<String> substituted = new ArrayList<>(plan.arguments().size());
                    for (final String argument : plan.arguments()) {
                        substituted.add(argument.equals("@" + ResponseFiles.FILE_NAME)
                                ? "@" + responseFile
                                : argument);
                    }
                    arguments = List.copyOf(substituted);
                } catch (final IOException | SecurityException exception) {
                    arguments = invocation.arguments();
                }
            }
            Command command = invocation.tool().command(arguments)
                    .withEnvironment(invocation.environment())
                    .withStdin(invocation.stdin());
            if (invocation.workingDirectory() != null) {
                command = command.withDirectory(invocation.workingDirectory());
            }
            final ExecResult exec = Exec.run(command, this.limits, cancellation);
            if (exec.outcome() instanceof ExecOutcome.Cancelled) {
                cancellation.checkCancelled();
                throw CancelledException.shared();
            }
            return ResultDiagnostics.classify(
                    invocation, exec, OsFamily.current(), this.preservedInputsDirectory);
        } finally {
            if (temporary != null) {
                TempDirectories.deleteRecursively(temporary, TEMP_CLEANUP_ENTRIES);
            }
        }
    }

    /**
     * Runs a non-empty invocation sequence in order without a cancellation request.
     *
     * @param invocations immutable invocation values in execution order
     * @return combined success or the first non-success with earlier diagnostics prepended
     * @throws NullPointerException if {@code invocations} or an element is {@code null}
     * @throws IllegalArgumentException if {@code invocations} is empty
     * @throws CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public ToolResult runAll(@NotNull final List<Invocation> invocations) {
        return this.runAll(invocations, Cancellation.NONE);
    }

    /**
     * Runs a non-empty invocation sequence in order and stops at the first non-success result.
     *
     * <p>When every run succeeds, outputs and diagnostics are concatenated in invocation order and the final execution
     * is retained. On failure, diagnostics from earlier successful runs precede the failing result's diagnostics.
     *
     * @param invocations immutable invocation values in execution order
     * @param cancellation cooperative cancellation token checked before each run
     * @return combined success or first non-success result
     * @throws NullPointerException if an argument or invocation is {@code null}
     * @throws IllegalArgumentException if {@code invocations} is empty
     * @throws CancelledException if cancellation or interruption is observed
     */
    @Blocking
    @NotNull
    public ToolResult runAll(@NotNull final List<Invocation> invocations,
            @NotNull final Cancellation cancellation) {
        final List<Invocation> snapshot = List.copyOf(Objects.requireNonNull(invocations, "invocations"));
        Objects.requireNonNull(cancellation, "cancellation");
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("invocations must not be empty");
        }
        final List<Path> outputs = new ArrayList<>();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        ExecResult last = null;
        for (final Invocation invocation : snapshot) {
            final ToolResult result = this.run(invocation, cancellation);
            if (result instanceof ToolResult.Succeeded succeeded) {
                outputs.addAll(succeeded.outputs());
                diagnostics.addAll(succeeded.diagnostics());
                last = succeeded.exec();
                continue;
            }
            return prepend(result, diagnostics);
        }
        return new ToolResult.Succeeded(outputs, diagnostics, Objects.requireNonNull(last, "last"));
    }

    /**
     * Returns the immutable execution limits applied to every run.
     *
     * @return configured limits
     */
    @NotNull
    @Contract(pure = true)
    public ExecLimits limits() {
        return this.limits;
    }

    /**
     * Returns the caller-owned failure-preservation parent.
     *
     * @return absolute normalized path, or {@code null} when preservation is disabled
     */
    @Nullable
    @Contract(pure = true)
    public Path preservedInputsDirectory() {
        return this.preservedInputsDirectory;
    }

    /**
     * Returns a bounded configuration summary.
     *
     * @return timeout and preservation-enabled state
     */
    @NotNull
    @Override
    public String toString() {
        final Duration timeout = this.limits.timeout();
        return "InvocationRunner[timeout=" + (timeout == null ? "none" : formatDuration(timeout))
                + ", preserve=" + (this.preservedInputsDirectory != null) + ']';
    }

    /**
     * Prepends earlier successful diagnostics while retaining the failure variant's other components.
     *
     * @param result first non-success result
     * @param earlier diagnostics from earlier successful runs
     * @return result with deterministic combined diagnostics
     */
    @NotNull
    private static ToolResult prepend(@NotNull final ToolResult result,
            @NotNull final List<Diagnostic> earlier) {
        if (earlier.isEmpty()) {
            return result;
        }
        final List<Diagnostic> combined = new ArrayList<>(earlier.size() + result.diagnostics().size());
        combined.addAll(earlier);
        combined.addAll(result.diagnostics());
        return switch (result) {
            case ToolResult.Failed failed -> new ToolResult.Failed(combined, failed.exec());
            case ToolResult.Crashed crashed ->
                    new ToolResult.Crashed(combined, crashed.exec(), crashed.preservedInputs());
            case ToolResult.Unavailable unavailable -> new ToolResult.Unavailable(combined, unavailable.kind());
            case ToolResult.Succeeded succeeded ->
                    new ToolResult.Succeeded(succeeded.outputs(), combined, succeeded.exec());
        };
    }

    /**
     * Formats a duration without locale-dependent numbers.
     *
     * @param duration configured duration
     * @return seconds, milliseconds, microseconds, or nanoseconds
     */
    @NotNull
    private static String formatDuration(@NotNull final Duration duration) {
        final long nanoseconds = duration.toNanos();
        if (nanoseconds % 1_000_000_000L == 0) {
            return nanoseconds / 1_000_000_000L + " s";
        }
        if (nanoseconds % 1_000_000L == 0) {
            return nanoseconds / 1_000_000L + " ms";
        }
        if (nanoseconds % 1_000L == 0) {
            return nanoseconds / 1_000L + " µs";
        }
        return nanoseconds + " ns";
    }

    /**
     * Builds immutable runner snapshots.
     *
     * <p>Builders are reusable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see InvocationRunner#builder()
     */
    public static final class Builder {

        /**
         * Current execution limits.
         */
        @NotNull
        private ExecLimits limits = defaultLimits();

        /**
         * Current optional preservation parent.
         */
        @Nullable
        private Path preservedInputsDirectory;

        /**
         * Creates a builder with tool invocation defaults.
         */
        private Builder() {
        }

        /**
         * Selects execution and capture limits.
         *
         * @param limits immutable execution limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder limits(@NotNull final ExecLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Selects or disables caller-owned failure reproduction storage.
         *
         * @param directory preservation parent, or {@code null} to disable preservation
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder preserveFailedInputs(@Nullable final Path directory) {
            this.preservedInputsDirectory = directory;
            return this;
        }

        /**
         * Builds an independent immutable runner snapshot.
         *
         * @return a new runner
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        public InvocationRunner build() {
            return new InvocationRunner(this);
        }
    }
}

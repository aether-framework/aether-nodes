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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.ControlCodes;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.PackageStep;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.build.internal.ExternalJobRequest;
import de.splatgames.aether.nodes.driver.build.internal.PackageRequest;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cache.KeyContributor;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputTargetFactory;
import de.splatgames.aether.nodes.driver.report.ReportCodes;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import de.splatgames.aether.nodes.json.JsonCodes;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.process.exec.ExecCodes;
import de.splatgames.aether.nodes.process.isolation.IsolationCodes;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.syntax.SyntaxCodes;
import de.splatgames.aether.nodes.tree.TreeCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runs a complete language compiler through deterministic command-line, planning, cache and output infrastructure.
 *
 * <h2>Level-one usage</h2>
 * A compiler that handles independent files needs only a language identity, extensions and a unit callback.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=simpleCompilerDriver :
 * final CompilerDriver driver = CompilerDriver.simple("calc", "1.0.0")
 *         .sourceExtension(".calc")
 *         .compileEach(DriverSnippets::compile)
 *         .anchor(DriverSnippets.class)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Configured usage</h2>
 * Advanced languages configure their typed options, scanners, key material, cache and output services explicitly.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configuredCompilerDriver :
 * final CompilerIdentity identity = new CompilerIdentity(
 *         "calc", "1.0.0", Digest.of(new byte[] {1}));
 * final CompilerDriver driver = CompilerDriver.builder(identity)
 *         .options(OptionSet.standard())
 *         .sources(InputScanner.extensions(".calc"))
 *         .compiler(DriverSnippets::compile, null)
 *         .keyMaterial((options, key) -> key.put("dialect", "strict"))
 *         .output((options, directory) -> OutputTarget.directory(directory.resolve("out")))
 *         .cache((options, directory) -> BuildCache.inMemory(0))
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Embedding</h2>
 * Streams, environment, working directory, cancellation and report placement belong to one immutable invocation.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=runInvocation :
 * final StringBuilder standardOut = new StringBuilder();
 * final StringBuilder standardError = new StringBuilder();
 * final DriverInvocation invocation = DriverInvocation.builder(List.of("--version"))
 *         .workingDirectory(projectDirectory)
 *         .stdout(standardOut)
 *         .stderr(standardError)
 *         .iceReportDirectory(projectDirectory.resolve("ice"))
 *         .build();
 * final DriverResult result = driver.run(invocation);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Exit codes</h2>
 * {@link ExitCode#SUCCESS} ({@code 0}) means the requested operation completed; {@link ExitCode#COMPILATION_FAILED}
 * ({@code 1}) means language diagnostics or promoted warnings failed it; {@link ExitCode#USAGE} ({@code 2}) means
 * command-line or input configuration was invalid; {@link ExitCode#ENVIRONMENT} ({@code 3}) means file, output or
 * diagnostics I/O failed; {@link ExitCode#INTERNAL_ERROR} ({@code 4}) means a compiler or driver bug; and
 * {@link ExitCode#CANCELLED} ({@code 130}) means cooperative cancellation. Multiple conditions fold by
 * {@link ExitCode#worst(ExitCode)}.
 *
 * <h2>Standard options</h2>
 * The standard option set controls diagnostic format, destination and colour; warning policy and limits; cache
 * location, verification and clean rebuilds; input includes and excludes; job count; output path; plan printing and
 * timings. Help, version, diagnostic explanations, plans and cache explanations are requested on standard output.
 * Diagnostics in human, short, raw, JSON Lines or SARIF form go to standard error or
 * {@code --diagnostics-output}. {@code --clean} recompiles every unit without reading the cache and still refreshes it.
 *
 * <h2>Watch mode</h2>
 * When the configured option set contains {@link StandardOptions#WATCH}, {@code --watch} takes a content baseline
 * before the first input scan, completes that build even when it has compilation, input, environment, or internal
 * errors, and then waits for edits. File-system events are hints: after a bounded debounce, the driver rescans the
 * fixed operand trees and compares SHA-256 content digests. Metadata-only changes and saves with identical bytes do not
 * rebuild. A later verified change cooperatively cancels a running build and starts the replacement when cancellation
 * completes.
 *
 * <p>A stat shortcut avoids hashing an old file again when its size, modification time, and provider identity are all
 * unchanged. A rewrite that deliberately preserves all three values is therefore detected only while the file remains
 * in the two-second racy window. At most 1,048,576 files and directories are tracked; later entries in the
 * deterministic walk are omitted.
 *
 * <p>Directory operands are watched recursively without following directory symbolic links below the operand. Explicit
 * file operands register only their parent, and a missing file can be detected when that parent exists. When directory
 * operands overlap, the first operand containing a path governs its exclusions. Output, cache, diagnostics and
 * internal-error-report paths below an operand are excluded, as are {@code .aether-nodes} metadata and configured
 * editor-file patterns. Files reached only through
 * {@link de.splatgames.aether.nodes.source.resource.ResourceResolver} outside the operands are not watched. A file link
 * is hashed through its target, but a target edit outside the watched trees needs another event to cause a rescan. A
 * deleted directory operand may likewise need another event before its removal is observed.
 *
 * <p>Platform watch failure reports {@code AN0870} and falls back to polling. Event loss reports {@code AN0871} on the
 * rebuild that follows the verifying rescan. Human, short and raw output place a changed-file separator before each
 * rebuild; JSON Lines and SARIF do not. A configured diagnostics file is replaced by every build and therefore contains
 * only the latest build. Watching ends only through {@link DriverInvocation#cancellation()}; a normal stop returns the
 * last build result with {@link ExitCode#CANCELLED}. Consequently, {@link #run(String[])} does not return in watch
 * mode. A monitoring failure instead appends {@code AN0852} and folds {@link ExitCode#INTERNAL_ERROR} into the last
 * result.
 *
 * <p>Timing, fallback and ignore behavior can be configured before building the driver:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=watchOptions :
 * final WatchOptions watch = WatchOptions.defaults()
 *         .withDebounce(Duration.ofMillis(100))
 *         .withIgnored(List.of("**" + "/*~", "**" + "/generated/**"));
 * final CompilerDriver driver = CompilerDriver.builder(identity)
 *         .sources(InputScanner.extensions(".calc"))
 *         .compiler(DriverSnippets::compile, null)
 *         .watchOptions(watch)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Failures and internal-error reports</h2>
 * Bad input, I/O failures, cancellation and compiler exceptions become a {@link DriverResult}; they do not escape.
 * Compile-job failures report {@code AN0850}, failures after existing errors also report {@code AN0851}, and facade
 * failures report {@code AN0852}. Infrastructure stack details report {@code AN1113}. The first successful report file
 * is returned by {@link DriverResult#iceReport()}; it includes environment identity, expanded arguments and the bounded
 * cause chain, so it may contain secrets. A {@link VirtualMachineError} other than stack exhaustion is reported on a
 * best-effort basis and rethrown because the JVM may no longer be trustworthy.
 *
 * <h2>Thread safety</h2>
 * Driver instances are immutable and thread-safe. Concurrent runs share only configured callbacks and factories. A run
 * creates its own source map, collector, session, cache and output target. Factories and key contributors run on the
 * calling thread; compiler, scanner, package and external-job callbacks may run on build workers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DriverInvocation
 * @see DriverMain
 */
@ApiStatus.NonExtendable
public interface CompilerDriver {

    /**
     * Starts the level-one builder for independent source files.
     *
     * @param language language name matching {@code [a-z][a-z0-9-]{0,63}}
     * @param version one-line version text
     * @return new reusable simple builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    static SimpleBuilder simple(@NotNull final String language, @NotNull final String version) {
        return new SimpleBuilder(language, version);
    }

    /**
     * Starts the fully configurable builder.
     *
     * @param identity immutable compiler identity
     * @return new reusable driver builder
     * @throws NullPointerException if {@code identity} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    static Builder builder(@NotNull final CompilerIdentity identity) {
        return new Builder(identity);
    }

    /**
     * Runs one command line with process defaults and no cancellation.
     *
     * <p>An effective {@code --watch} keeps waiting for changes and therefore never returns from this overload. Use an
     * overload with a cancellation token or invocation to stop watch mode cooperatively.
     *
     * @param args raw command-line arguments
     * @return complete run result
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the driver boundary
     */
    @Blocking
    @NotNull
    DriverResult run(@NotNull final String @NotNull [] args);

    /**
     * Runs one command line with process defaults and explicit cancellation.
     *
     * <p>When {@code --watch} is effective, cancellation ends monitoring and folds {@link ExitCode#CANCELLED} into the
     * last build result.
     *
     * @param args raw command-line arguments
     * @param cancellation cancellation token
     * @return complete run result
     * @throws NullPointerException if an argument or argument element is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the driver boundary
     */
    @Blocking
    @NotNull
    DriverResult run(@NotNull final String @NotNull [] args,
            @NotNull final Cancellation cancellation);

    /**
     * Runs expansion, parsing, scanning, planning and execution for an embedded invocation.
     *
     * <p>When {@code --watch} is effective, the method keeps every build and all appendable access on the calling
     * thread, waits for verified content changes between builds, and returns only after invocation cancellation or a
     * monitoring failure. Cancellation folds {@link ExitCode#CANCELLED} into the last build result; a monitoring
     * failure appends {@code AN0852} and folds {@link ExitCode#INTERNAL_ERROR}. The invocation appendables are never
     * closed.
     *
     * @param invocation immutable process-like invocation
     * @return complete run result for every ordinary failure or cancellation
     * @throws NullPointerException if {@code invocation} is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the driver boundary
     */
    @Blocking
    @NotNull
    DriverResult run(@NotNull final DriverInvocation invocation);

    /**
     * Computes a build plan without opening a cache or output target or running compile and package jobs.
     *
     * <p>Diagnostics and information requests use the invocation streams as in {@link #run(DriverInvocation)}, but the
     * plan itself is not printed. A run that stops before planning returns an empty plan.
     *
     * @param invocation immutable process-like invocation
     * @return deterministic planned job graph, or an empty plan when planning was not reached
     * @throws NullPointerException if {@code invocation} is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the driver boundary
     */
    @Blocking
    @NotNull
    BuildPlan plan(@NotNull final DriverInvocation invocation);

    /**
     * Returns the immutable option declarations parsed by every invocation.
     *
     * @return configured option set
     */
    @NotNull
    OptionSet options();

    /**
     * Returns the compiler identity used in cache keys and reports.
     *
     * @return immutable compiler identity
     */
    @NotNull
    CompilerIdentity identity();

    /**
     * Configures the level-one driver for independent files selected by extension.
     *
     * <p>Extensions and identity anchors append in call order. The compiler and user code registry are replaceable.
     * A builder is mutable, reusable and confined to one thread; {@link #build()} hashes code sources and does not
     * consume the builder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class SimpleBuilder {

        /**
         * Stores the language name validated at build time.
         */
        @NotNull
        private final String language;

        /**
         * Stores the version validated at build time.
         */
        @NotNull
        private final String version;

        /**
         * Stores appended source extensions.
         */
        @NotNull
        private final List<String> extensions = new ArrayList<>();

        /**
         * Stores the required independent-file compiler.
         */
        @Nullable
        private UnitCompiler<Void> compiler;

        /**
         * Stores explicitly appended identity anchors.
         */
        @NotNull
        private final List<Class<?>> anchors = new ArrayList<>();

        /**
         * Stores replaceable user diagnostic codes.
         */
        @NotNull
        private CodeRegistry codes = CodeRegistry.empty();

        /**
         * Stores identity text without performing blocking code-source hashing.
         *
         * @param language language name
         * @param version version text
         * @throws NullPointerException if an argument is {@code null}
         */
        private SimpleBuilder(@NotNull final String language, @NotNull final String version) {
            this.language = Objects.requireNonNull(language, "language");
            this.version = Objects.requireNonNull(version, "version");
        }

        /**
         * Appends one extension selected by the standard input scanner.
         *
         * @param extension extension including its leading dot
         * @return this builder
         * @throws NullPointerException if {@code extension} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public SimpleBuilder sourceExtension(@NotNull final String extension) {
            this.extensions.add(Objects.requireNonNull(extension, "extension"));
            return this;
        }

        /**
         * Replaces the compiler invoked once for each independent unit.
         *
         * @param compiler thread-safe unit compiler
         * @return this builder
         * @throws NullPointerException if {@code compiler} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public SimpleBuilder compileEach(@NotNull final UnitCompiler<Void> compiler) {
            this.compiler = Objects.requireNonNull(compiler, "compiler");
            return this;
        }

        /**
         * Appends a class whose code source contributes to compiler identity.
         *
         * @param compilerClass implementation anchor
         * @return this builder
         * @throws NullPointerException if {@code compilerClass} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public SimpleBuilder anchor(@NotNull final Class<?> compilerClass) {
            this.anchors.add(Objects.requireNonNull(compilerClass, "compilerClass"));
            return this;
        }

        /**
         * Replaces language diagnostic codes used by explanations, lints and cache replay.
         *
         * @param registry immutable user registry
         * @return this builder
         * @throws NullPointerException if {@code registry} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public SimpleBuilder codes(@NotNull final CodeRegistry registry) {
            this.codes = Objects.requireNonNull(registry, "registry");
            return this;
        }

        /**
         * Validates required configuration, hashes implementation code and creates an immutable driver.
         *
         * @return new compiler driver
         * @throws IllegalStateException if the compiler or an extension is missing
         * @throws IllegalArgumentException if identity text or an extension is invalid, a code clashes with a framework
         *         code, or an implementation anchor cannot be identified
         * @throws UncheckedIOException if an implementation code source cannot be read
         */
        @Blocking
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public CompilerDriver build() {
            final UnitCompiler<Void> selected = this.compiler;
            if (selected == null) {
                throw new IllegalStateException("compileEach is required");
            }
            if (this.extensions.isEmpty()) {
                throw new IllegalStateException("sourceExtension is required");
            }
            final String[] extensionsSnapshot = this.extensions.toArray(String[]::new);
            final InputScanner sources = InputScanner.extensions(extensionsSnapshot);
            final Class<?>[] identityAnchors = this.anchors.isEmpty()
                    ? new Class<?>[] {selected.getClass()}
                    : this.anchors.toArray(Class<?>[]::new);
            final CompilerIdentity identity = CompilerIdentity.of(this.language, this.version, identityAnchors);
            return CompilerDriver.builder(identity)
                    .sources(sources)
                    .compiler(selected, null)
                    .codes(this.codes)
                    .build();
        }
    }

    /**
     * Configures the complete compiler-driver facade.
     *
     * <p>Single-valued setters replace earlier values; external jobs and executors append. Each successful build copies
     * all collections, so the mutable builder remains reusable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Builder {

        /**
         * Stores immutable compiler identity.
         */
        @NotNull
        private final CompilerIdentity identity;

        /**
         * Stores replaceable option declarations.
         */
        @NotNull
        private OptionSet options = OptionSet.standard();

        /**
         * Stores required input scanning configuration.
         */
        @Nullable
        private InputScanner sources;

        /**
         * Stores optional dependency scanning.
         */
        @Nullable
        private UnitScanner scanner;

        /**
         * Stores required compiler and matching codec.
         */
        @Nullable
        private CompilerSetup<?> compiler;

        /**
         * Stores an explicit output factory, or {@code null} for the standard directory factory.
         */
        @Nullable
        private OutputTargetFactory output;

        /**
         * Stores an explicit cache factory, or {@code null} for the invocation-environment standard factory.
         */
        @Nullable
        private BuildCacheFactory cache;

        /**
         * Stores optional user key material.
         */
        @Nullable
        private KeyContributor keyMaterial;

        /**
         * Stores optional packaging configuration.
         */
        @Nullable
        private PackageRequest packaging;

        /**
         * Stores appended external jobs.
         */
        @NotNull
        private final List<ExternalJobRequest> external = new ArrayList<>();

        /**
         * Stores executors by unique registration name.
         */
        @NotNull
        private final Map<String, JobExecutor> executors = new LinkedHashMap<>();

        /**
         * Stores replaceable user diagnostic codes.
         */
        @NotNull
        private CodeRegistry codes = CodeRegistry.empty();

        /**
         * Stores immutable watch-mode configuration.
         */
        @NotNull
        private WatchOptions watchOptions = WatchOptions.defaults();

        /**
         * Stores the base diagnostics policy.
         */
        @NotNull
        private DiagnosticPolicy diagnosticPolicy = DiagnosticPolicy.COMMAND_LINE;

        /**
         * Stores compile worker stack size.
         */
        private long compileThreadStackSize = 33_554_432L;

        /**
         * Stores optional environment option variable.
         */
        @Nullable
        private String envOptionsVariable;

        /**
         * Starts with standard options and command-line diagnostic policy.
         *
         * @param identity compiler identity
         * @throws NullPointerException if {@code identity} is {@code null}
         */
        private Builder(@NotNull final CompilerIdentity identity) {
            this.identity = Objects.requireNonNull(identity, "identity");
        }

        /**
         * Replaces command-line option declarations.
         *
         * @param options immutable option set
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder options(@NotNull final OptionSet options) {
            this.options = Objects.requireNonNull(options, "options");
            return this;
        }

        /**
         * Replaces required input scanning configuration.
         *
         * @param scanner input scanner
         * @return this builder
         * @throws NullPointerException if {@code scanner} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder sources(@NotNull final InputScanner scanner) {
            this.sources = Objects.requireNonNull(scanner, "scanner");
            return this;
        }

        /**
         * Replaces optional dependency scanning.
         *
         * @param scanner dependency scanner
         * @return this builder
         * @throws NullPointerException if {@code scanner} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder scanner(@NotNull final UnitScanner scanner) {
            this.scanner = Objects.requireNonNull(scanner, "scanner");
            return this;
        }

        /**
         * Replaces the compiler and matching optional interface codec.
         *
         * @param <I> language-specific interface type
         * @param compiler thread-safe unit compiler
         * @param codec matching codec, or {@code null} for no dependency interfaces
         * @return this builder
         * @throws NullPointerException if {@code compiler} is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public <I> Builder compiler(@NotNull final UnitCompiler<I> compiler,
                @Nullable final InterfaceCodec<I> codec) {
            this.compiler = new CompilerSetup<>(compiler, codec);
            return this;
        }

        /**
         * Replaces the output-target factory.
         *
         * @param target thread-safe factory called once per executed run
         * @return this builder
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder output(@NotNull final OutputTargetFactory target) {
            this.output = Objects.requireNonNull(target, "target");
            return this;
        }

        /**
         * Replaces the build-cache factory.
         *
         * @param cache thread-safe factory called once per executed run
         * @return this builder
         * @throws NullPointerException if {@code cache} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder cache(@NotNull final BuildCacheFactory cache) {
            this.cache = Objects.requireNonNull(cache, "cache");
            return this;
        }

        /**
         * Replaces user action-key material contributed once per planned run.
         *
         * @param contributor deterministic contributor
         * @return this builder
         * @throws NullPointerException if {@code contributor} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder keyMaterial(@NotNull final KeyContributor contributor) {
            this.keyMaterial = Objects.requireNonNull(contributor, "contributor");
            return this;
        }

        /**
         * Replaces the optional package job.
         *
         * @param format non-empty format name used in the job id
         * @param step packaging callback
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code format} is empty
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder packaging(@NotNull final String format, @NotNull final PackageStep step) {
            this.packaging = new PackageRequest(format, step);
            return this;
        }

        /**
         * Appends an external job request.
         *
         * @param executor non-empty configured executor name
         * @param payload immutable executor-specific payload
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code executor} is empty
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder externalJob(@NotNull final String executor, @NotNull final JsonValue payload) {
            this.external.add(new ExternalJobRequest(executor, payload));
            return this;
        }

        /**
         * Appends one uniquely named external-job executor.
         *
         * @param executor executor with a non-empty name
         * @return this builder
         * @throws NullPointerException if {@code executor} or its name is {@code null}
         * @throws IllegalArgumentException if the name is empty or already registered
         */
        @NotNull
        @Contract("_ -> this")
        public Builder executor(@NotNull final JobExecutor executor) {
            Objects.requireNonNull(executor, "executor");
            final String name = Objects.requireNonNull(executor.name(), "executor name");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("executor name must not be empty");
            }
            if (this.executors.putIfAbsent(name, executor) != null) {
                throw new IllegalArgumentException("duplicate executor name " + name);
            }
            return this;
        }

        /**
         * Replaces language diagnostic codes used by explanations, lints and cache replay.
         *
         * @param registry immutable user registry
         * @return this builder
         * @throws NullPointerException if {@code registry} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder codes(@NotNull final CodeRegistry registry) {
            this.codes = Objects.requireNonNull(registry, "registry");
            return this;
        }

        /**
         * Replaces debounce, polling fallback, ignore patterns and the change-source factory used by watch mode.
         *
         * <p>The default uses platform file watching, a 50-millisecond debounce, a 2-second polling fallback and the
         * standard editor-file ignore list. The configuration applies only when {@code --watch} is effective.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=watchOptions :
         * final WatchOptions watch = WatchOptions.defaults()
         *         .withDebounce(Duration.ofMillis(100))
         *         .withIgnored(List.of("**" + "/*~", "**" + "/generated/**"));
         * final CompilerDriver driver = CompilerDriver.builder(identity)
         *         .sources(InputScanner.extensions(".calc"))
         *         .compiler(DriverSnippets::compile, null)
         *         .watchOptions(watch)
         *         .build();
         * }
         * <!-- @formatter:on -->
         *
         * @param options immutable watch configuration
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder watchOptions(@NotNull final WatchOptions options) {
            this.watchOptions = Objects.requireNonNull(options, "options");
            return this;
        }

        /**
         * Replaces the base policy before command-line limits and lint levels are applied.
         *
         * @param base immutable base policy
         * @return this builder
         * @throws NullPointerException if {@code base} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder diagnosticPolicy(@NotNull final DiagnosticPolicy base) {
            this.diagnosticPolicy = Objects.requireNonNull(base, "base");
            return this;
        }

        /**
         * Selects the platform-thread stack size for compile workers.
         *
         * @param bytes value from 1 MiB through 16 GiB inclusive
         * @return this builder
         * @throws IllegalArgumentException if outside the documented range
         */
        @NotNull
        @Contract("_ -> this")
        public Builder compileThreadStackSize(
                @Range(from = 1_048_576L, to = 17_179_869_184L) final long bytes) {
            if (bytes < 1_048_576L || bytes > 17_179_869_184L) {
                throw new IllegalArgumentException(
                        "compileThreadStackSize must be between 1048576 and 17179869184: " + bytes);
            }
            this.compileThreadStackSize = bytes;
            return this;
        }

        /**
         * Selects the optional environment variable expanded before raw arguments.
         *
         * @param variable non-empty name without {@code =}, or {@code null} to disable
         * @return this builder
         * @throws IllegalArgumentException if the non-null name is empty or contains {@code =}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder envOptionsVariable(@Nullable final String variable) {
            if (variable != null && (variable.isEmpty() || variable.indexOf('=') >= 0)) {
                throw new IllegalArgumentException("environment option variable must be non-empty and contain no '='");
            }
            this.envOptionsVariable = variable;
            return this;
        }

        /**
         * Validates required services, combines framework codes and creates an immutable driver.
         *
         * @return new compiler driver
         * @throws IllegalStateException if sources or a compiler are missing
         * @throws IllegalArgumentException if the standard output option is absent without an explicit target, an
         *         external job has no executor, a user code clashes with a framework code, or framework code sources
         *         cannot be identified
         * @throws UncheckedIOException if a framework code source cannot be read
         */
        @Blocking
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public CompilerDriver build() {
            final InputScanner selectedSources = this.sources;
            if (selectedSources == null) {
                throw new IllegalStateException("sources are required");
            }
            final CompilerSetup<?> selectedCompiler = this.compiler;
            if (selectedCompiler == null) {
                throw new IllegalStateException("compiler is required");
            }
            final OutputTargetFactory selectedOutput = this.selectedOutput();
            for (final ExternalJobRequest request : this.external) {
                if (!this.executors.containsKey(request.executor())) {
                    throw new IllegalArgumentException(
                            "external job names unregistered executor " + request.executor());
                }
            }
            final CodeRegistry registry = frameworkRegistry(this.codes);
            final String framework = CodeSources.framework();
            return new ConfiguredDriver(
                    this.identity,
                    this.options,
                    selectedSources,
                    this.scanner,
                    selectedCompiler,
                    selectedOutput,
                    this.cache,
                    this.keyMaterial,
                    this.packaging,
                    List.copyOf(this.external),
                    this.executors,
                    registry,
                    this.watchOptions,
                    this.diagnosticPolicy,
                    this.compileThreadStackSize,
                    this.envOptionsVariable,
                    framework);
        }

        /**
         * Chooses an explicit target or the standard output-directory target.
         *
         * @return configured output-target factory
         * @throws IllegalArgumentException if no target is configured and the option set omits standard output
         */
        @NotNull
        private OutputTargetFactory selectedOutput() {
            if (this.output != null) {
                return this.output;
            }
            if (!this.options.contains(StandardOptions.OUTPUT)) {
                throw new IllegalArgumentException(
                        "an output target is required when the option set omits --output");
            }
            return (parsed, directory) ->
                    OutputTarget.directory(directory.resolve(parsed.get(StandardOptions.OUTPUT)));
        }

        /**
         * Combines user codes with every framework code the facade or engine can emit.
         *
         * <p>The core subset intentionally mirrors {@code Language.frameworkCodes()} so language-pipeline and driver
         * cache replay resolve the same framework identities.
         *
         * @param user user registry
         * @return combined immutable registry
         */
        @NotNull
        private static CodeRegistry frameworkRegistry(@NotNull final CodeRegistry user) {
            return CodeRegistry.builder()
                    .addAll(user.codes())
                    .addEnum(SourceCodes.class)
                    .addEnum(LexCodes.class)
                    .addEnum(ParseCodes.class)
                    .addEnum(SyntaxCodes.class)
                    .addEnum(TreeCodes.class)
                    .addEnum(PipelineCodes.class)
                    .addEnum(ControlCodes.class)
                    .addEnum(ReportingCodes.class)
                    .addEnum(JsonCodes.class)
                    .addEnum(RpcCodes.class)
                    .addEnum(ExecCodes.class)
                    .addEnum(IsolationCodes.class)
                    .addEnum(DriverCodes.class)
                    .addEnum(ReportCodes.class)
                    .build();
        }
    }
}

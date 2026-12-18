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
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.build.internal.ExternalJobRequest;
import de.splatgames.aether.nodes.driver.build.internal.PackageRequest;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cache.KeyContributor;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputTargetFactory;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stores immutable facade configuration and creates isolated state for each run or plan request.
 *
 * <p>Instances are thread-safe when user callbacks and factories honor their public contracts. No run-local source map,
 * collector, cache, target or report writer is shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfiguredDriver implements CompilerDriver {

    /**
     * Stores compiler identity.
     */
    @NotNull
    private final CompilerIdentity identity;

    /**
     * Stores parsed option declarations.
     */
    @NotNull
    private final OptionSet options;

    /**
     * Stores input scanning configuration.
     */
    @NotNull
    private final InputScanner sources;

    /**
     * Stores optional dependency scanner.
     */
    @Nullable
    private final UnitScanner scanner;

    /**
     * Stores required compiler and matching codec.
     */
    @NotNull
    private final CompilerSetup<?> compiler;

    /**
     * Stores output-target factory.
     */
    @NotNull
    private final OutputTargetFactory output;

    /**
     * Stores explicit cache factory, or {@code null} for invocation-specific standard configuration.
     */
    @Nullable
    private final BuildCacheFactory cache;

    /**
     * Stores optional user key material.
     */
    @Nullable
    private final KeyContributor keyMaterial;

    /**
     * Stores optional package request.
     */
    @Nullable
    private final PackageRequest packaging;

    /**
     * Stores external jobs in registration order.
     */
    @NotNull
    private final List<ExternalJobRequest> external;

    /**
     * Stores external executors in registration order.
     */
    @NotNull
    private final Map<String, JobExecutor> executors;

    /**
     * Stores combined user and framework diagnostic codes.
     */
    @NotNull
    private final CodeRegistry codes;

    /**
     * Stores immutable watch-mode configuration.
     */
    @NotNull
    private final WatchOptions watchOptions;

    /**
     * Stores base diagnostic policy.
     */
    @NotNull
    private final DiagnosticPolicy diagnosticPolicy;

    /**
     * Stores worker-thread stack size.
     */
    private final long compileThreadStackSize;

    /**
     * Stores optional environment argument variable.
     */
    @Nullable
    private final String envOptionsVariable;

    /**
     * Stores framework code identity for cache salt and reports.
     */
    @NotNull
    private final String framework;

    /**
     * Copies complete validated builder configuration.
     *
     * @param identity compiler identity
     * @param options option declarations
     * @param sources input scanner
     * @param scanner optional dependency scanner
     * @param compiler compiler setup
     * @param output output-target factory
     * @param cache explicit cache factory, or {@code null}
     * @param keyMaterial optional action-key contributor
     * @param packaging optional package request
     * @param external external jobs
     * @param executors external executors
     * @param codes combined code registry
     * @param watchOptions watch-mode configuration
     * @param diagnosticPolicy base policy
     * @param compileThreadStackSize worker stack size
     * @param envOptionsVariable optional environment option variable
     * @param framework framework code identity
     * @throws NullPointerException if a non-nullable argument is {@code null}
     */
    ConfiguredDriver(@NotNull final CompilerIdentity identity,
            @NotNull final OptionSet options,
            @NotNull final InputScanner sources,
            @Nullable final UnitScanner scanner,
            @NotNull final CompilerSetup<?> compiler,
            @NotNull final OutputTargetFactory output,
            @Nullable final BuildCacheFactory cache,
            @Nullable final KeyContributor keyMaterial,
            @Nullable final PackageRequest packaging,
            @NotNull final List<ExternalJobRequest> external,
            @NotNull final Map<String, JobExecutor> executors,
            @NotNull final CodeRegistry codes,
            @NotNull final WatchOptions watchOptions,
            @NotNull final DiagnosticPolicy diagnosticPolicy,
            final long compileThreadStackSize,
            @Nullable final String envOptionsVariable,
            @NotNull final String framework) {
        this.identity = Objects.requireNonNull(identity, "identity");
        this.options = Objects.requireNonNull(options, "options");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.scanner = scanner;
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.output = Objects.requireNonNull(output, "output");
        this.cache = cache;
        this.keyMaterial = keyMaterial;
        this.packaging = packaging;
        this.external = List.copyOf(Objects.requireNonNull(external, "external"));
        this.executors = Collections.unmodifiableMap(new LinkedHashMap<>(
                Objects.requireNonNull(executors, "executors")));
        this.codes = Objects.requireNonNull(codes, "codes");
        this.watchOptions = Objects.requireNonNull(watchOptions, "watchOptions");
        this.diagnosticPolicy = Objects.requireNonNull(diagnosticPolicy, "diagnosticPolicy");
        this.compileThreadStackSize = compileThreadStackSize;
        this.envOptionsVariable = envOptionsVariable;
        this.framework = Objects.requireNonNull(framework, "framework");
    }

    /**
     * Runs raw arguments with process defaults and no cancellation.
     *
     * @param args raw command-line arguments
     * @return complete run result
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the facade boundary
     */
    @NotNull
    @Override
    public DriverResult run(@NotNull final String @NotNull [] args) {
        return this.run(args, Cancellation.NONE);
    }

    /**
     * Runs raw arguments with process defaults and explicit cancellation.
     *
     * @param args raw command-line arguments
     * @param cancellation cancellation token
     * @return complete run result
     * @throws NullPointerException if an argument or argument element is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the facade boundary
     */
    @NotNull
    @Override
    public DriverResult run(@NotNull final String @NotNull [] args,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(args, "args");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.run(DriverInvocation.builder(List.of(args)).cancellation(cancellation).build());
    }

    /**
     * Runs one immutable embedded invocation through isolated run-local state.
     *
     * @param invocation process-like invocation
     * @return complete run result
     * @throws NullPointerException if {@code invocation} is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the facade boundary
     */
    @NotNull
    @Override
    public DriverResult run(@NotNull final DriverInvocation invocation) {
        Objects.requireNonNull(invocation, "invocation");
        final WatchSession watch = new WatchSession(this, invocation);
        final DriverResult first;
        try {
            first = new DriverRun(this, invocation, DriverRun.Mode.RUN, watch).execute();
        } catch (final Throwable failure) {
            watch.abandon();
            throw failure;
        }
        return watch.continueAfter(first);
    }

    /**
     * Plans without opening a cache or output target and without writing the plan to standard output.
     *
     * @param invocation process-like invocation
     * @return deterministic build plan, or an empty plan when planning was not reached
     * @throws NullPointerException if {@code invocation} is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the facade boundary
     */
    @NotNull
    @Override
    public BuildPlan plan(@NotNull final DriverInvocation invocation) {
        return new DriverRun(this, Objects.requireNonNull(invocation, "invocation"), DriverRun.Mode.PLAN, null)
                .execute()
                .report()
                .plan();
    }

    /**
     * Returns option declarations shared by all runs.
     *
     * @return immutable configured option set
     */
    @NotNull
    @Override
    public OptionSet options() {
        return this.options;
    }

    /**
     * Returns the compiler identity shared by all runs.
     *
     * @return immutable compiler identity
     */
    @NotNull
    @Override
    public CompilerIdentity identity() {
        return this.identity;
    }

    /**
     * Returns input scanner configuration.
     *
     * @return immutable scanner
     */
    @NotNull
    InputScanner sources() {
        return this.sources;
    }

    /**
     * Returns optional dependency scanner.
     *
     * @return scanner, or {@code null}
     */
    @Nullable
    UnitScanner scanner() {
        return this.scanner;
    }

    /**
     * Returns compiler setup while preserving its captured type internally.
     *
     * @return compiler and matching codec
     */
    @NotNull
    CompilerSetup<?> compiler() {
        return this.compiler;
    }

    /**
     * Returns output-target factory.
     *
     * @return configured factory
     */
    @NotNull
    OutputTargetFactory output() {
        return this.output;
    }

    /**
     * Returns explicit cache factory.
     *
     * @return configured factory, or {@code null} for the standard invocation-specific factory
     */
    @Nullable
    BuildCacheFactory cache() {
        return this.cache;
    }

    /**
     * Returns optional action-key contributor.
     *
     * @return contributor, or {@code null}
     */
    @Nullable
    KeyContributor keyMaterial() {
        return this.keyMaterial;
    }

    /**
     * Returns optional package request.
     *
     * @return package request, or {@code null}
     */
    @Nullable
    PackageRequest packaging() {
        return this.packaging;
    }

    /**
     * Returns external jobs in registration order.
     *
     * @return immutable requests
     */
    @NotNull
    @Unmodifiable
    List<ExternalJobRequest> external() {
        return this.external;
    }

    /**
     * Returns external executors in registration order.
     *
     * @return immutable executor map
     */
    @NotNull
    @Unmodifiable
    Map<String, JobExecutor> executors() {
        return this.executors;
    }

    /**
     * Returns the combined diagnostic code registry.
     *
     * @return immutable registry
     */
    @NotNull
    CodeRegistry codes() {
        return this.codes;
    }

    /**
     * Returns watch-mode configuration shared by all runs.
     *
     * @return immutable watch options
     */
    @NotNull
    WatchOptions watchOptions() {
        return this.watchOptions;
    }

    /**
     * Returns the base diagnostic policy.
     *
     * @return immutable policy
     */
    @NotNull
    DiagnosticPolicy diagnosticPolicy() {
        return this.diagnosticPolicy;
    }

    /**
     * Returns worker stack size.
     *
     * @return bytes from 1 MiB through 16 GiB
     */
    long compileThreadStackSize() {
        return this.compileThreadStackSize;
    }

    /**
     * Returns optional environment argument variable.
     *
     * @return variable name, or {@code null}
     */
    @Nullable
    String envOptionsVariable() {
        return this.envOptionsVariable;
    }

    /**
     * Returns framework code identity.
     *
     * @return stable framework salt text
     */
    @NotNull
    String framework() {
        return this.framework;
    }

    /**
     * Returns a bounded identity-oriented description.
     *
     * @return language and version without callback details
     */
    @NotNull
    @Override
    public String toString() {
        return "CompilerDriver[language=" + this.identity.language() + ", version=" + this.identity.version() + ']';
    }
}

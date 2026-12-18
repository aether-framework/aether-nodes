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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;
import java.util.ServiceConfigurationError;

/**
 * Runs one Maven-selected compiler driver inside an isolation worker.
 *
 * <p>The task re-discovers the provider from the worker application class loader and requires its binary name to match
 * the provider selected by the Maven host. Driver output is captured in {@code BoundedText}; compiler diagnostics
 * remain driver output rather than isolation guest diagnostics. Each stream retains at most 2,097,152 UTF-16 units.
 *
 * <p>A worker creates one stateless instance for one execution. The task is immutable and thread-safe; each invocation
 * confines its driver and output captures to the calling worker thread. The public type is internal Maven wiring and is
 * not an extension point.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.process.isolation.task.IsolatedTask
 */
@ApiStatus.Internal
public final class ForkedDriverTask implements IsolatedTask<ForkedDriverRequest, ForkedDriverResponse> {

    /**
     * Largest number of UTF-16 units retained per captured stream.
     */
    static final int MAX_OUTPUT_CHARS = 2_097_152;

    /**
     * Creates a stateless worker task.
     */
    public ForkedDriverTask() {
    }

    /**
     * Returns the deterministic host-to-worker request codec.
     *
     * @return shared request codec
     */
    @NotNull
    @Override
    public JsonCodec<ForkedDriverRequest> inputCodec() {
        return ForkWire.REQUEST;
    }

    /**
     * Returns the deterministic worker-to-host response codec.
     *
     * @return shared response codec
     */
    @NotNull
    @Override
    public JsonCodec<ForkedDriverResponse> outputCodec() {
        return ForkWire.RESPONSE;
    }

    /**
     * Executes the selected compiler using worker cancellation.
     *
     * <p>A failure to discover the same provider, construct its driver, resolve a request path, or run the driver
     * escapes the task boundary and becomes a worker task failure on the host.
     *
     * @param request complete driver request
     * @param context worker task context
     * @return captured driver result
     * @throws NullPointerException if {@code request} or {@code context} is {@code null}, or the provider returns a
     *         null driver
     * @throws IllegalStateException if provider discovery fails or selects a different provider
     * @throws ServiceConfigurationError if provider discovery finds an invalid service declaration
     */
    @NotNull
    @Override
    public ForkedDriverResponse run(@NotNull final ForkedDriverRequest request,
            @NotNull final TaskContext context) {
        Objects.requireNonNull(request, "request");
        final TaskContext workerContext = Objects.requireNonNull(context, "context");
        return execute(request, ForkedDriverTask.class.getClassLoader(), workerContext.cancellation());
    }

    /**
     * Executes one request with an explicit provider loader and cancellation source.
     *
     * <p>The selected provider's driver receives request paths rather than the worker's private working directory. Both
     * captured streams stop at {@link #MAX_OUTPUT_CHARS}; the response retains the exact error and unit counts even
     * when output is truncated.
     *
     * @param request complete driver request
     * @param loader application class loader containing compiler providers
     * @param cancellation cancellation observed by the driver
     * @return captured driver result
     * @throws NullPointerException if an argument is {@code null} or the provider returns a null driver
     * @throws IllegalStateException if provider discovery fails or selects a different provider
     * @throws ServiceConfigurationError if provider discovery finds an invalid service declaration
     */
    @NotNull
    static ForkedDriverResponse execute(@NotNull final ForkedDriverRequest request,
            @NotNull final ClassLoader loader,
            @NotNull final Cancellation cancellation) {
        final ForkedDriverRequest invocationRequest = Objects.requireNonNull(request, "request");
        final ClassLoader applicationLoader = Objects.requireNonNull(loader, "loader");
        final Cancellation invocationCancellation = Objects.requireNonNull(cancellation, "cancellation");
        final ProviderSelection selection = ProviderDiscovery.select(
                applicationLoader,
                invocationRequest.language());
        final CompilerDriverProvider provider = switch (selection) {
            case ProviderSelection.Selected selected -> selected.provider();
            case ProviderSelection.Problem problem -> throw new IllegalStateException(
                    "the forked compiler does not see the provider the plugin selected: "
                            + problem.diagnostic().message().toPlainString());
        };
        final String actualProvider = provider.getClass().getName();
        if (!actualProvider.equals(invocationRequest.provider())) {
            throw new IllegalStateException(
                    "the forked compiler selected provider " + actualProvider + " but the plugin selected "
                            + invocationRequest.provider());
        }
        final CompilerDriver driver = Objects.requireNonNull(provider.create(), "driver");
        final BoundedText stdout = new BoundedText(MAX_OUTPUT_CHARS);
        final BoundedText stderr = new BoundedText(MAX_OUTPUT_CHARS);
        final DriverInvocation invocation = DriverInvocation.builder(invocationRequest.arguments())
                .workingDirectory(Path.of(invocationRequest.workingDirectory()))
                .environment(invocationRequest.environment())
                .stdout(stdout)
                .stderr(stderr)
                .cancellation(invocationCancellation)
                .iceReportDirectory(Path.of(invocationRequest.iceReportDirectory()))
                .build();
        final DriverResult result = driver.run(invocation);
        final CompileOutcome outcome = CompileOutcome.of(result);
        return new ForkedDriverResponse(
                outcome.exitCode().code(),
                outcome.errors(),
                outcome.units(),
                outcome.compiled(),
                outcome.cached(),
                outcome.iceReport() == null ? null : outcome.iceReport().toString(),
                stdout.text(),
                stderr.text(),
                saturatedAdd(stdout.dropped(), stderr.dropped()));
    }

    /**
     * Adds two non-negative counters while preserving the saturated-count contract.
     *
     * @param first first non-negative count
     * @param second second non-negative count
     * @return exact sum or {@link Long#MAX_VALUE} on overflow
     */
    private static long saturatedAdd(final long first, final long second) {
        return Long.MAX_VALUE - first < second ? Long.MAX_VALUE : first + second;
    }
}

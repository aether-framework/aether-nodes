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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.Isolation;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Launches one fresh compiler worker and maps isolation outcomes to Maven-visible driver outcomes.
 *
 * <p>The host uses only the plugin realm's local-file URLs as the worker class path. Each call owns one worker process,
 * inherits the Maven process environment, and returns only after the worker exits or is killed. The holder is stateless
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForkedCompilation {

    /**
     * Maximum duration of one compiler invocation before the worker is terminated.
     */
    static final Duration WALL_TIME = Duration.ofHours(24);

    /**
     * Maximum duration allowed for a worker to report readiness.
     */
    static final Duration START_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Maximum worker metaspace, high enough for compiler class loading while bounding leaks.
     */
    static final long METASPACE_BYTES = 1_073_741_824L;

    /**
     * HotSpot's ordinary 240 MiB reserved code cache expressed as bytes.
     */
    static final long CODE_CACHE_BYTES = 251_658_240L;

    /**
     * Maximum JSON-RPC frame, covering both capped output streams at worst-case escaping.
     */
    static final int MAX_FRAME_BYTES = 67_108_864;

    /**
     * Prevents construction of the stateless host helper.
     */
    private ForkedCompilation() {
    }

    /**
     * Runs one request in a fresh JVM built from the plugin class realm.
     *
     * @param log Maven log destination
     * @param realm plugin class realm
     * @param request complete worker request
     * @param forkHeap user-facing heap spelling used in diagnostics
     * @param heapBytes parsed worker heap limit
     * @return driver facts returned by the worker
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws MojoExecutionException if the realm cannot form a worker class path or the worker does not complete
     */
    @NotNull
    @Blocking
    static CompileOutcome run(@NotNull final Log log,
            @NotNull final ClassLoader realm,
            @NotNull final ForkedDriverRequest request,
            @NotNull final String forkHeap,
            final long heapBytes) throws MojoExecutionException {
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(forkHeap, "forkHeap");
        final ClassPath workerClassPath = classPath(Objects.requireNonNull(realm, "realm"));
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(workerClassPath)
                .limits(limits(heapBytes))
                .environment(ProcessEnvironment.inherit())
                .build();
        final IsolationResult<ForkedDriverResponse> result = Isolation.run(
                spec,
                ForkedDriverTask.class.getName(),
                ForkWire.REQUEST,
                ForkWire.RESPONSE,
                request,
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        return outcome(log, result, forkHeap);
    }

    /**
     * Converts a plugin realm's ordered local-file URLs into a worker class path.
     *
     * @param realm plugin class realm
     * @return validated worker class path
     * @throws NullPointerException if {@code realm} is {@code null}
     * @throws MojoExecutionException with {@code AN0878} if the loader does not expose URLs or an entry is unusable
     */
    @NotNull
    static ClassPath classPath(@NotNull final ClassLoader realm) throws MojoExecutionException {
        final ClassLoader loader = Objects.requireNonNull(realm, "realm");
        if (!(loader instanceof URLClassLoader urlLoader)) {
            throw failure("the plugin class loader " + loader.getClass().getName() + " does not expose its class path");
        }
        final List<Path> paths = new ArrayList<>();
        for (final URL url : urlLoader.getURLs()) {
            if (!url.getProtocol().equalsIgnoreCase("file")) {
                throw failure("the plugin class path entry " + url + " is not a local file");
            }
            try {
                final URI uri = url.toURI();
                paths.add(Path.of(uri));
            } catch (final URISyntaxException | IllegalArgumentException | FileSystemNotFoundException exception) {
                throw failure("the plugin class path entry " + url + " cannot be used: " + exception.getMessage());
            }
        }
        try {
            return ClassPath.of(paths);
        } catch (final IllegalArgumentException exception) {
            throw failure("the plugin class path cannot be used: " + exception.getMessage());
        }
    }

    /**
     * Builds the explicit tool-worker limits for one parsed heap size.
     *
     * @param heapBytes heap and direct-memory byte limit
     * @return immutable worker limits
     * @throws IllegalArgumentException if {@code heapBytes} violates the isolation limit contract
     */
    @NotNull
    static IsolationLimits limits(final long heapBytes) {
        return IsolationLimits.defaults()
                .withHeapBytes(heapBytes)
                .withDirectMemoryBytes(heapBytes)
                .withMetaspaceBytes(METASPACE_BYTES)
                .withCodeCacheBytes(CODE_CACHE_BYTES)
                .withProcessors(Math.clamp(Runtime.getRuntime().availableProcessors(), 1, 1_024))
                .withMaxFrameBytes(MAX_FRAME_BYTES)
                .withStartTimeout(START_TIMEOUT)
                .withWallTime(WALL_TIME);
    }

    /**
     * Maps one completed isolation operation to driver facts or an {@code AN0878} Maven failure.
     *
     * @param log Maven log destination
     * @param result isolation result
     * @param forkHeap user-facing heap spelling used in diagnostics
     * @return driver facts for completed or cancelled work
     * @throws NullPointerException if an argument is {@code null}
     * @throws MojoExecutionException if the worker did not complete or returned an unknown exit code
     */
    @NotNull
    static CompileOutcome outcome(@NotNull final Log log,
            @NotNull final IsolationResult<ForkedDriverResponse> result,
            @NotNull final String forkHeap) throws MojoExecutionException {
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(forkHeap, "forkHeap");
        return switch (result) {
            case IsolationResult.Completed<ForkedDriverResponse> completed -> completed(
                    log,
                    completed.value());
            case IsolationResult.Cancelled<ForkedDriverResponse> _ -> new CompileOutcome(
                    ExitCode.CANCELLED,
                    0,
                    null,
                    0,
                    0,
                    0);
            case IsolationResult.LimitExceeded<ForkedDriverResponse> exceeded -> throw limitFailure(
                    exceeded,
                    forkHeap);
            case IsolationResult.WorkerFailed<ForkedDriverResponse> failed -> {
                logWorkerStderr(log, failed.stderrTail());
                throw failure(failed.toDiagnostics().get(0).message().toPlainString());
            }
            case IsolationResult.GuestFailure<ForkedDriverResponse> _ -> throw failure(
                    "the worker reported a guest failure");
            case IsolationResult.BudgetExceeded<ForkedDriverResponse> exceeded -> throw failure(
                    "the worker exhausted its "
                            + exceeded.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " budget");
        };
    }

    /**
     * Logs captured output and converts one worker response to driver facts.
     *
     * @param log Maven log destination
     * @param response completed worker response
     * @return mapped driver outcome
     * @throws MojoExecutionException if the worker returned an unknown driver exit code
     */
    @NotNull
    private static CompileOutcome completed(@NotNull final Log log,
            @NotNull final ForkedDriverResponse response) throws MojoExecutionException {
        final LogLineWriter stdout = new LogLineWriter(log, false);
        stdout.append(response.stdout());
        stdout.finish();
        final LogLineWriter stderr = new LogLineWriter(log, true);
        stderr.append(response.stderr());
        stderr.finish();
        if (response.droppedChars() > 0L) {
            log.warn("the forked compiler wrote more output than the plugin keeps; " + response.droppedChars()
                    + " characters were dropped");
        }
        ExitCode exitCode = null;
        for (final ExitCode candidate : ExitCode.values()) {
            if (candidate.code() == response.exitCode()) {
                exitCode = candidate;
                break;
            }
        }
        if (exitCode == null) {
            throw failure("the worker returned the unknown exit code " + response.exitCode());
        }
        return new CompileOutcome(
                exitCode,
                response.errors(),
                response.iceReport() == null ? null : Path.of(response.iceReport()),
                response.units(),
                response.compiled(),
                response.cached());
    }

    /**
     * Maps a hard-limit result to a user-facing fork failure.
     *
     * @param result hard-limit result
     * @param forkHeap user-facing heap spelling
     * @return Maven execution failure
     */
    @NotNull
    private static MojoExecutionException limitFailure(
            @NotNull final IsolationResult.LimitExceeded<ForkedDriverResponse> result,
            @NotNull final String forkHeap) {
        if (result.limit() == HardLimit.HEAP) {
            return failure("the compiler exceeded the fork heap of " + forkHeap + "; raise the forkHeap parameter");
        }
        if (result.limit() == HardLimit.WALL_TIME) {
            return failure("the compiler did not finish within 24 hours");
        }
        final String plain = result.toDiagnostics().get(0).message().toPlainString();
        final String suffix = result.detail().isBlank() ? "" : " (" + result.detail() + ")";
        return failure(plain + suffix);
    }

    /**
     * Logs each non-empty worker stderr line with a stable prefix.
     *
     * @param log Maven log destination
     * @param stderrTail retained worker stderr tail
     */
    private static void logWorkerStderr(@NotNull final Log log, @NotNull final String stderrTail) {
        int start = 0;
        for (int index = 0; index <= stderrTail.length(); index++) {
            final boolean atEnd = index == stderrTail.length();
            final char current = atEnd ? '\0' : stderrTail.charAt(index);
            if (!atEnd && current != '\n' && current != '\r') {
                continue;
            }
            if (index > start) {
                log.error("forked compiler: " + stderrTail.substring(start, index));
            }
            if (!atEnd && current == '\r' && index + 1 < stderrTail.length()
                    && stderrTail.charAt(index + 1) == '\n') {
                index++;
            }
            start = index + 1;
        }
    }

    /**
     * Creates a Maven execution failure rendered from {@link DriverCodes#FORKED_COMPILATION_FAILED}.
     *
     * @param detail specific fork failure
     * @return rendered Maven failure
     */
    @NotNull
    private static MojoExecutionException failure(@NotNull final String detail) {
        final Diagnostic diagnostic = Diagnostic.builder(
                DriverCodes.FORKED_COMPILATION_FAILED,
                DriverCodes.FORKED_COMPILATION_FAILED.template().bind(Arg.text("detail", detail))).build();
        return new MojoExecutionException(NodesExecution.render(diagnostic));
    }
}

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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.internal.ProcessTree;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Starts or runs external programs with failures represented as immutable results.
 *
 * <h2>First execution</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=runTool :
 * final ExecResult result = Exec.run(Command.of(program, "-version"));
 * if (!result.succeeded()) {
 *     return result.diagnostics().getFirst().message().toPlainString();
 * }
 * return result.stderr().utf8().lines().findFirst().orElse("");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Resolution precedes launch and always supplies an absolute normalized executable path without following symlinks.
 * Missing programs, invalid working directories or stdin files, non-default file-system paths for native process
 * routing, unencodable launch text, command-length overflow, and operating-system launch failures settle as {@link
 * ExecOutcome.FailedToStart} and report {@code AN0780}; they do not throw. On Windows, batch scripts are refused unless
 * {@link Command#allowWindowsShellScript()} opts in, the exact JDK-produced command line is limited to 32,766 UTF-16
 * units, and ordinary program arguments are proved to parse back unchanged before launch. Legacy JDK mode receives
 * arguments pre-quoted through {@link WindowsCommandLine}; strict JDK mode receives raw arguments and the same proof.
 * Null and structurally invalid configuration remain API misuse.
 *
 * <p>{@link #start(Command, ExecLimits, Streams)} starts capture pumps, stdin handling, exit observation, timeout, and
 * file-size polling before returning. {@link #run(Command, ExecLimits, Cancellation)} owns that handle with
 * try-with-resources and waits through cancellation cleanup. With a timeout, internal execution and cleanup waits are
 * bounded by the configured timeout, two termination passes, one more {@link ExecLimits#killWait()} for a child whose
 * exit code is known to end completely, drain grace, pump handling, and polling intervals of at most 100 milliseconds.
 *
 * <h2>Thread safety</h2>
 * The facade is stateless and thread-safe. Commands and limits can be shared across concurrent calls; each call
 * receives
 * an independent process, temporary directory, capture state, and result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RunningProcess
 */
public final class Exec {

    /**
     * Prefix for automatic per-run working directories.
     */
    @NotNull
    private static final String TEMP_PREFIX = "aether-exec-";

    /**
     * Prevents construction of the static facade.
     */
    private Exec() {
    }

    /**
     * Runs a command with default limits, bounded capture, and no cancellation request.
     *
     * @param command immutable invocation
     * @return the settled immutable result
     * @throws NullPointerException if {@code command} is {@code null}
     */
    @Blocking
    @NotNull
    public static ExecResult run(@NotNull final Command command) {
        return run(command, ExecLimits.defaults(), Cancellation.NONE);
    }

    /**
     * Runs a command with bounded capture until it settles or cancellation triggers bounded termination.
     *
     * @param command immutable invocation
     * @param limits execution and resource limits
     * @param cancellation cooperative cancellation token polled every 50 milliseconds
     * @return the settled immutable result
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @NotNull
    public static ExecResult run(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(cancellation, "cancellation");
        try (RunningProcess process = start(command, limits, Streams.capture())) {
            return process.await(cancellation);
        }
    }

    /**
     * Starts a command and returns an owning handle after every pump, writer, callback, and timer has been installed.
     *
     * <p>A child launch failure, including a native process route that cannot use a non-default file-system path,
     * returns an already settled handle whose pid is {@code -1}. Always close the returned handle, preferably with
     * try-with-resources.
     *
     * @param command immutable invocation
     * @param limits execution and resource limits
     * @param streams output routing policy
     * @return a live or already settled owning handle
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static RunningProcess start(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Streams streams) {
        final OsFamily os = OsFamily.current();
        return start(
                command,
                limits,
                streams,
                os == OsFamily.LINUX,
                RunningProcess.FILE_POLL_INTERVAL,
                os);
    }

    /**
     * Starts with explicit lingering-writer discovery and file-size poll interval, so portable detach behaviour can be
     * verified on Linux and a test can decide whether a redirect-file poll may run before the child exits.
     *
     * @param command immutable invocation
     * @param limits execution and resource limits
     * @param streams output routing policy
     * @param findLingeringWriters whether Linux pipe-holder discovery is enabled
     * @param filePollInterval interval between polls of the redirect-file sizes against the output cap
     * @return a live or already settled owning handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    static RunningProcess start(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Streams streams,
            final boolean findLingeringWriters,
            @NotNull final Duration filePollInterval) {
        return start(command, limits, streams, findLingeringWriters, filePollInterval, OsFamily.current());
    }

    /**
     * Starts with an explicit operating-system family so platform launch validation can be verified on another host.
     *
     * @param command immutable invocation
     * @param limits execution and resource limits
     * @param streams output routing policy
     * @param findLingeringWriters whether Linux pipe-holder discovery is enabled
     * @param filePollInterval interval between polls of redirect-file sizes against the output cap
     * @param os operating-system semantics to apply
     * @return a live or already settled owning handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    static RunningProcess start(@NotNull final Command command,
            @NotNull final ExecLimits limits,
            @NotNull final Streams streams,
            final boolean findLingeringWriters,
            @NotNull final Duration filePollInterval,
            @NotNull final OsFamily os) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(filePollInterval, "filePollInterval");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(streams, "streams");
        Objects.requireNonNull(os, "os");
        final ProgramResolver parentResolver = ProgramResolver.fromParentEnvironment();
        final ProgramResolver resolver;
        if (command.searchPath() == null) {
            resolver = parentResolver;
        } else {
            final List<String> pathExtensions = os.isWindows()
                    ? ProgramResolver.fromParentEnvironment(os).pathExtensions()
                    : parentResolver.pathExtensions();
            resolver = ProgramResolver.of(command.searchPath(), pathExtensions);
        }
        final List<Path> candidates = resolver.candidates(command.program());
        final Path resolved = resolver.resolve(command.program());
        if (resolved == null) {
            final boolean regular = containsRegularFile(candidates);
            final StartFailure reason = regular ? StartFailure.NOT_EXECUTABLE : StartFailure.PROGRAM_NOT_FOUND;
            final String detail;
            if (regular) {
                detail = programFileName(command.program()) + " is not executable";
            } else if (containsSeparator(command.program(), os)) {
                detail = "program not found";
            } else {
                detail = "program not found in " + candidates.size() + " locations";
            }
            return RunningProcess.failed(
                    command,
                    fallbackProgram(command.program(), os),
                    new ExecOutcome.FailedToStart(reason, detail),
                    candidates,
                    limits,
                    null);
        }
        final StartFailures.Failure shellScript = StartFailures.validateShellScript(
                resolved,
                command.arguments(),
                command.windowsShellScriptAllowed(),
                os);
        if (shellScript != null) {
            return failure(
                    command,
                    resolved,
                    shellScript.reason(),
                    shellScript.detail(),
                    List.of(),
                    limits,
                    null);
        }
        if (command.stdin() instanceof Stdin.FromFile fromFile
                && (!Files.isRegularFile(fromFile.file()) || !Files.isReadable(fromFile.file()))) {
            return failure(
                    command,
                    resolved,
                    StartFailure.IO_ERROR,
                    "stdin file " + fromFile.file() + " cannot be read",
                    List.of(),
                    limits,
                    null);
        }

        final Path directory;
        final Path tempDirectory;
        if (command.directory() != null) {
            if (!Files.isDirectory(command.directory())) {
                return failure(
                        command,
                        resolved,
                        StartFailure.DIRECTORY_NOT_FOUND,
                        "working directory " + command.directory() + " does not exist",
                        List.of(),
                        limits,
                        null);
            }
            directory = command.directory();
            tempDirectory = null;
        } else {
            try {
                directory = TempDirectories.create(TEMP_PREFIX);
                tempDirectory = directory;
            } catch (final IOException | SecurityException exception) {
                return failure(
                        command,
                        resolved,
                        StartFailure.IO_ERROR,
                        "temporary working directory could not be created",
                        List.of(),
                        limits,
                        null);
            }
        }

        final Map<String, String> environment;
        try {
            environment = command.environment().resolve(System.getenv());
        } catch (final RuntimeException exception) {
            return failure(
                    command,
                    resolved,
                    StartFailure.ARGUMENT_REJECTED,
                    "child environment could not be represented",
                    List.of(),
                    limits,
                    tempDirectory);
        }
        final Charset charset = StartFailures.platformCharset();
        final StartFailures.Failure encoding = StartFailures.validateEncoding(
                resolved, command.arguments(), environment, charset, os);
        if (encoding != null) {
            return failure(
                    command,
                    resolved,
                    encoding.reason(),
                    encoding.detail(),
                    List.of(),
                    limits,
                    tempDirectory);
        }
        if (os == OsFamily.LINUX) {
            final StartFailures.Failure length = StartFailures.validateLinuxLength(
                    resolved, command.arguments(), environment, charset);
            if (length != null) {
                return failure(
                        command,
                        resolved,
                        length.reason(),
                        length.detail(),
                        List.of(),
                        limits,
                        tempDirectory);
            }
        }

        final List<String> launchArguments;
        if (os.isWindows()) {
            final boolean ambiguous = JdkWindowsQuoting.allowAmbiguousCommands();
            launchArguments = JdkWindowsQuoting.launchArguments(command.arguments(), ambiguous);
            final StartFailures.Failure windowsLine = StartFailures.validateWindowsCommandLine(
                    resolved,
                    command.arguments(),
                    launchArguments,
                    ambiguous,
                    StartFailures.isWindowsShellScript(resolved));
            if (windowsLine != null) {
                return failure(
                        command,
                        resolved,
                        windowsLine.reason(),
                        windowsLine.detail(),
                        List.of(),
                        limits,
                        tempDirectory);
            }
        } else {
            launchArguments = command.arguments();
        }

        final List<String> launch = new ArrayList<>(launchArguments.size() + 1);
        launch.add(resolved.toString());
        launch.addAll(launchArguments);
        final ProcessBuilder builder = new ProcessBuilder(launch);
        try {
            builder.directory(directory.toFile());
            builder.environment().clear();
            builder.environment().putAll(environment);
            if (command.stdin() instanceof Stdin.FromFile fromFile) {
                builder.redirectInput(ProcessBuilder.Redirect.from(fromFile.file().toFile()));
            } else {
                builder.redirectInput(ProcessBuilder.Redirect.PIPE);
            }
            if (streams instanceof Streams.ToFiles files) {
                builder.redirectOutput(ProcessBuilder.Redirect.to(files.stdout().toFile()));
                builder.redirectError(ProcessBuilder.Redirect.to(files.stderr().toFile()));
            } else {
                builder.redirectOutput(ProcessBuilder.Redirect.PIPE);
                builder.redirectError(ProcessBuilder.Redirect.PIPE);
            }
            builder.redirectErrorStream(false);
        } catch (final UnsupportedOperationException exception) {
            return failure(
                    command,
                    resolved,
                    StartFailure.IO_ERROR,
                    "working directory or stream path is not supported by the default file system",
                    List.of(),
                    limits,
                    tempDirectory);
        }

        final long startNanos = System.nanoTime();
        final Process process;
        try {
            process = builder.start();
        } catch (final IOException exception) {
            final StartFailure reason = StartFailures.classify(exception);
            final List<Path> failedCandidates = reason == StartFailure.PROGRAM_NOT_FOUND
                    || reason == StartFailure.NOT_EXECUTABLE ? candidates : List.of();
            return failure(
                    command,
                    resolved,
                    reason,
                    StartFailures.detail(reason, exception),
                    failedCandidates,
                    limits,
                    tempDirectory);
        } catch (final IllegalArgumentException exception) {
            return failure(
                    command,
                    resolved,
                    StartFailure.ARGUMENT_REJECTED,
                    "the operating system rejected a launch argument",
                    List.of(),
                    limits,
                    tempDirectory);
        } catch (final SecurityException exception) {
            return failure(
                    command,
                    resolved,
                    StartFailure.IO_ERROR,
                    "the operating system denied process launch",
                    List.of(),
                    limits,
                    tempDirectory);
        }
        try {
            return RunningProcess.started(
                    command,
                    resolved,
                    limits,
                    streams,
                    process,
                    tempDirectory,
                    startNanos,
                    findLingeringWriters,
                    filePollInterval);
        } catch (final RuntimeException exception) {
            ProcessTree.terminate(process.toHandle(), limits.killGrace(), limits.killWait());
            return failure(
                    command,
                    resolved,
                    StartFailure.IO_ERROR,
                    "process support could not be initialized",
                    List.of(),
                    limits,
                    tempDirectory);
        }
    }

    /**
     * Creates one settled launch-failure handle.
     *
     * @param command original command
     * @param resolvedProgram selected or fallback path
     * @param reason failure category
     * @param detail safe detail phrase
     * @param candidates retained resolver candidates
     * @param limits execution limits
     * @param tempDirectory automatic directory to remove, or {@code null}
     * @return the settled owning handle
     */
    @NotNull
    private static RunningProcess failure(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final StartFailure reason,
            @NotNull final String detail,
            @NotNull final List<Path> candidates,
            @NotNull final ExecLimits limits,
            @Nullable final Path tempDirectory) {
        return RunningProcess.failed(
                command,
                resolvedProgram,
                new ExecOutcome.FailedToStart(reason, detail),
                candidates,
                limits,
                tempDirectory);
    }

    /**
     * Reports whether any candidate is a regular file regardless of executability.
     *
     * @param candidates ordered resolution candidates
     * @return {@code true} after the first regular file
     */
    private static boolean containsRegularFile(@NotNull final List<Path> candidates) {
        for (final Path candidate : candidates) {
            try {
                if (Files.isRegularFile(candidate)) {
                    return true;
                }
            } catch (final SecurityException exception) {
                // Inaccessible candidates are indistinguishable from absent candidates here.
            }
        }
        return false;
    }

    /**
     * Builds the documented fallback path when resolution fails.
     *
     * @param program unresolved spelling
     * @param os operating-system separator rules
     * @return direct path, made absolute for a path spelling
     */
    @NotNull
    private static Path fallbackProgram(@NotNull final String program, @NotNull final OsFamily os) {
        try {
            final Path path = Path.of(program);
            return containsSeparator(program, os) ? path.toAbsolutePath().normalize() : path;
        } catch (final InvalidPathException exception) {
            return Path.of("invalid-program-path");
        }
    }

    /**
     * Returns only the final path-like segment of an unresolved spelling.
     *
     * @param program unresolved program
     * @return safe final segment or complete spelling
     */
    @NotNull
    private static String programFileName(@NotNull final String program) {
        try {
            final Path fileName = Path.of(program).getFileName();
            return fileName == null ? program : fileName.toString();
        } catch (final InvalidPathException exception) {
            return "program";
        }
    }

    /**
     * Applies platform path-separator recognition without searching the file system.
     *
     * @param program unresolved spelling
     * @param os operating-system family
     * @return {@code true} for slash, or backslash on Windows
     */
    private static boolean containsSeparator(@NotNull final String program, @NotNull final OsFamily os) {
        return program.indexOf('/') >= 0 || os.isWindows() && program.indexOf('\\') >= 0;
    }
}

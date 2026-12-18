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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs optional C compiler probes, compilations and binaries with redirected output and hard wait bounds.
 *
 * <p>{@code JavacLiteralDifferentialTest}, {@code NodeLiteralDifferentialTest},
 * {@code LlvmLiteralDifferentialTest} and {@code WatLiteralDifferentialTest} retain similar package-local runners.
 * Keeping each runner beside its test avoids exposing test-only process API while keeping every wait and timeout
 * cleanup visible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CToolchain {

    /**
     * Probe timeout in seconds.
     */
    private static final long PROBE_TIMEOUT_SECONDS = 60;

    /**
     * Compilation and program timeout in seconds.
     */
    private static final long COMMAND_TIMEOUT_SECONDS = 60;

    /**
     * Bounded cleanup wait after forcibly destroying a timed-out child.
     */
    private static final long DESTROY_TIMEOUT_SECONDS = 60;

    /**
     * Prevents construction of the test process utility.
     */
    private CToolchain() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the first compiler candidate that starts and answers {@code --version} within ten seconds.
     *
     * @param candidates command names in preference order
     * @return the first responsive command name, or {@code null} when none is available
     * @throws NullPointerException if {@code candidates} or one of its elements is {@code null}
     */
    @Nullable
    static String findCompiler(@NotNull final String @NotNull ... candidates) {
        for (final String candidate : candidates) {
            if (probe(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Runs one compiler or generated program with stdout and stderr redirected to separate files.
     *
     * @param command the non-empty command and arguments
     * @param directory the child working directory and output-file location
     * @param stem the distinct output-file stem
     * @return the exit code and exact UTF-8 output after the child exits
     * @throws IOException if the process cannot start or its output cannot be read
     * @throws AssertionError if the child exceeds 30 seconds or cannot be reaped after forced destruction
     */
    @NotNull
    static Result run(@NotNull final List<String> command, @NotNull final Path directory,
                      @NotNull final String stem) throws IOException {
        final Path stdout = directory.resolve(stem + ".stdout");
        final Path stderr = directory.resolve(stem + ".stderr");
        final ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(directory.toFile());
        builder.redirectOutput(stdout.toFile());
        builder.redirectError(stderr.toFile());
        builder.environment().put("LC_ALL", "C");
        final Process process = builder.start();
        final boolean finished = waitFor(process, COMMAND_TIMEOUT_SECONDS, command);
        if (!finished) {
            destroyTimedOut(process, command);
            throw new AssertionError("command timed out after 30 seconds: " + String.join(" ", command));
        }
        return new Result(
                process.exitValue(),
                Files.readString(stdout, StandardCharsets.UTF_8),
                Files.readString(stderr, StandardCharsets.UTF_8));
    }

    /**
     * Starts one compiler version probe with discarded output.
     *
     * @param candidate the compiler command name
     * @return whether it answered within the bound with exit code zero
     */
    private static boolean probe(@NotNull final String candidate) {
        final ProcessBuilder builder = new ProcessBuilder(candidate, "--version");
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        final Process process;
        try {
            process = builder.start();
        } catch (final IOException absent) {
            return false;
        }
        if (!waitFor(process, PROBE_TIMEOUT_SECONDS, List.of(candidate, "--version"))) {
            destroyTimedOut(process, List.of(candidate, "--version"));
            return false;
        }
        return process.exitValue() == 0;
    }

    /**
     * Waits for one owned child and destroys it before reporting an interruption.
     *
     * @param process the owned child process
     * @param seconds the positive wait bound in seconds
     * @param command the command used in an actionable interruption failure
     * @return whether the child exited within the bound
     * @throws AssertionError if waiting is interrupted or forced cleanup cannot reap the child
     */
    private static boolean waitFor(@NotNull final Process process, final long seconds,
                                   @NotNull final List<String> command) {
        try {
            return process.waitFor(seconds, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            throw destroyInterrupted(process, command, interrupted);
        }
    }

    /**
     * Destroys an interrupted child, reaps it with a bound and restores the interruption status.
     *
     * @param process the owned child process
     * @param command the command used in an actionable failure
     * @param interrupted the initial interrupted wait
     * @return an assertion error to throw after cleanup and interruption restoration
     */
    @NotNull
    private static AssertionError destroyInterrupted(@NotNull final Process process,
                                                     @NotNull final List<String> command,
                                                     @NotNull final InterruptedException interrupted) {
        destroyProcessTree(process);
        final boolean reaped;
        try {
            reaped = process.waitFor(DESTROY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final InterruptedException cleanupInterrupted) {
            interrupted.addSuppressed(cleanupInterrupted);
            Thread.currentThread().interrupt();
            return new AssertionError("interrupted while reaping child process", interrupted);
        }
        if (!reaped) {
            Thread.currentThread().interrupt();
            return new AssertionError("interrupted command survived forced destruction: "
                    + String.join(" ", command), interrupted);
        }
        Thread.currentThread().interrupt();
        return new AssertionError("interrupted while waiting for child process", interrupted);
    }

    /**
     * Forcibly destroys one timed-out owned child and verifies bounded reaping.
     *
     * @param process the owned child process
     * @param command the command used in an actionable failure
     * @throws AssertionError if the child remains alive after forced destruction
     */
    private static void destroyTimedOut(@NotNull final Process process, @NotNull final List<String> command) {
        destroyProcessTree(process);
        if (!waitFor(process, DESTROY_TIMEOUT_SECONDS, command)) {
            throw new AssertionError("timed-out command survived forced destruction: " + String.join(" ", command));
        }
    }

    /**
     * Forcibly destroys a process's current descendants before its owned direct child.
     *
     * <p>Compilers are drivers that delegate work to child processes. Killing the driver first reparents those workers,
     * after which they cannot be discovered through the owned process. The snapshot therefore precedes destruction of
     * the direct child.
     *
     * @param process the owned direct child whose current descendants are also owned
     */
    private static void destroyProcessTree(@NotNull final Process process) {
        final List<ProcessHandle> descendants = process.descendants().toList();
        for (final ProcessHandle descendant : descendants) {
            descendant.destroyForcibly();
        }
        process.destroyForcibly();
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DESTROY_TIMEOUT_SECONDS);
        for (final ProcessHandle descendant : descendants) {
            awaitDestroyedDescendant(descendant, deadline);
        }
    }

    /**
     * Waits for one forcibly destroyed descendant before its parent is reported as cleaned up.
     *
     * @param descendant the owned descendant whose termination is awaited
     * @param deadline the monotonic deadline for all descendant reaping
     * @throws AssertionError if reaping times out or is interrupted
     */
    private static void awaitDestroyedDescendant(@NotNull final ProcessHandle descendant, final long deadline) {
        final long remainingNanos = deadline - System.nanoTime();
        if (remainingNanos <= 0L) {
            throw new AssertionError("forced descendant survived cleanup: " + descendant.pid());
        }
        try {
            descendant.onExit().get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while reaping forced descendant", interrupted);
        } catch (final java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new AssertionError("forced descendant survived cleanup: " + descendant.pid(), failure);
        }
    }

    /**
     * Captures one completed command's status and redirected output.
     *
     * @param exitCode the child exit status
     * @param stdout exact UTF-8 standard output
     * @param stderr exact UTF-8 standard error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(int exitCode, @NotNull String stdout, @NotNull String stderr) {
    }
}

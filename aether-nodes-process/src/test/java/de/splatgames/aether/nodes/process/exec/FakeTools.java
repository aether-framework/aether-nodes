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

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Builds and observes bounded FakeTool child-JVM scenarios for process tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FakeTools {

    /**
     * Poll interval for ready files and liveness.
     */
    private static final long POLL_NANOS = 5_000_000L;

    /**
     * Prevents construction of the static test helper.
     */
    private FakeTools() {
    }

    /**
     * Creates a command that launches FakeTool from the current test-classes directory.
     *
     * @param script ordered helper tokens
     * @return immutable command using the default minimal environment
     * @throws NullPointerException if {@code script} or an element is {@code null}
     */
    @NotNull
    static Command command(@NotNull final String @NotNull ... script) {
        Objects.requireNonNull(script, "script");
        final List<String> arguments = new ArrayList<>();
        arguments.add("-Xshare:auto");
        arguments.add("-XX:TieredStopAtLevel=1");
        arguments.add("-XX:+UseSerialGC");
        arguments.add("-Xmx64m");
        arguments.add("-cp");
        arguments.add(codeSource().toString());
        arguments.add(FakeTool.class.getName());
        for (final String token : script) {
            arguments.add(Objects.requireNonNull(token, "script contains null"));
        }
        return Command.of(javaExecutable().toString(), arguments);
    }

    /**
     * Waits for and parses a pid file within the supplied monotonic bound.
     *
     * @param file pid file
     * @param bound maximum wait
     * @return parsed pid
     */
    static long awaitPidFile(@NotNull final Path file, @NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        while (System.nanoTime() - deadline < 0L) {
            if (Files.isRegularFile(file)) {
                try {
                    final String text = Files.readString(file).trim();
                    if (!text.isEmpty()) {
                        return Long.parseLong(text);
                    }
                } catch (final IOException exception) {
                    throw new AssertionError("cannot read pid file " + file, exception);
                }
            }
            LockSupport.parkNanos(POLL_NANOS);
        }
        assertThat(file).as("non-empty pid file appeared within %s", bound).isRegularFile();
        throw new AssertionError("pid file remained empty within " + bound + ": " + file);
    }

    /**
     * Waits for one process id to become absent or non-live.
     *
     * @param pid observed pid
     * @param bound maximum wait
     */
    static void awaitDead(final long pid, @NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        while (handle.isPresent() && handle.get().isAlive() && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(POLL_NANOS);
            handle = ProcessHandle.of(pid);
        }
        assertThat(handle.isEmpty() || !handle.get().isAlive())
                .as("pid %s became dead within %s", pid, bound)
                .isTrue();
    }

    /**
     * Returns small finite limits for process tests.
     *
     * @return timeout ten seconds, short kill waits, and short drain grace
     */
    @NotNull
    static ExecLimits fastLimits() {
        return ExecLimits.defaults()
                .withTimeout(Duration.ofSeconds(10))
                .withKillGrace(Duration.ofMillis(200))
                .withKillWait(Duration.ofMillis(500))
                .withDrainGrace(Duration.ofMillis(100));
    }

    /**
     * Resolves the current JVM executable.
     *
     * @return absolute executable path
     */
    @NotNull
    static Path javaExecutable() {
        final String executable = System.getProperty("os.name", "").startsWith("Windows") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toAbsolutePath().normalize();
    }

    /**
     * Resolves the test-classes code source without loading framework classes in the child.
     *
     * @return absolute test-classes path
     */
    @NotNull
    private static Path codeSource() {
        try {
            return Path.of(FakeTool.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize();
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException("FakeTool code source is not a file URI", exception);
        }
    }
}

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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.internal.ProcessTree;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import de.splatgames.aether.nodes.process.isolation.worker.AotSession;
import de.splatgames.aether.nodes.process.isolation.worker.LaunchWrapper;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Creates a private argument file, sanitizes the worker environment, and starts one child JVM.
 *
 * <p>All construction and operating-system failures are converted to {@link Failed}; a successful result owns a
 * running {@link WorkerProcess}. The launcher always removes the three JVM option injection variables and
 * {@code CLASSPATH}. On non-Windows systems every command and environment string must be representable in the parent
 * JDK's native argument encoding. This check intentionally mirrors the external-execution package's launch validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerLauncher {

    /**
     * Maximum private-directory entries removed after a launch failure.
     */
    private static final int MAX_DELETE_ENTRIES = 1_000;

    /**
     * Environment variables that may inject JVM options or class path.
     */
    @NotNull
    private static final List<String> STRIPPED_ENVIRONMENT =
            List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "CLASSPATH");

    /**
     * Prevents construction of the static utility.
     */
    private WorkerLauncher() {
    }

    /**
     * Represents either a started worker or a value failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Launch permits Started, Failed {
    }

    /**
     * Transfers ownership of a successfully launched worker process.
     *
     * @param process started worker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Started(@NotNull WorkerProcess process) implements Launch {

        /**
         * Rejects a null process before retaining the launch result.
         *
         * @throws NullPointerException if {@code process} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Started {
            Objects.requireNonNull(process, "process");
        }
    }

    /**
     * Describes why no usable worker process was launched.
     *
     * @param detail deterministic launch-failure detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Failed(@NotNull String detail) implements Launch {

        /**
         * Rejects a null detail before retaining the launch result.
         *
         * @throws NullPointerException if {@code detail} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(detail, "detail");
        }
    }

    /**
     * Launches one worker without allowing launch mechanics to escape as exceptions.
     *
     * @param spec immutable worker configuration
     * @return started process or classified launch detail
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    @NotNull
    public static Launch launch(@NotNull final WorkerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        final Path directory;
        try {
            directory = TempDirectories.create("aether-worker-");
        } catch (final IOException | SecurityException exception) {
            return new Failed("cannot create private worker directory: " + message(exception));
        }
        final Launch result;
        try {
            result = launchInDirectory(spec, directory);
        } catch (final RuntimeException exception) {
            TempDirectories.deleteRecursively(directory, MAX_DELETE_ENTRIES);
            return new Failed("cannot launch worker: " + exception.getClass().getName() + ": " + message(exception));
        }
        if (result instanceof Failed) {
            TempDirectories.deleteRecursively(directory, MAX_DELETE_ENTRIES);
        }
        return result;
    }

    /**
     * Performs launch steps after the private directory has been created.
     *
     * @param spec immutable worker configuration
     * @param directory private working directory
     * @return started process or failure detail
     */
    @NotNull
    private static Launch launchInDirectory(@NotNull final WorkerSpec spec,
            @NotNull final Path directory) {
        final AotSession aot = spec.aotCache().plan(spec);
        try {
            final List<String> command = WorkerCommand.withJvmOptions(spec.command(), aot.jvmOptions());
            final Path argfile = directory.resolve("worker.args");
            try {
                Files.write(argfile, WorkerCommand.argfile(command.subList(1, command.size())));
            } catch (final IOException | SecurityException exception) {
                return failed(aot, "cannot write worker argument file: " + message(exception));
            }
            if (spec.launchWrapper() == LaunchWrapper.none() && !Files.isRegularFile(spec.javaExecutable())) {
                return failed(aot, "java executable " + spec.javaExecutable() + " does not exist");
            }
            final List<String> hostCommand = List.of(spec.javaExecutable().toString(), "@" + argfile);
            final List<String> wrapped;
            try {
                wrapped = checkedWrapperResult(spec.launchWrapper().wrap(hostCommand));
            } catch (final RuntimeException exception) {
                return failed(aot, "launch wrapper failed: " + exception.getClass().getName() + ": "
                        + message(exception));
            }
            final Map<String, String> environment;
            try {
                environment = sanitizedEnvironment(spec, OsFamily.current());
            } catch (final RuntimeException exception) {
                return failed(aot, "cannot resolve worker environment: " + message(exception));
            }
            final String encodingFailure = validateEncoding(
                    wrapped, environment, platformCharset(), OsFamily.current());
            if (encodingFailure != null) {
                return failed(aot, encodingFailure);
            }
            final ProcessBuilder builder = new ProcessBuilder(wrapped);
            builder.directory(directory.toFile());
            builder.environment().clear();
            builder.environment().putAll(environment);
            builder.redirectInput(ProcessBuilder.Redirect.PIPE);
            builder.redirectOutput(ProcessBuilder.Redirect.PIPE);
            builder.redirectError(ProcessBuilder.Redirect.PIPE);
            final Process started;
            try {
                started = builder.start();
            } catch (final IOException | SecurityException exception) {
                return failed(aot, "cannot start " + programName(wrapped.get(0)) + ": " + message(exception));
            }
            try {
                return new Started(new ChildWorkerProcess(started, directory, spec.limits(), aot));
            } catch (final RuntimeException exception) {
                ProcessTree.terminate(started.toHandle(), Duration.ZERO, Duration.ofSeconds(2));
                return failed(aot, "cannot attach worker process: " + message(exception));
            }
        } catch (final RuntimeException | Error failure) {
            aot.abandon();
            throw failure;
        }
    }

    /**
     * Abandons an unstarted AOT session and creates a launch failure.
     *
     * @param aot planned AOT role
     * @param detail launch failure detail
     * @return classified launch failure
     */
    @NotNull
    private static Failed failed(@NotNull final AotSession aot, @NotNull final String detail) {
        aot.abandon();
        return new Failed(detail);
    }

    /**
     * Validates and snapshots a wrapper result before {@link ProcessBuilder} can observe caller mutation.
     *
     * @param command wrapper result
     * @return immutable validated command
     * @throws NullPointerException if {@code command} is {@code null}
     * @throws IllegalArgumentException if it is empty or contains a null or NUL value
     */
    @NotNull
    private static List<String> checkedWrapperResult(@NotNull final List<String> command) {
        Objects.requireNonNull(command, "wrapper command");
        if (command.isEmpty()) {
            throw new IllegalArgumentException("wrapper command must not be empty");
        }
        final List<String> copy = new ArrayList<>(command.size());
        for (final String value : command) {
            final String checked = Objects.requireNonNull(value, "wrapper command contains null");
            if (checked.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("wrapper command contains NUL");
            }
            copy.add(checked);
        }
        return List.copyOf(copy);
    }

    /**
     * Resolves and strips the worker environment with platform-appropriate name matching.
     *
     * @param spec worker configuration
     * @param os current operating-system family
     * @return mutable deterministic environment snapshot
     */
    @NotNull
    private static Map<String, String> sanitizedEnvironment(@NotNull final WorkerSpec spec,
            @NotNull final OsFamily os) {
        final Map<String, String> result = new LinkedHashMap<>(spec.environment().resolve(System.getenv()));
        for (final String stripped : STRIPPED_ENVIRONMENT) {
            if (os.isWindows()) {
                final List<String> names = List.copyOf(result.keySet());
                for (final String name : names) {
                    if (name.equalsIgnoreCase(stripped)) {
                        result.remove(name);
                    }
                }
            } else {
                result.remove(stripped);
            }
        }
        return result;
    }

    /**
     * Selects the native argument encoding used by the parent JDK, with UTF-8 as fallback.
     *
     * @return resolved supported charset
     */
    @NotNull
    static Charset platformCharset() {
        final String jnu = System.getProperty("sun.jnu.encoding");
        final String nativeEncoding = System.getProperty("native.encoding");
        final String name = jnu == null || jnu.isBlank() ? nativeEncoding : jnu;
        if (name == null || name.isBlank()) {
            return StandardCharsets.UTF_8;
        }
        try {
            return Charset.forName(name);
        } catch (final IllegalCharsetNameException | UnsupportedCharsetException exception) {
            return StandardCharsets.UTF_8;
        }
    }

    /**
     * Validates lossless encoding of every launch-vector and environment string on non-Windows hosts.
     *
     * @param command complete wrapped command
     * @param environment resolved sanitized environment
     * @param charset native encoding
     * @param os target operating-system family
     * @return first failure detail, or {@code null} when representable or Windows uses UTF-16
     * @throws NullPointerException if an argument or collection element is {@code null}
     */
    @Nullable
    static String validateEncoding(@NotNull final List<String> command,
            @NotNull final Map<String, String> environment,
            @NotNull final Charset charset,
            @NotNull final OsFamily os) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(charset, "charset");
        Objects.requireNonNull(os, "os");
        if (os.isWindows()) {
            return null;
        }
        for (int index = 0; index < command.size(); index++) {
            final String value = Objects.requireNonNull(command.get(index), "command contains null");
            final CharsetEncoder encoder = charset.newEncoder();
            if (!encoder.canEncode(value)) {
                final String item = index == 0 ? "program path" : "argument " + index;
                return item + " cannot be represented in " + charset.displayName(Locale.ROOT);
            }
        }
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "environment contains null key");
            final String value = Objects.requireNonNull(entry.getValue(), "environment contains null value");
            if (!charset.newEncoder().canEncode(name + '=' + value)) {
                return "environment variable " + name + " cannot be represented in "
                        + charset.displayName(Locale.ROOT);
            }
        }
        return null;
    }

    /**
     * Derives a bounded display name from a wrapper program path.
     *
     * @param program path or bare name
     * @return final file-name component when available
     */
    @NotNull
    private static String programName(@NotNull final String program) {
        try {
            final Path path = Path.of(program);
            final Path fileName = path.getFileName();
            return fileName == null ? program : fileName.toString();
        } catch (final RuntimeException exception) {
            return program;
        }
    }

    /**
     * Returns a non-null bounded throwable message.
     *
     * @param throwable failure to describe
     * @return message or throwable type when no message exists
     */
    @NotNull
    private static String message(@NotNull final Throwable throwable) {
        final String value = throwable.getMessage();
        return value == null || value.isBlank() ? throwable.getClass().getSimpleName() : value;
    }
}

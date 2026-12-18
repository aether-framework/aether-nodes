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

import de.splatgames.aether.nodes.process.exec.ArgumentFiles;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds the deterministic logical worker command and its Java-launcher argument file.
 *
 * <p>The launcher command is assembled once when a {@link WorkerSpec} is built. Every argument after the executable is
 * written as one quoted UTF-8 token. Escaping follows the Java launcher grammar and therefore differs deliberately from
 * shell quoting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerCommand {

    /**
     * Prefix of the serial garbage-collector switch.
     */
    private static final String SERIAL_GC = "-XX:+UseSerialGC";

    /**
     * Prefix of the parallel garbage-collector switch.
     */
    private static final String PARALLEL_GC = "-XX:+UseParallelGC";

    /**
     * Compact-object-header opt-in switch.
     */
    private static final String COMPACT_HEADERS = "-XX:+UseCompactObjectHeaders";

    /**
     * Tiered compiler stop-level prefix.
     */
    private static final String TIERED_LEVEL = "-XX:TieredStopAtLevel=";

    /**
     * Prevents construction of the static utility.
     */
    private WorkerCommand() {
    }

    /**
     * Builds the complete unwrapped logical worker command.
     *
     * @param javaExecutable Java launcher path
     * @param classPath worker class path
     * @param limits hard and supervision limits
     * @param jvmFlags validated caller flags in order
     * @param debugPort debugger port, or zero when disabled
     * @param mainClass worker main binary name
     * @return immutable command list beginning with the Java executable
     * @throws NullPointerException if a reference argument or flag is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> command(@NotNull final Path javaExecutable,
            @NotNull final ClassPath classPath,
            @NotNull final IsolationLimits limits,
            @NotNull final List<String> jvmFlags,
            final int debugPort,
            @NotNull final String mainClass) {
        Objects.requireNonNull(javaExecutable, "javaExecutable");
        Objects.requireNonNull(classPath, "classPath");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(jvmFlags, "jvmFlags");
        Objects.requireNonNull(mainClass, "mainClass");
        final List<String> result = new ArrayList<>(24 + jvmFlags.size());
        result.add(javaExecutable.toString());
        result.add("-cp");
        result.add(classPath.joined());
        result.add("-Xmx" + limits.heapBytes());
        result.add("-XX:+ExitOnOutOfMemoryError");
        result.add("-XX:+DisplayVMOutputToStderr");
        result.add("-XX:MaxMetaspaceSize=" + limits.metaspaceBytes());
        result.add("-XX:MaxDirectMemorySize=" + limits.directMemoryBytes());
        result.add("-XX:ReservedCodeCacheSize=" + limits.codeCacheBytes());
        result.add("-XX:ActiveProcessorCount=" + limits.processors());
        result.add("-Xss1m");
        result.add("-XX:-UsePerfData");
        result.add("-XX:-CreateCoredumpOnCrash");
        result.add("-Xlog:disable");
        result.add("-Xlog:all=warning:stderr");
        for (final String flag : jvmFlags) {
            result.add(Objects.requireNonNull(flag, "jvmFlags contains null"));
        }
        result.add("-Dfile.encoding=UTF-8");
        result.add("-Dstdout.encoding=UTF-8");
        result.add("-Dstderr.encoding=UTF-8");
        result.add("-Djava.awt.headless=true");
        if (debugPort > 0) {
            result.add("-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,quiet=y,address=127.0.0.1:"
                    + debugPort);
        }
        result.add(mainClass);
        result.add("--eval-stack=" + limits.evaluationStackBytes());
        result.add("--max-frame=" + limits.maxFrameBytes());
        return List.copyOf(result);
    }

    /**
     * Inserts launch-specific JVM options immediately before the worker main class.
     *
     * <p>The logical command always ends with the main class and the evaluation-stack and frame-limit arguments. An
     * empty option list returns the original command identity because no launch-specific command is needed.
     *
     * @param command complete logical worker command
     * @param options JVM options to insert in order
     * @return {@code command} when {@code options} is empty, otherwise an immutable command with the options inserted
     * @throws NullPointerException if a list or element is {@code null}
     * @throws IllegalArgumentException if {@code command} has fewer than four elements
     */
    @NotNull
    static @Unmodifiable List<String> withJvmOptions(@NotNull final List<String> command,
            @NotNull final List<String> options) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(options, "options");
        if (command.size() < 4) {
            throw new IllegalArgumentException("command must contain an executable and three worker arguments");
        }
        for (final String value : command) {
            Objects.requireNonNull(value, "command contains null");
        }
        if (options.isEmpty()) {
            return command;
        }
        final List<String> result = new ArrayList<>(command.size() + options.size());
        final int insertion = command.size() - 3;
        result.addAll(command.subList(0, insertion));
        for (final String option : options) {
            result.add(Objects.requireNonNull(option, "options contains null"));
        }
        result.addAll(command.subList(insertion, command.size()));
        return List.copyOf(result);
    }

    /**
     * Encodes Java-launcher argument-file tokens in UTF-8.
     *
     * <p>{@link ArgumentFiles#javaArgumentFile(List)} owns the launcher grammar. Worker processes receive
     * {@code LC_ALL=C.UTF-8}, so UTF-8 preserves every validated argument accepted by the launcher on supported hosts.
     *
     * @param arguments arguments after the Java executable
     * @return newly allocated UTF-8 argument-file bytes ending in a line feed
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument contains NUL or an unpaired UTF-16 surrogate
     */
    @NotNull
    static byte[] argfile(@NotNull final List<String> arguments) {
        return ArgumentFiles.javaArgumentFile(arguments).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Reports whether text is not a well-formed sequence of UTF-16 code units.
     *
     * <p>This preflight uses the same pairing rule as {@link ArgumentFiles#javaArgumentFile(List)}. It remains local
     * because JVM-flag validation reports the flag-policy error before a worker argument file is assembled.
     *
     * @param text text to examine
     * @return {@code true} if a high or low surrogate is unpaired
     * @see ArgumentFiles#javaArgumentFile(List)
     */
    private static boolean hasUnpairedSurrogate(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 == text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    return true;
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates one caller-supplied JVM flag against the worker allowlist.
     *
     * @param flag flag to validate
     * @throws NullPointerException if {@code flag} is {@code null}
     * @throws IllegalArgumentException if {@code flag} is not allow-listed or contains NUL or an unpaired surrogate
     */
    public static void validateFlag(@NotNull final String flag) {
        Objects.requireNonNull(flag, "flag");
        if (hasUnpairedSurrogate(flag)) {
            throw new IllegalArgumentException("JVM flag must not contain an unpaired surrogate");
        }
        if (flag.equals(SERIAL_GC) || flag.equals(PARALLEL_GC) || flag.equals(COMPACT_HEADERS)) {
            return;
        }
        if (flag.startsWith(TIERED_LEVEL)) {
            final String value = flag.substring(TIERED_LEVEL.length());
            if (value.equals("1") || value.equals("2") || value.equals("3") || value.equals("4")) {
                return;
            }
            throw notAllowed(flag);
        }
        if (flag.startsWith("-D")) {
            validateProperty(flag);
            return;
        }
        throw notAllowed(flag);
    }

    /**
     * Validates the exact {@code -Dkey=value} grammar and reserved namespaces.
     *
     * @param flag property flag
     */
    private static void validateProperty(@NotNull final String flag) {
        final int equals = flag.indexOf('=', 2);
        if (equals <= 2) {
            throw notAllowed(flag);
        }
        final String key = flag.substring(2, equals);
        final String value = flag.substring(equals + 1);
        if (key.indexOf('\0') >= 0 || value.indexOf('\0') >= 0 || reserved(key)) {
            throw notAllowed(flag);
        }
    }

    /**
     * Tests property namespaces and exact keys owned by the worker host.
     *
     * @param key property key
     * @return {@code true} when callers may not replace the property
     */
    private static boolean reserved(@NotNull final String key) {
        return key.startsWith("java.")
                || key.startsWith("jdk.")
                || key.startsWith("sun.")
                || key.startsWith("os.")
                || key.startsWith("user.")
                || key.equals("file.encoding")
                || key.equals("stdout.encoding")
                || key.equals("stderr.encoding")
                || key.equals("native.encoding")
                || key.equals("line.separator")
                || key.equals("path.separator")
                || key.equals("file.separator");
    }

    /**
     * Creates the stable rejection for a JVM flag.
     *
     * @param flag rejected flag
     * @return exception naming the complete flag
     */
    @NotNull
    private static IllegalArgumentException notAllowed(@NotNull final String flag) {
        return new IllegalArgumentException("JVM flag \"" + flag + "\" is not allowed");
    }

    /**
     * Reports whether the validated flag selects the serial collector.
     *
     * @param flag validated flag
     * @return {@code true} for the serial collector switch
     */
    public static boolean isSerialGc(@NotNull final String flag) {
        return flag.equals(SERIAL_GC);
    }

    /**
     * Reports whether the validated flag selects the parallel collector.
     *
     * @param flag validated flag
     * @return {@code true} for the parallel collector switch
     */
    public static boolean isParallelGc(@NotNull final String flag) {
        return flag.equals(PARALLEL_GC);
    }
}

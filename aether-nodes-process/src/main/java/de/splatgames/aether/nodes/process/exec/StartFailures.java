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

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Centralizes safe launch validation and operating-system message classification.
 *
 * <p>Failure details contain only fixed phrases, program metadata, argument indices, and environment names. Argument
 * and
 * environment values never enter a result. Linux command-length checks reserve room below the kernel aggregate bound
 * and
 * include terminating NUL bytes and native pointer-table entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StartFailures {

    /**
     * Maximum bytes in one Linux argv or envp string excluding its terminating NUL.
     */
    private static final long MAX_LINUX_STRING_BYTES = 131_071L;

    /**
     * Conservative aggregate Linux argv/envp launch bound.
     */
    private static final long MAX_LINUX_COMMAND_BYTES = 2_000_000L;

    /**
     * Native pointer bytes per argv or envp entry on supported 64-bit Linux.
     */
    private static final long POINTER_BYTES = 8L;

    /**
     * Maximum command-line length that {@code cmd.exe} accepts for a batch-script launch.
     */
    private static final int MAX_WINDOWS_SHELL_COMMAND_LENGTH = 8_191;

    /**
     * Prevents construction of the static utility.
     */
    private StartFailures() {
    }

    /**
     * Classifies one JDK launch failure from stable operating-system error-number fragments.
     *
     * @param exception launch exception
     * @return the closest stable failure category, or {@link StartFailure#IO_ERROR}
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    static StartFailure classify(@NotNull final IOException exception) {
        final String message = Objects.toString(Objects.requireNonNull(exception, "exception").getMessage(), "");
        if (message.contains("error: 2 ") || message.contains("error=2,")) {
            return StartFailure.PROGRAM_NOT_FOUND;
        }
        if (message.contains("error: 13 ") || message.contains("error=5,") || message.contains("error=193,")) {
            return StartFailure.NOT_EXECUTABLE;
        }
        if (message.contains("error: 7 ") || message.contains("error=206,")) {
            return StartFailure.COMMAND_TOO_LONG;
        }
        return StartFailure.IO_ERROR;
    }

    /**
     * Produces a fixed safe detail with an optional parenthesized errno description.
     *
     * @param reason classified reason
     * @param exception original launch exception
     * @return a lower-case phrase without a closing period
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String detail(@NotNull final StartFailure reason, @NotNull final IOException exception) {
        Objects.requireNonNull(reason, "reason");
        final String base = switch (reason) {
            case PROGRAM_NOT_FOUND -> "the operating system could not find the program";
            case NOT_EXECUTABLE -> "the operating system rejected the program";
            case COMMAND_TOO_LONG -> "the operating system rejected the command as too long";
            case ARGUMENT_REJECTED -> "the operating system rejected an argument";
            case DIRECTORY_NOT_FOUND -> "the operating system could not use the working directory";
            case SHELL_SCRIPT_REFUSED -> "the program is a Windows batch script";
            case IO_ERROR -> "the operating system could not start the program";
        };
        final String message = Objects.toString(Objects.requireNonNull(exception, "exception").getMessage(), "");
        final int close = message.lastIndexOf(')');
        final int open = close < 0 ? -1 : message.lastIndexOf('(', close);
        if (open >= 0 && open + 1 < close) {
            return base + " (" + message.substring(open + 1, close) + ')';
        }
        return base;
    }

    /**
     * Selects the native argument encoding used by the parent JDK, with UTF-8 as a safe fallback.
     *
     * @return the resolved supported charset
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
     * Reports whether a resolved file name has a Windows batch-script suffix after Win32 trailing normalization.
     *
     * <p>Trailing spaces and dots are removed before a locale-independent comparison with {@code .bat} and
     * {@code .cmd}. A file named exactly {@code .bat} or {@code .cmd} is treated as a script.
     *
     * @param program resolved program path
     * @return {@code true} for a Windows batch-script file name
     * @throws NullPointerException if {@code program} is {@code null}
     */
    static boolean isWindowsShellScript(@NotNull final Path program) {
        Objects.requireNonNull(program, "program");
        final Path fileName = program.getFileName();
        if (fileName == null) {
            return false;
        }
        final String name = fileName.toString();
        int end = name.length();
        while (end > 0 && (name.charAt(end - 1) == '.' || name.charAt(end - 1) == ' ')) {
            end--;
        }
        final String normalized = name.substring(0, end).toLowerCase(Locale.ROOT);
        return normalized.endsWith(".bat") || normalized.endsWith(".cmd");
    }

    /**
     * Applies the Windows batch-script refusal and the trusted-script command-preservation restrictions.
     *
     * <p>Trusted scripts reject {@code cmd.exe} expansion and delimiter characters in both the resolved program path
     * and their arguments.
     *
     * @param program resolved program path
     * @param arguments caller argument values
     * @param allowed whether the command opted in to trusted script execution
     * @param os target operating-system family
     * @return a safe refusal, or {@code null} when launch may continue
     * @throws NullPointerException if a reference argument or collection element is {@code null}
     */
    @Nullable
    static Failure validateShellScript(@NotNull final Path program,
            @NotNull final List<String> arguments,
            final boolean allowed,
            @NotNull final OsFamily os) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(os, "os");
        if (!os.isWindows() || !isWindowsShellScript(program)) {
            return null;
        }
        if (!allowed) {
            return new Failure(
                    StartFailure.SHELL_SCRIPT_REFUSED,
                    fileName(program) + " is a Windows batch script, which cmd.exe would run with "
                            + "reinterpreted arguments");
        }
        if (containsCmdMetacharacter(program.toString())) {
            return new Failure(
                    StartFailure.ARGUMENT_REJECTED,
                    "program path contains a character cmd.exe interprets");
        }
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = Objects.requireNonNull(arguments.get(index), "arguments contains null");
            if (containsCmdMetacharacter(argument)) {
                return new Failure(
                        StartFailure.ARGUMENT_REJECTED,
                        "argument " + index + " contains a character cmd.exe interprets");
            }
        }
        return null;
    }

    /**
     * Validates the exact JDK-produced Windows command line before launch.
     *
     * <p>The command is bounded to the {@code CreateProcessW} limit and, for batch scripts, the shorter
     * {@code cmd.exe} limit. Ordinary programs are parsed back through the Microsoft runtime grammar. Batch scripts
     * skip that proof because {@code cmd.exe} applies a different parser after their program path and arguments have
     * passed
     * {@link #validateShellScript(Path, List, boolean, OsFamily)}.
     *
     * @param program resolved program path
     * @param arguments original caller arguments
     * @param launchArguments arguments passed to the JDK
     * @param allowAmbiguousCommands selected JDK legacy-mode flag
     * @param shellScript whether the resolved program is a Windows batch script
     * @return a safe rejection, or {@code null} when the line fits and round-trips
     * @throws NullPointerException if a reference argument or collection element is {@code null}
     */
    @Nullable
    static Failure validateWindowsCommandLine(@NotNull final Path program,
            @NotNull final List<String> arguments,
            @NotNull final List<String> launchArguments,
            final boolean allowAmbiguousCommands,
            final boolean shellScript) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(launchArguments, "launchArguments");
        final String line;
        try {
            line = JdkWindowsQuoting.commandLine(
                    program.toString(), launchArguments, allowAmbiguousCommands);
        } catch (final IllegalArgumentException exception) {
            return new Failure(StartFailure.ARGUMENT_REJECTED, exception.getMessage());
        }
        if (line.length() > WindowsCommandLine.MAX_COMMAND_LINE_LENGTH) {
            return new Failure(
                    StartFailure.COMMAND_TOO_LONG,
                    "command line is " + line.length() + " characters; the limit is 32766");
        }
        if (shellScript) {
            if (line.length() > MAX_WINDOWS_SHELL_COMMAND_LENGTH) {
                return new Failure(
                        StartFailure.COMMAND_TOO_LONG,
                        "command line is " + line.length() + " characters; the cmd.exe limit is 8191");
            }
            return null;
        }
        final List<String> expected = new ArrayList<>(arguments.size() + 1);
        expected.add(program.toString());
        for (final String argument : arguments) {
            expected.add(Objects.requireNonNull(argument, "arguments contains null"));
        }
        final List<String> parsed = WindowsCommandLine.parse(line);
        if (parsed.equals(expected)) {
            return null;
        }
        final int compared = Math.min(parsed.size(), expected.size());
        int difference = 0;
        while (difference < compared && parsed.get(difference).equals(expected.get(difference))) {
            difference++;
        }
        if (difference == 0) {
            return new Failure(
                    StartFailure.ARGUMENT_REJECTED,
                    "program path cannot be passed on the Windows command line unchanged");
        }
        return new Failure(
                StartFailure.ARGUMENT_REJECTED,
                "argument " + (difference - 1) + " cannot be passed on the Windows command line unchanged");
    }

    /**
     * Reports whether command-line text contains a character interpreted by {@code cmd.exe}.
     *
     * @param text validated resolved program path or argument
     * @return {@code true} for a quote, expansion, delimiter, or control metacharacter
     */
    private static boolean containsCmdMetacharacter(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '"' || character == '%' || character == '^' || character == '&'
                    || character == '|' || character == '<' || character == '>' || character == '!'
                    || character == '\r' || character == '\n') {
                return true;
            }
        }
        return false;
    }

    /**
     * Derives the final program spelling for a safe failure detail.
     *
     * @param program resolved program path
     * @return file name when present, otherwise complete path text
     */
    @NotNull
    private static String fileName(@NotNull final Path program) {
        final Path fileName = program.getFileName();
        return fileName == null ? program.toString() : fileName.toString();
    }

    /**
     * Validates lossless native encoding of the complete launch vector on non-Windows systems.
     *
     * <p>{@code WorkerLauncher.validateEncoding} in the isolation package applies the same platform-encoding rule to
     * its wrapped command.
     *
     * @param program absolute resolved program path
     * @param arguments argument values in launch order
     * @param environment resolved environment
     * @param charset native encoding to validate
     * @param os target operating-system family
     * @return the first safe failure, or {@code null} when every string is representable or Windows uses UTF-16
     * @throws NullPointerException if an argument or collection element is {@code null}
     */
    @Nullable
    static Failure validateEncoding(@NotNull final Path program,
            @NotNull final List<String> arguments,
            @NotNull final Map<String, String> environment,
            @NotNull final Charset charset,
            @NotNull final OsFamily os) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(charset, "charset");
        Objects.requireNonNull(os, "os");
        if (os.isWindows()) {
            return null;
        }
        if (!charset.newEncoder().canEncode(program.toString())) {
            return rejected("program path", charset);
        }
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = Objects.requireNonNull(arguments.get(index), "arguments contains null");
            if (!charset.newEncoder().canEncode(argument)) {
                return rejected("argument " + index, charset);
            }
        }
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "environment contains null key");
            final String value = Objects.requireNonNull(entry.getValue(), "environment contains null value");
            if (!charset.newEncoder().canEncode(name + '=' + value)) {
                return rejected("environment variable " + name, charset);
            }
        }
        return null;
    }

    /**
     * Applies conservative Linux per-string and aggregate argv/envp byte limits.
     *
     * @param program absolute resolved program path
     * @param arguments argument values in launch order
     * @param environment resolved environment
     * @param charset native encoding used for byte counts
     * @return the first command-length failure, or {@code null} when accepted
     * @throws NullPointerException if an argument or collection element is {@code null}
     */
    @Nullable
    static Failure validateLinuxLength(@NotNull final Path program,
            @NotNull final List<String> arguments,
            @NotNull final Map<String, String> environment,
            @NotNull final Charset charset) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(charset, "charset");
        long total = 0L;
        final String programText = program.toString();
        final long programBytes = byteLength(programText, charset);
        if (programBytes > MAX_LINUX_STRING_BYTES) {
            return tooLong("program path", programBytes);
        }
        total += programBytes + 1L;
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = Objects.requireNonNull(arguments.get(index), "arguments contains null");
            final long bytes = byteLength(argument, charset);
            if (bytes > MAX_LINUX_STRING_BYTES) {
                return tooLong("argument " + index, bytes);
            }
            total += bytes + 1L;
        }
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "environment contains null key");
            final String value = Objects.requireNonNull(entry.getValue(), "environment contains null value");
            final long bytes = byteLength(name + '=' + value, charset);
            if (bytes > MAX_LINUX_STRING_BYTES) {
                return tooLong("environment variable " + name, bytes);
            }
            total += bytes + 1L;
        }
        final long entries = 1L + arguments.size() + environment.size();
        total += POINTER_BYTES * entries;
        if (total > MAX_LINUX_COMMAND_BYTES) {
            return new Failure(
                    StartFailure.COMMAND_TOO_LONG,
                    "command uses " + total + " bytes; the limit is " + MAX_LINUX_COMMAND_BYTES);
        }
        return null;
    }

    /**
     * Creates an encoding rejection without retaining the rejected value.
     *
     * @param subject safe program, index, or environment-name label
     * @param charset rejected native encoding
     * @return the failure value
     */
    @NotNull
    private static Failure rejected(@NotNull final String subject, @NotNull final Charset charset) {
        return new Failure(
                StartFailure.ARGUMENT_REJECTED,
                subject + " cannot be represented in the platform encoding " + charset.name());
    }

    /**
     * Creates a per-string Linux length rejection.
     *
     * @param subject safe program, index, or environment-name label
     * @param bytes encoded bytes excluding NUL
     * @return the failure value
     */
    @NotNull
    private static Failure tooLong(@NotNull final String subject, final long bytes) {
        return new Failure(
                StartFailure.COMMAND_TOO_LONG,
                subject + " is " + bytes + " bytes; the limit is " + MAX_LINUX_STRING_BYTES);
    }

    /**
     * Counts bytes with an explicit charset after representability has been validated.
     *
     * @param text text to encode
     * @param charset native encoding
     * @return encoded byte count
     */
    private static long byteLength(@NotNull final String text, @NotNull final Charset charset) {
        return text.getBytes(charset).length;
    }

    /**
     * Carries one safe pre-launch failure category and detail.
     *
     * @param reason stable category
     * @param detail lower-case detail without sensitive values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failure(@NotNull StartFailure reason, @NotNull String detail) {

        /**
         * Rejects absent failure components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Failure {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(detail, "detail");
        }
    }
}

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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Quotes and parses Microsoft C runtime command lines without invoking a shell.
 *
 * <p>Windows starts a process from one UTF-16 command-line string rather than an argument vector. Programs using the
 * Microsoft C runtime, {@code CommandLineToArgvW}, the Java launcher, and LLVM tools interpret backslashes immediately
 * before a double quote specially: an even run opens or closes quoting after contributing half as many backslashes, and
 * an odd run contributes a literal quote after the same halving. Backslashes elsewhere are literal. The program token
 * follows the separate {@code argv[0]} rule: quotes delimit text, while backslashes have no special meaning.
 *
 * <p>{@link #quoteArgument(String)} wraps whitespace, double quotes, {@code *}, and {@code ?}. Quoting wildcards
 * prevents the Windows Java launcher from expanding them. Generated quoted bodies never contain an unescaped adjacent
 * quote pair, so Microsoft runtimes from before and after the 2008 parsing change read them identically.
 * {@code cmd.exe}, batch files, and programs with their own command-line parser are outside these rules. {@link Exec}
 * refuses batch scripts unless a
 * command explicitly opts in through {@link Command#allowWindowsShellScript()}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=windowsCommandLine :
 * final String program = "C:\\Program Files\\tool.exe";
 * final List<String> arguments = List.of("source file.c", "-DNAME=\"value\"");
 * final String line = WindowsCommandLine.commandLine(program, arguments);
 * final List<String> parsed = WindowsCommandLine.parse(line);
 * return parsed.equals(List.of(program, "source file.c", "-DNAME=\"value\""));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits</h2>
 * {@code CreateProcessW} accepts at most 32,766 UTF-16 units excluding its terminating NUL. {@link Exec} checks the
 * exact line passed through the JDK against that limit before launch. Every operation is linear in caller-held text and
 * uses
 * space bounded by its returned value; no cancellation overload is needed for these in-memory values.
 *
 * <h2>Thread safety</h2>
 * The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArgumentFiles
 * @see Command#allowWindowsShellScript()
 */
public final class WindowsCommandLine {

    /**
     * CreateProcessW command-line limit in UTF-16 units, excluding the terminating NUL.
     */
    static final int MAX_COMMAND_LINE_LENGTH = 32_766;

    /**
     * Quoted argument text above which {@link #needsResponseFile(List)} answers {@code true}.
     */
    static final int RESPONSE_FILE_COMMAND_LENGTH = 8_000;

    /**
     * UTF-8 bytes of one argument above which {@link #needsResponseFile(List)} answers {@code true}.
     */
    static final int RESPONSE_FILE_ARGUMENT_BYTES = 32_000;

    /**
     * Prevents construction of the static utility.
     */
    private WindowsCommandLine() {
    }

    /**
     * Quotes one argument according to the Microsoft C runtime rules.
     *
     * <p>An empty argument or an argument containing a double quote, {@code *}, {@code ?}, Unicode whitespace, or a
     * Unicode space character is wrapped in double quotes. Backslash runs are doubled only where required before a
     * quote or the closing delimiter. Unpaired surrogates are retained because a Windows command line is UTF-16.
     *
     * @param argument argument without NUL
     * @return the unchanged or quoted argument
     * @throws NullPointerException if {@code argument} is {@code null}
     * @throws IllegalArgumentException if {@code argument} contains NUL
     */
    @NotNull
    @Contract(pure = true)
    public static String quoteArgument(@NotNull final String argument) {
        requireArgument(argument, -1);
        if (!requiresQuoting(argument)) {
            return argument;
        }
        final long length = quotedLengthChecked(argument);
        final StringBuilder result = new StringBuilder((int) Math.min(Integer.MAX_VALUE, length));
        result.append('"');
        int index = 0;
        while (index < argument.length()) {
            final int runStart = index;
            while (index < argument.length() && argument.charAt(index) == '\\') {
                index++;
            }
            final int backslashes = index - runStart;
            if (index == argument.length()) {
                appendBackslashes(result, backslashes * 2);
                break;
            }
            final char character = argument.charAt(index++);
            if (character == '"') {
                appendBackslashes(result, backslashes * 2 + 1);
                result.append('"');
            } else {
                appendBackslashes(result, backslashes);
                result.append(character);
            }
        }
        return result.append('"').toString();
    }

    /**
     * Quotes an argument list and joins its elements with one space.
     *
     * @param arguments arguments without NUL
     * @return the complete quoted argument portion, or an empty string for an empty list
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument contains NUL
     */
    @NotNull
    @Contract(pure = true)
    public static String quote(@NotNull final List<String> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        long length = Math.max(0, arguments.size() - 1L);
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = requireArgument(arguments.get(index), index);
            length += quotedLengthChecked(argument);
        }
        final StringBuilder result = new StringBuilder((int) Math.min(Integer.MAX_VALUE, length));
        for (int index = 0; index < arguments.size(); index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(quoteArgument(arguments.get(index)));
        }
        return result.toString();
    }

    /**
     * Builds the exact command line for a program path and its arguments.
     *
     * <p>The program is quoted only when empty or when it contains Unicode whitespace or a Unicode space character.
     * Quotes are forbidden in the program because the Windows {@code argv[0]} grammar cannot preserve one. Arguments
     * use {@link #quote(List)}. An empty argument list adds no trailing space.
     *
     * @param program program token without NUL or a double quote
     * @param arguments arguments without NUL
     * @return the complete command line
     * @throws NullPointerException if {@code program}, {@code arguments}, or an argument is {@code null}
     * @throws IllegalArgumentException if the program or an argument contains NUL, or the program contains a double
     * quote
     */
    @NotNull
    @Contract(pure = true)
    public static String commandLine(@NotNull final String program, @NotNull final List<String> arguments) {
        Objects.requireNonNull(program, "program");
        if (program.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("program contains NUL");
        }
        if (program.indexOf('"') >= 0) {
            throw new IllegalArgumentException("program contains a double quote");
        }
        final String quotedArguments = quote(arguments);
        final String programToken = requiresProgramQuoting(program) ? '"' + program + '"' : program;
        return quotedArguments.isEmpty() ? programToken : programToken + ' ' + quotedArguments;
    }

    /**
     * Parses a command line with the Universal C Runtime rules.
     *
     * <p>The first result is always the program token. Consequently an empty input or leading space produces an empty
     * first element. Windows substitutes the current executable path for a genuinely empty process command line; this
     * pure parser has no process context and returns a one-element list containing the empty string instead.
     * Unterminated quotes are accepted using the text accumulated before the end of input.
     *
     * @param commandLine complete UTF-16 command line
     * @return an immutable argument vector including {@code argv[0]}
     * @throws NullPointerException if {@code commandLine} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<String> parse(@NotNull final String commandLine) {
        Objects.requireNonNull(commandLine, "commandLine");
        final List<String> result = new ArrayList<>();
        final StringBuilder program = new StringBuilder();
        int index = 0;
        boolean inQuotes = false;
        while (index < commandLine.length()) {
            final char character = commandLine.charAt(index);
            if (character == '"') {
                inQuotes = !inQuotes;
                index++;
            } else if (!inQuotes && isSeparator(character)) {
                break;
            } else {
                program.append(character);
                index++;
            }
        }
        result.add(program.toString());
        index = skipSeparators(commandLine, index);
        while (index < commandLine.length()) {
            final StringBuilder argument = new StringBuilder();
            inQuotes = false;
            while (index < commandLine.length()) {
                final char character = commandLine.charAt(index);
                if (!inQuotes && isSeparator(character)) {
                    break;
                }
                if (character == '\\') {
                    final int runStart = index;
                    while (index < commandLine.length() && commandLine.charAt(index) == '\\') {
                        index++;
                    }
                    final int backslashes = index - runStart;
                    if (index >= commandLine.length() || commandLine.charAt(index) != '"') {
                        appendBackslashes(argument, backslashes);
                        continue;
                    }
                    appendBackslashes(argument, backslashes / 2);
                    if ((backslashes & 1) != 0) {
                        argument.append('"');
                        index++;
                        continue;
                    }
                    // The even run leaves the following quote for the quote-state rules below.
                }
                if (commandLine.charAt(index) == '"') {
                    if (inQuotes && index + 1 < commandLine.length() && commandLine.charAt(index + 1) == '"') {
                        argument.append('"');
                        index += 2;
                    } else if (inQuotes && index + 1 == commandLine.length()) {
                        index++;
                        break;
                    } else {
                        inQuotes = !inQuotes;
                        index++;
                    }
                } else {
                    argument.append(commandLine.charAt(index++));
                }
            }
            result.add(argument.toString());
            index = skipSeparators(commandLine, index);
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether argument text is large enough to prefer a response file.
     *
     * <p>The answer is {@code true} when the quoted argument portion exceeds 8,000 UTF-16 units or one argument exceeds
     * 32,000 UTF-8 bytes. Equality with either limit is accepted. UTF-8 counting uses three bytes for an unpaired
     * surrogate, matching its lossless WTF-8 width, and does not allocate an encoded copy. Quotes and trailing
     * backslashes alone do not require a response file.
     *
     * @param arguments arguments without NUL
     * @return {@code true} when either response-file threshold is exceeded
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument contains NUL
     */
    @Contract(pure = true)
    public static boolean needsResponseFile(@NotNull final List<String> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        long commandLength = Math.max(0, arguments.size() - 1L);
        boolean oversizedArgument = false;
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = requireArgument(arguments.get(index), index);
            commandLength += quotedLengthChecked(argument);
            if (utf8Length(argument) > RESPONSE_FILE_ARGUMENT_BYTES) {
                oversizedArgument = true;
            }
        }
        return commandLength > RESPONSE_FILE_COMMAND_LENGTH || oversizedArgument;
    }

    /**
     * Returns the exact UTF-16 length of one quoted argument without allocating the quoted text.
     *
     * @param argument argument without NUL
     * @return quoted or unchanged length
     * @throws NullPointerException if {@code argument} is {@code null}
     * @throws IllegalArgumentException if {@code argument} contains NUL
     */
    @Contract(pure = true)
    static long quotedLength(@NotNull final String argument) {
        requireArgument(argument, -1);
        return quotedLengthChecked(argument);
    }

    /**
     * Counts a validated argument's quoted units.
     *
     * @param argument validated argument
     * @return exact quoted or unchanged length
     */
    private static long quotedLengthChecked(@NotNull final String argument) {
        if (!requiresQuoting(argument)) {
            return argument.length();
        }
        long length = 2L;
        int index = 0;
        while (index < argument.length()) {
            final int runStart = index;
            while (index < argument.length() && argument.charAt(index) == '\\') {
                index++;
            }
            final int backslashes = index - runStart;
            if (index == argument.length()) {
                return length + backslashes * 2L;
            }
            length += argument.charAt(index) == '"' ? backslashes * 2L + 2L : backslashes + 1L;
            index++;
        }
        return length;
    }

    /**
     * Validates one argument without exposing its text.
     *
     * @param argument candidate argument
     * @param index argument index, or {@code -1} for the singular API
     * @return the validated argument
     * @throws NullPointerException if {@code argument} is {@code null}
     * @throws IllegalArgumentException if {@code argument} contains NUL
     */
    @NotNull
    private static String requireArgument(@NotNull final String argument, final int index) {
        Objects.requireNonNull(argument, index < 0 ? "argument" : "arguments contains null");
        if (argument.indexOf('\0') >= 0) {
            final String subject = index < 0 ? "argument" : "argument " + index;
            throw new IllegalArgumentException(subject + " contains NUL");
        }
        return argument;
    }

    /**
     * Reports whether the general argument grammar requires wrapping.
     *
     * @param argument validated argument
     * @return {@code true} for empty text or a special UTF-16 unit
     */
    private static boolean requiresQuoting(@NotNull final String argument) {
        if (argument.isEmpty()) {
            return true;
        }
        for (int index = 0; index < argument.length(); index++) {
            final char character = argument.charAt(index);
            if (character == '"' || character == '*' || character == '?'
                    || Character.isWhitespace(character) || Character.isSpaceChar(character)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether the special program token requires wrapping.
     *
     * @param program validated program text
     * @return {@code true} for empty text or Unicode whitespace
     */
    private static boolean requiresProgramQuoting(@NotNull final String program) {
        if (program.isEmpty()) {
            return true;
        }
        for (int index = 0; index < program.length(); index++) {
            final char character = program.charAt(index);
            if (Character.isWhitespace(character) || Character.isSpaceChar(character)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Counts UTF-8 bytes while retaining the lossless width of unpaired surrogates.
     *
     * @param text validated text
     * @return UTF-8 or WTF-8 byte length
     */
    static long utf8Length(@NotNull final String text) {
        long length = 0L;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character <= 0x7F) {
                length++;
            } else if (character <= 0x7FF) {
                length += 2L;
            } else if (Character.isHighSurrogate(character) && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                length += 4L;
                index++;
            } else {
                length += 3L;
            }
        }
        return length;
    }

    /**
     * Appends one run of literal backslashes.
     *
     * @param target destination builder
     * @param count number of backslashes
     */
    private static void appendBackslashes(@NotNull final StringBuilder target, final int count) {
        target.append("\\".repeat(count));
    }

    /**
     * Reports whether a UTF-16 unit separates command-line arguments.
     *
     * @param character candidate unit
     * @return {@code true} for space or horizontal tab
     */
    private static boolean isSeparator(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Skips one complete space-and-tab run.
     *
     * @param text command line
     * @param start first candidate separator
     * @return index of the next non-separator or the end
     */
    private static int skipSeparators(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length() && isSeparator(text.charAt(index))) {
            index++;
        }
        return index;
    }
}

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
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Mirrors the JDK's Windows {@code ProcessImpl} command-line construction.
 *
 * <p>The JDK has a default legacy mode and an opt-in strict mode selected by
 * {@code jdk.lang.Process.allowAmbiguousCommands}. Legacy mode passes an already quoted argument through verbatim, so
 * Nodes pre-quotes every argument with {@link WindowsCommandLine}. Strict mode performs JDK quoting itself and
 * therefore receives raw arguments. Reproducing both transformations lets {@link Exec} validate the exact command line
 * before the
 * JDK reaches {@code CreateProcessW} without reflective access to JDK internals.
 *
 * <p>The property is read for every start, as the JDK does. A concurrent property change between the two independent
 * reads is outside the execution contract. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JdkWindowsQuoting {

    /**
     * Property controlling the JDK's strict Windows command mode.
     */
    private static final String AMBIGUOUS_COMMANDS_PROPERTY = "jdk.lang.Process.allowAmbiguousCommands";

    /**
     * Prevents construction of the static utility.
     */
    private JdkWindowsQuoting() {
    }

    /**
     * Reads the JDK ambiguity property using the JDK's default and case rules.
     *
     * @return {@code false} only when the current property value equals {@code false}, ignoring case
     */
    static boolean allowAmbiguousCommands() {
        return !"false".equalsIgnoreCase(System.getProperty(AMBIGUOUS_COMMANDS_PROPERTY, "true"));
    }

    /**
     * Prepares arguments for one JDK launch mode.
     *
     * @param arguments caller arguments
     * @param allowAmbiguousCommands {@code true} for legacy mode
     * @return an immutable quoted legacy list or raw strict-mode copy
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if a legacy argument contains NUL
     */
    @NotNull
    static @Unmodifiable List<String> launchArguments(@NotNull final List<String> arguments,
            final boolean allowAmbiguousCommands) {
        Objects.requireNonNull(arguments, "arguments");
        if (!allowAmbiguousCommands) {
            return List.copyOf(arguments);
        }
        final List<String> result = new ArrayList<>(arguments.size());
        for (final String argument : arguments) {
            result.add(WindowsCommandLine.quoteArgument(
                    Objects.requireNonNull(argument, "arguments contains null")));
        }
        return List.copyOf(result);
    }

    /**
     * Reproduces the command line the JDK constructs for Windows.
     *
     * <p>Legacy mode conditionally quotes the program and uses the legacy argument grammar. Strict mode always quotes
     * the program, applies safe executable quoting to names ending in {@code .exe} or containing no dot, and otherwise
     * applies the batch-command grammar. Rejections name only the argument index and never retain its value.
     *
     * @param program resolved program path
     * @param launchArguments arguments passed to {@link ProcessBuilder}
     * @param allowAmbiguousCommands {@code true} for legacy mode
     * @return the exact JDK command line
     * @throws NullPointerException if {@code program}, {@code launchArguments}, or an element is {@code null}
     * @throws IllegalArgumentException if the program or an argument has a quote shape rejected by strict JDK mode
     */
    @NotNull
    static String commandLine(@NotNull final String program,
            @NotNull final List<String> launchArguments,
            final boolean allowAmbiguousCommands) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(launchArguments, "launchArguments");
        final StringBuilder result = new StringBuilder();
        final Verification verification;
        if (allowAmbiguousCommands) {
            if (needsEscaping(Verification.LEGACY, program, -1)) {
                result.append('"').append(program).append('"');
            } else {
                result.append(program);
            }
            verification = Verification.LEGACY;
        } else {
            if (program.indexOf('"') >= 0) {
                throw new IllegalArgumentException("program path has an embedded quote the JDK rejects");
            }
            result.append('"').append(program).append('"');
            verification = isExe(program) ? Verification.WIN32_SAFE : Verification.CMD_BAT;
        }
        for (int index = 0; index < launchArguments.size(); index++) {
            final String argument = Objects.requireNonNull(
                    launchArguments.get(index), "launchArguments contains null");
            result.append(' ');
            appendArgument(result, argument, verification, index);
        }
        return result.toString();
    }

    /**
     * Appends one argument according to the selected JDK verification mode.
     *
     * @param target command-line destination
     * @param argument argument to append
     * @param verification selected mode
     * @param index zero-based caller argument index
     */
    private static void appendArgument(@NotNull final StringBuilder target,
            @NotNull final String argument,
            @NotNull final Verification verification,
            final int index) {
        if (needsEscaping(verification, argument, index)) {
            target.append('"');
            if (verification == Verification.WIN32_SAFE) {
                for (int offset = 0; offset < argument.length(); offset++) {
                    final char character = argument.charAt(offset);
                    if (character == '"') {
                        appendBackslashes(target, countLeadingBackslashes(argument, offset) + 1);
                    }
                    target.append(character);
                }
            } else {
                target.append(argument);
            }
            if (verification == Verification.WIN32_SAFE || verification == Verification.LEGACY) {
                appendBackslashes(target, countLeadingBackslashes(argument, argument.length()));
            }
            target.append('"');
        } else if (verification == Verification.WIN32_SAFE && isQuoted(argument) && argument.length() > 2) {
            final int finalQuote = argument.length() - 1;
            target.append(argument, 0, finalQuote);
            appendBackslashes(target, countLeadingBackslashes(argument, finalQuote));
            target.append('"');
        } else {
            target.append(argument);
        }
    }

    /**
     * Applies the JDK's mode-specific escaping predicate and quote-shape rejection.
     *
     * @param verification selected mode
     * @param argument candidate argument
     * @param index zero-based caller argument index, or {@code -1} for the legacy program
     * @return {@code true} when the JDK wraps the value
     * @throws IllegalArgumentException if strict mode rejects the value's embedded quote shape
     */
    private static boolean needsEscaping(@NotNull final Verification verification,
            @NotNull final String argument,
            final int index) {
        if (argument.isEmpty()) {
            return true;
        }
        final boolean quoted = isQuoted(argument);
        final boolean embeddedQuote = unquote(argument).indexOf('"') >= 0;
        if ((verification == Verification.CMD_BAT && embeddedQuote)
                || (verification == Verification.WIN32_SAFE && quoted && embeddedQuote)) {
            final String subject = index < 0 ? "program path" : "argument " + index;
            throw new IllegalArgumentException(subject + " has an embedded quote the JDK rejects");
        }
        if (!quoted) {
            for (int offset = 0; offset < argument.length(); offset++) {
                final char character = argument.charAt(offset);
                if (Character.isLetterOrDigit(character)) {
                    continue;
                }
                if (Character.isSpaceChar(character) || Character.isWhitespace(character)
                        || verification.escapeCharacters().indexOf(character) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Removes a complete outer quote pair as the JDK does.
     *
     * @param argument candidate argument
     * @return inner text when quoted, otherwise the original text
     */
    @NotNull
    private static String unquote(@NotNull final String argument) {
        return isQuoted(argument) ? argument.substring(1, argument.length() - 1) : argument;
    }

    /**
     * Reports whether text has the JDK's complete outer quote pair.
     *
     * @param argument candidate text
     * @return {@code true} for at least two units beginning and ending with a quote
     */
    private static boolean isQuoted(@NotNull final String argument) {
        return argument.length() >= 2 && argument.charAt(0) == '"' && argument.charAt(argument.length() - 1) == '"';
    }

    /**
     * Classifies a strict-mode executable name using Windows path separators independent of the host platform.
     *
     * @param program resolved Windows path
     * @return {@code true} for an {@code .exe} suffix or a file name without a dot
     */
    private static boolean isExe(@NotNull final String program) {
        final int separator = Math.max(program.lastIndexOf('/'), program.lastIndexOf('\\'));
        final String name = program.substring(separator + 1).toUpperCase(Locale.ROOT);
        return name.endsWith(".EXE") || name.indexOf('.') < 0;
    }

    /**
     * Counts consecutive backslashes immediately before one offset.
     *
     * @param text argument text
     * @param offset exclusive end offset
     * @return number of adjacent preceding backslashes
     */
    private static int countLeadingBackslashes(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && text.charAt(start - 1) == '\\') {
            start--;
        }
        return offset - start;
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
     * Holds one JDK command-line verification character set and its wrap-triggering characters.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Verification {

        /**
         * Batch-command rules used for strict-mode non-executable extensions.
         */
        CMD_BAT("\"<>&|^"),

        /**
         * Safe executable rules used by strict mode.
         */
        WIN32_SAFE("\"<>"),

        /**
         * Default legacy rules.
         */
        LEGACY("");

        /**
         * Characters that require wrapping in unquoted text.
         */
        @NotNull
        private final String escapeCharacters;

        /**
         * Creates one immutable mode.
         *
         * @param escapeCharacters characters that require wrapping
         */
        Verification(@NotNull final String escapeCharacters) {
            this.escapeCharacters = escapeCharacters;
        }

        /**
         * Returns characters that require wrapping in unquoted text.
         *
         * @return immutable character string
         */
        @NotNull
        private String escapeCharacters() {
            return this.escapeCharacters;
        }
    }
}

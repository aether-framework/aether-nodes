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

import java.util.List;
import java.util.Objects;

/**
 * Writes response-file text for GNU-compatible tools and argument-file text for the Java launcher.
 *
 * <p>Both formats double-quote every token, append {@code \n} after every argument, and emit no byte-order mark. A GNU
 * argument can itself contain a literal line feed; the Java format escapes it. The returned text must be written with
 * an explicit encoding suitable for the receiving program. GNU tools on
 * Linux and macOS normally consume UTF-8 under a UTF-8 locale. The Java launcher consumes its native encoding: UTF-8
 * works under a UTF-8 locale, a {@code C} locale replaces non-ASCII input, and the Windows launcher uses the active
 * ANSI code page.
 *
 * <h2>GNU response files</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=gnuResponseFile :
 * final List<String> arguments = List.of("-o", "output file.o", "source file.c");
 * final String text = ArgumentFiles.gnuResponseFile(arguments);
 * Files.writeString(file, text, StandardCharsets.UTF_8);
 * return List.of("@" + file);
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #gnuResponseFile(List)} targets clang, clang++, lld, wasm-ld, llvm-ar, gcc, and binutils tools using the
 * GNU tokenizer. LLVM tools on Windows must additionally receive {@code --rsp-quoting=posix}; GCC does not need that
 * option. Empty arguments are rejected because released LLVM GNU tokenizers drop them. Arguments beginning with
 * {@code @} are
 * rejected because both clang and GCC expand them as nested response files even when quoted.
 *
 * <h2>Java argument files</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=javaArgumentFile :
 * final List<String> arguments = List.of("-cp", "application classes", "example.Main");
 * final String text = ArgumentFiles.javaArgumentFile(arguments);
 * Files.writeString(file, text, StandardCharsets.UTF_8);
 * return List.of(javaExecutable, "@" + file);
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #javaArgumentFile(List)} targets the Java launcher, including {@code java}, {@code javaw}, and
 * {@code jdb}; it does not target {@code javac}. Quoting every token keeps {@code #} and {@code @} literal. Escaping
 * line terminators and a trailing backslash prevents the launcher from ending or silently dropping a token.
 *
 * <h2>Performance and thread safety</h2>
 * Each writer is linear in caller-held text and uses space bounded by its returned value. The utility is stateless
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WindowsCommandLine
 */
public final class ArgumentFiles {

    /**
     * Prevents construction of the static utility.
     */
    private ArgumentFiles() {
    }

    /**
     * Writes GNU-compatible response-file text.
     *
     * <p>Each argument becomes one double-quoted token. Backslashes and double quotes are escaped with a backslash; all
     * other characters, including quotes of the other kind, shell metacharacters, tabs, and line terminators, remain
     * literal. Empty and {@code @}-leading arguments cannot be represented without changing tool semantics.
     *
     * @param arguments non-empty, non-{@code @}-leading arguments without NUL or unpaired surrogates
     * @return response-file text with one trailing line feed per argument, or an empty string for no arguments
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument is empty, starts with {@code @}, contains NUL, or contains an
     * unpaired surrogate
     */
    @NotNull
    @Contract(pure = true)
    public static String gnuResponseFile(@NotNull final List<String> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = validateText(arguments.get(index), index);
            if (argument.isEmpty()) {
                throw new IllegalArgumentException(
                        "argument " + index + " is empty; LLVM response-file tokenizers drop empty arguments");
            }
            if (argument.charAt(0) == '@') {
                throw new IllegalArgumentException(
                        "argument " + index + " begins with '@'; the tool would expand it as a nested response file");
            }
            result.append('"');
            for (int offset = 0; offset < argument.length(); offset++) {
                final char character = argument.charAt(offset);
                if (character == '\\' || character == '"') {
                    result.append('\\');
                }
                result.append(character);
            }
            result.append('"').append('\n');
        }
        return result.toString();
    }

    /**
     * Writes Java-launcher argument-file text.
     *
     * <p>Each argument becomes one double-quoted token. Backslash, double quote, line feed, and carriage return become
     * {@code \\}, {@code \"}, {@code \n}, and {@code \r}; every other character remains literal. Empty arguments are
     * retained as {@code ""}.
     *
     * @param arguments arguments without NUL or unpaired surrogates
     * @return argument-file text with one trailing line feed per argument, or an empty string for no arguments
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument contains NUL or an unpaired surrogate
     */
    @NotNull
    @Contract(pure = true)
    public static String javaArgumentFile(@NotNull final List<String> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = validateText(arguments.get(index), index);
            result.append('"');
            for (int offset = 0; offset < argument.length(); offset++) {
                final char character = argument.charAt(offset);
                switch (character) {
                    case '\\' -> result.append("\\\\");
                    case '"' -> result.append("\\\"");
                    case '\n' -> result.append("\\n");
                    case '\r' -> result.append("\\r");
                    default -> result.append(character);
                }
            }
            result.append('"').append('\n');
        }
        return result.toString();
    }

    /**
     * Rejects text that cannot be written losslessly with a character encoding.
     *
     * @param argument candidate argument
     * @param index zero-based argument index
     * @return the validated argument
     * @throws NullPointerException if {@code argument} is {@code null}
     * @throws IllegalArgumentException if the argument contains NUL or an unpaired surrogate
     */
    @NotNull
    private static String validateText(@NotNull final String argument, final int index) {
        Objects.requireNonNull(argument, "arguments contains null");
        if (argument.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("argument " + index + " contains NUL");
        }
        if (hasUnpairedSurrogate(argument)) {
            throw new IllegalArgumentException("argument " + index + " contains an unpaired surrogate");
        }
        return argument;
    }

    /**
     * Reports whether text is not a well-formed sequence of UTF-16 code units.
     *
     * @param text text to examine
     * @return {@code true} when a high or low surrogate is unpaired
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
}

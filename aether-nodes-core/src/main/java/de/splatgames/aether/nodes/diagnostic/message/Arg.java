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

package de.splatgames.aether.nodes.diagnostic.message;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds one eagerly stringified, typed argument bound to a message placeholder.
 *
 * <p>The name uses one to 32 ASCII letters, digits and underscores and starts with a letter. The value is retained
 * verbatim; renderers are responsible for sanitizing untrusted text. Instances are immutable and thread-safe.
 *
 * @param name the placeholder name
 * @param value the eagerly captured value
 * @param kind the semantic presentation kind
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MessageTemplate#bind(Arg...)
 */
public record Arg(@NotNull String name, @NotNull String value, @NotNull ArgKind kind) {

    /**
     * Validates the placeholder name and non-null value components.
     *
     * @throws NullPointerException if any component is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Arg {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(kind, "kind");
        if (!isName(name)) {
            throw new IllegalArgumentException("invalid message argument name: " + name);
        }
    }

    /**
     * Captures an unquoted text argument.
     *
     * @param name the placeholder name
     * @param value the value stringified immediately
     * @return a new text argument
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg text(@NotNull final String name, @NotNull final CharSequence value) {
        return create(name, value, ArgKind.TEXT);
    }

    /**
     * Captures a code fragment rendered in backticks by plain output.
     *
     * @param name the placeholder name
     * @param value the value stringified immediately
     * @return a new code argument
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg code(@NotNull final String name, @NotNull final CharSequence value) {
        return create(name, value, ArgKind.CODE);
    }

    /**
     * Captures a declared symbol rendered in backticks by plain output.
     *
     * @param name the placeholder name
     * @param value the value stringified immediately
     * @return a new symbol argument
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg symbol(@NotNull final String name, @NotNull final CharSequence value) {
        return create(name, value, ArgKind.SYMBOL);
    }

    /**
     * Captures a type spelling rendered in backticks by plain output.
     *
     * @param name the placeholder name
     * @param value the value stringified immediately
     * @return a new type argument
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg type(@NotNull final String name, @NotNull final CharSequence value) {
        return create(name, value, ArgKind.TYPE);
    }

    /**
     * Captures a keyword rendered in backticks by plain output.
     *
     * @param name the placeholder name
     * @param value the value stringified immediately
     * @return a new keyword argument
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg keyword(@NotNull final String name, @NotNull final CharSequence value) {
        return create(name, value, ArgKind.KEYWORD);
    }

    /**
     * Captures a path rendered verbatim by plain output.
     *
     * @param name the placeholder name
     * @param value the value stringified immediately
     * @return a new path argument
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg path(@NotNull final String name, @NotNull final CharSequence value) {
        return create(name, value, ArgKind.PATH);
    }

    /**
     * Captures a locale-independent decimal integer.
     *
     * @param name the placeholder name
     * @param value the integer value
     * @return a new numeric argument using {@link Long#toString(long)}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg number(@NotNull final String name, final long value) {
        return new Arg(name, Long.toString(value), ArgKind.NUMBER);
    }

    /**
     * Captures a locale-independent floating-point value.
     *
     * <p>The JDK spelling is retained, including {@code 1.0E7}, {@code -0.0} and {@code NaN}.
     *
     * @param name the placeholder name
     * @param value the floating-point value
     * @return a new numeric argument using {@link Double#toString(double)}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Arg number(@NotNull final String name, final double value) {
        return new Arg(name, Double.toString(value), ArgKind.NUMBER);
    }

    /**
     * Captures a count followed by its singular or plural noun.
     *
     * <p>Only the value exactly equal to one uses {@code singular}; zero and negative values use {@code plural}.
     *
     * @param name the placeholder name
     * @param count the count to render
     * @param singular the noun used for exactly one
     * @param plural the noun used for every other count
     * @return a new text argument such as {@code 1 error} or {@code 0 errors}
     * @throws NullPointerException if {@code name}, {@code singular} or {@code plural} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the placeholder grammar
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static Arg count(@NotNull final String name, final long count, @NotNull final String singular,
                            @NotNull final String plural) {
        Objects.requireNonNull(singular, "singular");
        Objects.requireNonNull(plural, "plural");
        return new Arg(name, Long.toString(count) + " " + (count == 1 ? singular : plural), ArgKind.TEXT);
    }

    /**
     * Eagerly converts a character sequence before constructing an argument.
     *
     * @param name the placeholder name
     * @param value the value to snapshot
     * @param kind the presentation kind
     * @return a new argument containing {@code value.toString()}
     * @throws NullPointerException if {@code name}, {@code value} or {@code kind} is {@code null}
     */
    @NotNull
    private static Arg create(@NotNull final String name, @NotNull final CharSequence value,
                              @NotNull final ArgKind kind) {
        Objects.requireNonNull(value, "value");
        return new Arg(name, value.toString(), kind);
    }

    /**
     * Applies the bounded ASCII placeholder grammar without a regular expression.
     *
     * @param name the name to validate
     * @return {@code true} when the name is legal
     */
    @Contract(pure = true)
    private static boolean isName(@NotNull final String name) {
        if (name.isEmpty() || name.length() > 32 || !isLetter(name.charAt(0))) {
            return false;
        }
        for (int index = 1; index < name.length(); index++) {
            final char character = name.charAt(index);
            if (!isLetter(character) && (character < '0' || character > '9') && character != '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a UTF-16 unit is an ASCII letter.
     *
     * @param character the unit to test
     * @return {@code true} for either ASCII letter range
     */
    @Contract(pure = true)
    private static boolean isLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }
}

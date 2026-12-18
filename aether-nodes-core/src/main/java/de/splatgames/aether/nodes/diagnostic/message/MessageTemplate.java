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

import de.splatgames.aether.nodes.diagnostic.message.internal.TemplateParser;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Represents a validated English message pattern with named, typed placeholders.
 *
 * <p>A placeholder has the form {@code {name}} and may occur more than once. Double braces produce literal braces:
 * {@code {{}}} renders as {@code {}}. Apostrophes and number signs carry no special meaning. Patterns contain at most
 * 4,096 UTF-16 units and 16 distinct placeholder names; each name contains one to 32 ASCII letters, digits and
 * underscores and begins with a letter.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=messageTemplate :
 * private static final MessageTemplate EXPECTED = MessageTemplate.of("expected {expected}, found {found}");
 *
 * @NotNull
 * public static String messageTemplate() {
 *     final Message message = EXPECTED.bind(
 *             Arg.code("expected", "integer"),
 *             Arg.text("found", "80:tcp"));
 *     return message.toPlainString();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Binding</h2>
 * Binding requires exactly one argument for every distinct placeholder. Arguments may be supplied in any order and
 * are stored in first-placeholder order. Missing, duplicate and unused names are rejected.
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Parsing is linear in the bounded pattern length and is not cached; callers
 * normally retain templates in static final fields or diagnostic-code constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Message.Formatted
 * @see Arg
 */
public final class MessageTemplate {

    /**
     * Original validated pattern with brace escapes intact.
     */
    @NotNull
    private final String pattern;

    /**
     * Unescaped literal segments, one more than the placeholder occurrence count.
     */
    @NotNull
    private final String[] literals;

    /**
     * Name index for every placeholder occurrence.
     */
    @NotNull
    private final int[] placeholderIndex;

    /**
     * Distinct placeholder names in first-appearance order.
     */
    @NotNull
    private final String[] names;

    /**
     * Unmodifiable view copied once from {@link #names}.
     */
    @NotNull
    private final List<String> parameterNames;

    /**
     * Whether any unescaped literal contains LF or CR.
     */
    private final boolean hasLineBreak;

    /**
     * Creates a public value by copying an internal parser result.
     *
     * @param parsed the validated parse result
     */
    private MessageTemplate(@NotNull final TemplateParser.Parsed parsed) {
        this.pattern = parsed.pattern();
        this.literals = parsed.literals().clone();
        this.placeholderIndex = parsed.placeholderIndex().clone();
        this.names = parsed.names().clone();
        this.parameterNames = List.of(this.names);
        boolean lineBreak = false;
        for (final String literal : this.literals) {
            if (literal.indexOf('\n') >= 0 || literal.indexOf('\r') >= 0) {
                lineBreak = true;
                break;
            }
        }
        this.hasLineBreak = lineBreak;
    }

    /**
     * Parses a bounded message pattern.
     *
     * @param pattern the pattern with named placeholders and double-brace escapes
     * @return a new validated template
     * @throws NullPointerException if {@code pattern} is {@code null}
     * @throws IllegalArgumentException if the pattern violates the grammar, exceeds 4,096 UTF-16 units or declares
     *         more than 16 distinct names
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static MessageTemplate of(@NotNull final String pattern) {
        return new MessageTemplate(TemplateParser.parse(pattern));
    }

    /**
     * Returns the original pattern with brace escapes intact.
     *
     * @return the exact string passed to {@link #of(String)}
     */
    @NotNull
    @Contract(pure = true)
    public String pattern() {
        return this.pattern;
    }

    /**
     * Returns distinct placeholder names in first-appearance order.
     *
     * @return an unmodifiable list whose size is at most 16
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> parameterNames() {
        return this.parameterNames;
    }

    /**
     * Reports whether an unescaped literal segment contains LF or CR.
     *
     * @return {@code true} when the rendered template can span lines independently of argument values
     */
    @Contract(pure = true)
    public boolean hasLineBreak() {
        return this.hasLineBreak;
    }

    /**
     * Binds varargs arguments and canonicalizes them into placeholder order.
     *
     * @param args exactly one argument for every distinct placeholder
     * @return a new formatted message
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws IllegalArgumentException if an argument is missing, duplicated or unused
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Message bind(@NotNull final Arg... args) {
        Objects.requireNonNull(args, "args");
        return new Message.Formatted(this, Arrays.asList(args));
    }

    /**
     * Binds list arguments and canonicalizes them into placeholder order.
     *
     * @param args exactly one argument for every distinct placeholder
     * @return a new formatted message
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws IllegalArgumentException if an argument is missing, duplicated or unused
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Message bind(@NotNull final List<Arg> args) {
        return new Message.Formatted(this, args);
    }

    /**
     * Returns the number of placeholder occurrences, including repeats.
     *
     * @return the number of argument positions streamed during rendering
     */
    @Contract(pure = true)
    int occurrenceCount() {
        return this.placeholderIndex.length;
    }

    /**
     * Returns one unescaped literal segment to package peers.
     *
     * @param index the segment index from zero through {@link #occurrenceCount()}
     * @return the retained immutable string
     * @throws IndexOutOfBoundsException if {@code index} is outside the segment array
     */
    @NotNull
    @Contract(pure = true)
    String literal(final int index) {
        return this.literals[index];
    }

    /**
     * Returns the distinct-name index used by one placeholder occurrence.
     *
     * @param occurrence the occurrence index
     * @return an index into {@link #parameterNames()}
     * @throws IndexOutOfBoundsException if {@code occurrence} is outside the occurrence array
     */
    @Contract(pure = true)
    int placeholderIndex(final int occurrence) {
        return this.placeholderIndex[occurrence];
    }

    /**
     * Compares templates by their original validated pattern.
     *
     * @param other the candidate value
     * @return {@code true} when both values retain equal patterns
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final MessageTemplate template
                && this.pattern.equals(template.pattern));
    }

    /**
     * Returns the pattern hash used by structural message equality.
     *
     * @return {@link String#hashCode()} of {@link #pattern()}
     */
    @Override
    public int hashCode() {
        return this.pattern.hashCode();
    }

    /**
     * Returns the original validated pattern.
     *
     * @return the same string as {@link #pattern()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.pattern;
    }
}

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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one recognized directive line and the source spans selected by its engine.
 *
 * <p>A directive line is a transient callback view with identity equality. Its unit and spans remain valid after the
 * callback, but engines may retain callback-specific meaning only while invoking a handler or evaluator. The factories
 * eagerly slice the name and argument from {@link SourceUnit#text()}, which may materialize a deferred unit and costs
 * time linear in the selected text.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=directiveLine :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of(
 *         "main.cfg", "  %version  3.1 \nname = demo\n"));
 * final DirectiveLine line = DirectiveLine.of(
 *         unit, unit.span(0, 16), unit.span(3, 10));
 * return line.name() + " [" + line.argumentText() + "] " + line.argument();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Callback-scoped collaborators reached through a directive context may not
 * be.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Directive
 */
public final class DirectiveLine {

    /**
     * Stores the source unit containing every span.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Stores the complete directive range without its terminator.
     */
    @NotNull
    private final Span line;

    /**
     * Stores the non-empty recognized directive name range.
     */
    @NotNull
    private final Span nameSpan;

    /**
     * Stores the engine-selected argument range.
     */
    @NotNull
    private final Span argument;

    /**
     * Stores the eagerly sliced directive name.
     */
    @NotNull
    private final String name;

    /**
     * Stores the eagerly sliced argument text.
     */
    @NotNull
    private final String argumentText;

    /**
     * Stores validated spans and eagerly slices their text.
     *
     * @param unit the source unit containing the directive
     * @param line the complete directive range without its terminator
     * @param nameSpan the non-empty directive name range
     * @param argument the engine-selected argument range
     */
    private DirectiveLine(@NotNull final SourceUnit unit,
            @NotNull final Span line,
            @NotNull final Span nameSpan,
            @NotNull final Span argument) {
        this.unit = unit;
        this.line = line;
        this.nameSpan = nameSpan;
        this.argument = argument;
        final SourceText text = unit.text();
        this.name = text.slice(nameSpan.start(), nameSpan.end());
        this.argumentText = text.slice(argument.start(), argument.end());
    }

    /**
     * Creates a line whose argument is the trimmed remainder after the name.
     *
     * <p>Only U+0020 SPACE and U+0009 CHARACTER TABULATION are trimmed. An all-blank remainder produces an empty span
     * at {@code line.end()}; every other whitespace or control character remains part of the argument.
     *
     * @param unit the source unit containing the directive
     * @param line the complete directive range without its terminator
     * @param nameSpan the non-empty directive name range inside {@code line}
     * @return a new directive line with an argument derived from the line remainder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a span belongs to another unit, {@code line} exceeds the unit, the name is
     *         empty, or the name does not lie inside {@code line}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static DirectiveLine of(@NotNull final SourceUnit unit,
            @NotNull final Span line,
            @NotNull final Span nameSpan) {
        validateBase(unit, line, nameSpan);
        final SourceText text = unit.text();
        int start = nameSpan.end();
        while (start < line.end() && isTrimBlank(text.charAt(start))) {
            start++;
        }
        if (start == line.end()) {
            return new DirectiveLine(unit, line, nameSpan, unit.span(line.end(), line.end()));
        }
        int end = line.end();
        while (end > start && isTrimBlank(text.charAt(end - 1))) {
            end--;
        }
        return new DirectiveLine(unit, line, nameSpan, unit.span(start, end));
    }

    /**
     * Creates a line with an engine-selected argument span.
     *
     * <p>The argument may exclude trailing comments or other syntax that is part of the complete directive line. It
     * must begin at or after the name and end within the line.
     *
     * @param unit the source unit containing the directive
     * @param line the complete directive range without its terminator
     * @param nameSpan the non-empty directive name range inside {@code line}
     * @param argument the argument range selected by the engine
     * @return a new directive line retaining the supplied argument exactly
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a span belongs to another unit, {@code line} exceeds the unit, the name is
     *         empty or outside {@code line}, or the argument begins inside the name or ends after {@code line}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static DirectiveLine of(@NotNull final SourceUnit unit,
            @NotNull final Span line,
            @NotNull final Span nameSpan,
            @NotNull final Span argument) {
        validateBase(unit, line, nameSpan);
        Objects.requireNonNull(argument, "argument");
        requireUnit(unit, argument, "argument");
        if (argument.start() < nameSpan.end()) {
            throw new IllegalArgumentException(
                    "argument start " + argument.start() + " precedes name end " + nameSpan.end());
        }
        if (argument.end() > line.end()) {
            throw new IllegalArgumentException(
                    "argument end " + argument.end() + " exceeds line end " + line.end());
        }
        return new DirectiveLine(unit, line, nameSpan, argument);
    }

    /**
     * Returns the recognized directive name.
     *
     * @return the eagerly sliced text of {@link #nameSpan()}
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the non-empty range of the recognized name.
     *
     * @return a span inside {@link #line()} and {@link #unit()}
     */
    @NotNull
    @Contract(pure = true)
    public Span nameSpan() {
        return this.nameSpan;
    }

    /**
     * Returns the complete directive range without its line terminator.
     *
     * <p>The range starts at the first character of the directive's first line at column zero, including whitespace
     * before the introducer, and ends before the terminator of its last line. Factories cannot validate the column and
     * line structure; engines guarantee it. Inactive ranges end at this span's start.
     *
     * @return the complete engine-recognized directive range
     */
    @NotNull
    @Contract(pure = true)
    public Span line() {
        return this.line;
    }

    /**
     * Returns the argument range selected by the factory or engine.
     *
     * @return a possibly empty span after the name and within {@link #line()}
     */
    @NotNull
    @Contract(pure = true)
    public Span argument() {
        return this.argument;
    }

    /**
     * Returns the selected argument text.
     *
     * @return the eagerly sliced text of {@link #argument()}
     */
    @NotNull
    @Contract(pure = true)
    public String argumentText() {
        return this.argumentText;
    }

    /**
     * Returns the source unit containing the directive.
     *
     * @return the exact unit passed to the factory
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns a bounded structural summary without printing the argument text.
     *
     * @return the name truncated to at most 64 UTF-16 units, followed by line and argument spans
     */
    @NotNull
    @Override
    public String toString() {
        return "DirectiveLine[name=" + truncateName(this.name) + ", line=" + this.line
                + ", argument=" + this.argument + ']';
    }

    /**
     * Validates the spans shared by both construction paths.
     *
     * @param unit the required containing unit
     * @param line the complete directive line
     * @param nameSpan the recognized name
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the spans violate the source or containment contract
     */
    private static void validateBase(@NotNull final SourceUnit unit,
            @NotNull final Span line,
            @NotNull final Span nameSpan) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(nameSpan, "nameSpan");
        requireUnit(unit, line, "line");
        requireUnit(unit, nameSpan, "nameSpan");
        if (line.end() > unit.length()) {
            throw new IllegalArgumentException(
                    "line end " + line.end() + " exceeds unit length " + unit.length());
        }
        if (nameSpan.length() == 0) {
            throw new IllegalArgumentException("nameSpan must not be empty");
        }
        if (!line.contains(nameSpan)) {
            throw new IllegalArgumentException("nameSpan " + nameSpan + " is outside line " + line);
        }
    }

    /**
     * Requires a span to identify the supplied source unit.
     *
     * @param unit the expected source unit
     * @param span the candidate span
     * @param name the parameter name used in the failure
     * @throws IllegalArgumentException if the span identifies another unit
     */
    private static void requireUnit(@NotNull final SourceUnit unit,
            @NotNull final Span span,
            @NotNull final String name) {
        if (!unit.id().equals(span.unit())) {
            throw new IllegalArgumentException(name + " belongs to " + span.unit() + ", expected " + unit.id());
        }
    }

    /**
     * Reports whether a code unit is trimmed by the rest-of-line factory.
     *
     * @param value the source code unit
     * @return {@code true} only for space or tab
     */
    @Contract(pure = true)
    private static boolean isTrimBlank(final char value) {
        return value == ' ' || value == '\t';
    }

    /**
     * Cuts a name without splitting a surrogate pair and marks truncation.
     *
     * @param value the complete directive name
     * @return {@code value} when at most 64 UTF-16 units, otherwise a safe prefix plus {@code ...}
     */
    @NotNull
    @Contract(pure = true)
    private static String truncateName(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isLowSurrogate(value.charAt(end)) && Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}

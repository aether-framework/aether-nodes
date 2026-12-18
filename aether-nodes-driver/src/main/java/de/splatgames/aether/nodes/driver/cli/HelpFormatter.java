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

package de.splatgames.aether.nodes.driver.cli;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Formats deterministic javac-style grouped option help.
 *
 * <p>Wrapping measures Unicode code points while retaining the original text. Group and key order come only from the
 * immutable declaration, never from unordered-map iteration. A group's position comes from its first declared key even
 * when that key is not visible at the requested level.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HelpFormatter {

    /**
     * Zero-based column where descriptions and continuation text begin.
     */
    private static final int DESCRIPTION_COLUMN = 28;

    /**
     * Largest occupied column that keeps a description on the synopsis line.
     */
    private static final int INLINE_SYNOPSIS_LIMIT = 26;

    /**
     * Prevents construction of the stateless formatter.
     */
    private HelpFormatter() {
    }

    /**
     * Validates formatting arguments and appends complete help text.
     *
     * @param optionSet declaration in help order
     * @param out destination appendable
     * @param programName non-empty single-line program name
     * @param level inclusive visibility level
     * @param width line width from 40 through 400 code points
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the name or width violates its contract
     * @throws IOException if appending fails
     */
    static void format(@NotNull final OptionSet optionSet,
            @NotNull final Appendable out,
            @NotNull final String programName,
            @NotNull final HelpVisibility level,
            final int width) throws IOException {
        Objects.requireNonNull(optionSet, "optionSet");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(programName, "programName");
        Objects.requireNonNull(level, "level");
        if (programName.isEmpty() || programName.indexOf('\r') >= 0 || programName.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("program name must be non-empty and single-line");
        }
        if (width < 40 || width > 400) {
            throw new IllegalArgumentException("help width must be in 40..400: " + width);
        }

        final Map<String, List<OptionKey<?>>> groups = new LinkedHashMap<>();
        for (final OptionKey<?> key : optionSet.insertionKeys()) {
            final List<OptionKey<?>> group = groups.computeIfAbsent(key.group(), ignored -> new ArrayList<>());
            if (visible(key.visibility(), level)) {
                group.add(key);
            }
        }
        out.append("Usage: ").append(programName).append(" [options] [inputs...]\n\n");
        boolean firstGroup = true;
        for (final Map.Entry<String, List<OptionKey<?>>> group : groups.entrySet()) {
            if (group.getValue().isEmpty()) {
                continue;
            }
            if (!firstGroup) {
                out.append('\n');
            }
            firstGroup = false;
            out.append(group.getKey()).append(":\n");
            for (final OptionKey<?> key : group.getValue()) {
                appendOption(out, key, width);
            }
        }
    }

    /**
     * Tests whether a declaration is included by the requested level.
     *
     * @param optionLevel declaration visibility
     * @param requested requested visibility
     * @return whether the declaration is shown
     */
    private static boolean visible(@NotNull final HelpVisibility optionLevel,
            @NotNull final HelpVisibility requested) {
        return switch (requested) {
            case STANDARD -> optionLevel == HelpVisibility.STANDARD;
            case ADVANCED -> optionLevel != HelpVisibility.HIDDEN;
            case HIDDEN -> true;
        };
    }

    /**
     * Appends one synopsis and its wrapped description.
     *
     * @param out destination appendable
     * @param key visible declaration
     * @param width maximum line width in code points
     * @throws IOException if appending fails
     */
    private static void appendOption(@NotNull final Appendable out,
            @NotNull final OptionKey<?> key,
            final int width) throws IOException {
        final String synopsis = synopsis(key);
        final String description = description(key);
        out.append("  ").append(synopsis);
        if (description.isEmpty()) {
            out.append('\n');
            return;
        }
        final int occupied = 2 + codePointLength(synopsis);
        final int firstSpace = description.indexOf(' ');
        final String firstWord = firstSpace < 0 ? description : description.substring(0, firstSpace);
        if (occupied <= INLINE_SYNOPSIS_LIMIT
                && DESCRIPTION_COLUMN + codePointLength(firstWord) <= width) {
            appendSpaces(out, DESCRIPTION_COLUMN - occupied);
            appendWrapped(out, description, width, true);
        } else {
            out.append('\n');
            appendSpaces(out, DESCRIPTION_COLUMN);
            appendWrapped(out, description, width, false);
        }
        out.append('\n');
    }

    /**
     * Builds the short-first, canonical-long, alternate-long synopsis.
     *
     * @param key option declaration
     * @return synopsis without leading indentation
     */
    @NotNull
    private static String synopsis(@NotNull final OptionKey<?> key) {
        final List<String> spellings = new ArrayList<>();
        for (final String alias : key.aliases()) {
            if (!alias.startsWith("--")) {
                spellings.add(alias);
            }
        }
        spellings.add(key.longName());
        for (final String alias : key.aliases()) {
            if (alias.startsWith("--")) {
                spellings.add(alias);
            }
        }
        final String joined = String.join(", ", spellings);
        return key.isFlag() ? joined : joined + " <" + key.metavar() + '>';
    }

    /**
     * Combines configured help with the command-line spelling of a non-flag default when present.
     *
     * @param key option declaration
     * @return complete description, possibly empty
     */
    @NotNull
    private static String description(@NotNull final OptionKey<?> key) {
        final Object defaultValue = key.defaultValue();
        if (key.isFlag() || defaultValue == null) {
            return key.help();
        }
        final String suffix = "(default: " + key.helpDefaultValue(defaultValue) + ')';
        return key.help().isEmpty() ? suffix : key.help() + ' ' + suffix;
    }

    /**
     * Appends words with one separating space and fixed continuation indentation.
     *
     * @param out destination appendable
     * @param text description split only on ordinary spaces
     * @param width maximum preferred width
     * @param synopsisOnLine whether the first line already contains a synopsis
     * @throws IOException if appending fails
     */
    private static void appendWrapped(@NotNull final Appendable out,
            @NotNull final String text,
            final int width,
            final boolean synopsisOnLine) throws IOException {
        final String[] words = text.split(" ", -1);
        int column = DESCRIPTION_COLUMN;
        boolean hasWord = false;
        boolean hasSynopsis = synopsisOnLine;
        for (final String word : words) {
            final int length = codePointLength(word);
            final int separator = hasWord ? 1 : 0;
            if (column + separator + length > width && (hasWord || hasSynopsis)) {
                out.append('\n');
                appendSpaces(out, DESCRIPTION_COLUMN);
                column = DESCRIPTION_COLUMN;
                hasWord = false;
                hasSynopsis = false;
            }
            if (hasWord) {
                out.append(' ');
                column++;
            }
            out.append(word);
            column += length;
            hasWord = true;
        }
    }

    /**
     * Counts Unicode code points instead of UTF-16 code units.
     *
     * @param text text to measure
     * @return code-point length
     */
    private static int codePointLength(@NotNull final String text) {
        return text.codePointCount(0, text.length());
    }

    /**
     * Appends a fixed number of ordinary spaces.
     *
     * @param out destination appendable
     * @param count non-negative space count
     * @throws IOException if appending fails
     */
    private static void appendSpaces(@NotNull final Appendable out, final int count) throws IOException {
        for (int index = 0; index < count; index++) {
            out.append(' ');
        }
    }
}

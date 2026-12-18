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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;

/**
 * Parses one bounded substitution candidate without reading beyond its current line.
 *
 * <p>The parser is iterative. Argument bounds are accumulated in a primitive array and exposed through indexed methods,
 * avoiding one object per argument. Malformed user text returns {@link Literal} or {@link Unterminated}; exceptions are
 * reserved for a caller that supplies an invalid range or a position that does not start with the configured opener.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SubstitutionParser {

    /**
     * Prevents construction of the stateless parser.
     */
    private SubstitutionParser() {
    }

    /**
     * Parses one occurrence of the configured opening delimiter inside a bounded line range.
     *
     * @param text the complete scanned text
     * @param occurrence the opening delimiter's start
     * @param limit the exclusive current-line or frame limit
     * @param syntax the enabled substitution syntax
     * @return a literal, unterminated, or complete invocation result
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if substitution is disabled or {@code occurrence} does not start the opener
     * @throws IndexOutOfBoundsException if {@code occurrence..limit} is outside {@code text}
     */
    @NotNull
    public static Result parse(@NotNull final String text,
            @Range(from = 0, to = Integer.MAX_VALUE) final int occurrence,
            @Range(from = 0, to = Integer.MAX_VALUE) final int limit,
            @NotNull final SubstitutionSyntax syntax) {
        return parse(text, occurrence, limit, syntax, Integer.MAX_VALUE, Integer.MAX_VALUE, null, null);
    }

    /**
     * Parses one bounded candidate with optional known final delimiter positions.
     *
     * <p>When the caller has already scanned the candidate's line and knows that no closing delimiter starts after the
     * parsed name or no argument-list closer follows its opener, the parser returns {@link Unterminated} without
     * walking an uncloseable argument suffix. A line-local cache also records nested openers that have no matching
     * closing delimiter, so later candidates can reject them without revisiting the same suffix. The ordinary public
     * entry point passes unbounded delimiter positions and no cache, preserving its complete standalone parse contract.
     *
     * @param text the complete scanned text
     * @param occurrence the opening delimiter's start
     * @param limit the exclusive current-line or frame limit
     * @param syntax the enabled substitution syntax
     * @param lastCloseStart the final closing-delimiter start in the current line, or a smaller offset when absent
     * @param lastArgumentClose the final argument-list closing character, or a smaller offset when absent
     * @param unclosedOpeners optional current-line cache for nested openers without a matching close
     * @param scanObserver optional recipient of each scanned UTF-16 count
     * @return a literal, unterminated, or complete invocation result
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if substitution is disabled or {@code occurrence} does not start the opener
     * @throws IndexOutOfBoundsException if {@code occurrence..limit} is outside {@code text}
     */
    @NotNull
    static Result parse(@NotNull final String text,
            @Range(from = 0, to = Integer.MAX_VALUE) final int occurrence,
            @Range(from = 0, to = Integer.MAX_VALUE) final int limit,
            @NotNull final SubstitutionSyntax syntax,
            final int lastCloseStart,
            final int lastArgumentClose,
            @Nullable final Set<Integer> unclosedOpeners,
            @Nullable final ScanObserver scanObserver) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(syntax, "syntax");
        Objects.checkFromToIndex(occurrence, limit, text.length());
        if (syntax.isNone()) {
            throw new IllegalArgumentException("cannot parse with disabled substitution syntax");
        }
        final String open = syntax.open();
        if (!matches(text, occurrence, limit, open)) {
            throw new IllegalArgumentException("occurrence does not start the configured opening delimiter");
        }

        final int afterOpen = occurrence + open.length();
        if (afterOpen >= limit || !TextNames.isMacroNameStart(text.charAt(afterOpen))) {
            return new Literal(afterOpen);
        }
        int nameEnd = afterOpen + 1;
        while (nameEnd < limit && TextNames.isMacroNamePart(text.charAt(nameEnd))) {
            scanned(scanObserver);
            nameEnd++;
        }
        if (lastCloseStart < nameEnd) {
            return new Unterminated(afterOpen, nameEnd, nameEnd);
        }
        if (matches(text, nameEnd, limit, syntax.close())) {
            return new Invocation(afterOpen, nameEnd, new int[0], false, nameEnd + syntax.close().length());
        }
        if (nameEnd >= limit || text.charAt(nameEnd) != syntax.argumentOpen()) {
            return new Unterminated(afterOpen, nameEnd, nameEnd);
        }
        if (lastArgumentClose <= nameEnd || unclosedOpeners != null && unclosedOpeners.contains(occurrence)) {
            return new Unterminated(afterOpen, nameEnd, nameEnd);
        }

        int[] bounds = new int[8];
        int boundCount = 0;
        int argumentStart = nameEnd + 1;
        int position = argumentStart;
        int parentheses = 0;
        int invocations = 0;
        char quote = 0;
        final boolean trackInvocations = !syntax.open().equals(syntax.close());
        ArrayList<Integer> unmatchedOpeners = null;
        while (position < limit) {
            scanned(scanObserver);
            final char current = text.charAt(position);
            if (quote != 0) {
                if (current == quote) {
                    quote = 0;
                }
                position++;
                continue;
            }
            if (syntax.quotes().indexOf(current) >= 0) {
                quote = current;
                position++;
                continue;
            }
            final String escape = syntax.escape();
            if (escape != null && matches(text, position, limit, escape)) {
                position += escape.length();
                continue;
            }
            if (trackInvocations && matches(text, position, limit, syntax.open())) {
                invocations++;
                if (unclosedOpeners != null) {
                    if (unmatchedOpeners == null) {
                        unmatchedOpeners = new ArrayList<>();
                    }
                    unmatchedOpeners.add(position);
                }
                position += syntax.open().length();
                continue;
            }
            if (trackInvocations && invocations > 0 && matches(text, position, limit, syntax.close())) {
                invocations--;
                if (unmatchedOpeners != null) {
                    unmatchedOpeners.remove(unmatchedOpeners.size() - 1);
                }
                position += syntax.close().length();
                continue;
            }
            if (current == syntax.argumentOpen()) {
                parentheses++;
                position++;
                continue;
            }
            if (current == syntax.argumentClose()) {
                if (parentheses > 0) {
                    parentheses--;
                    position++;
                    continue;
                }
                if (invocations == 0) {
                    bounds = appendBounds(bounds, boundCount, text, argumentStart, position);
                    boundCount += 2;
                    final int afterArguments = position + 1;
                    if (!matches(text, afterArguments, limit, syntax.close())) {
                        return new Unterminated(afterOpen, nameEnd, nameEnd);
                    }
                    return new Invocation(afterOpen, nameEnd, Arrays.copyOf(bounds, boundCount), true,
                            afterArguments + syntax.close().length());
                }
            }
            if (current == syntax.argumentSeparator() && parentheses == 0 && invocations == 0) {
                bounds = appendBounds(bounds, boundCount, text, argumentStart, position);
                boundCount += 2;
                argumentStart = position + 1;
            }
            position++;
        }
        if (unmatchedOpeners != null) {
            Objects.requireNonNull(unclosedOpeners, "unclosedOpeners").addAll(unmatchedOpeners);
        }
        return new Unterminated(afterOpen, nameEnd, nameEnd);
    }

    /**
     * Appends one horizontally trimmed argument range, growing the primitive array geometrically.
     *
     * @param bounds the current bounds array
     * @param used the number of occupied entries
     * @param text the scanned text
     * @param start the untrimmed argument start
     * @param end the untrimmed argument end
     * @return the original or grown array containing the appended pair
     */
    @NotNull
    private static int[] appendBounds(@NotNull final int[] bounds,
            final int used,
            @NotNull final String text,
            final int start,
            final int end) {
        final int[] result = used + 2 <= bounds.length ? bounds : Arrays.copyOf(bounds, bounds.length * 2);
        final int trimmedStart = TextNames.trimStart(text, start, end);
        result[used] = trimmedStart;
        result[used + 1] = TextNames.trimEnd(text, trimmedStart, end);
        return result;
    }

    /**
     * Reports whether a complete delimiter matches inside a bounded range.
     *
     * @param text the scanned text
     * @param offset the proposed match start
     * @param limit the exclusive range limit
     * @param value the delimiter to match
     * @return {@code true} when the delimiter lies completely before {@code limit}
     */
    @Contract(pure = true)
    private static boolean matches(@NotNull final String text,
            final int offset,
            final int limit,
            @NotNull final String value) {
        return offset >= 0 && offset <= limit - value.length() && text.regionMatches(offset, value, 0, value.length());
    }

    /**
     * Reports one scanned UTF-16 code unit to an optional caller-owned meter.
     *
     * @param scanObserver optional recipient of the scanned unit
     */
    private static void scanned(@Nullable final ScanObserver scanObserver) {
        if (scanObserver != null) {
            scanObserver.scanned(1);
        }
    }

    /**
     * Receives scan work from the bounded parser loop.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ScanObserver {

        /**
         * Receives one scanned UTF-16 code-unit count.
         *
         * @param count scanned UTF-16 code units
         */
        void scanned(final int count);
    }

    /**
     * Represents one bounded parse outcome.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Result permits Literal, Unterminated, Invocation {

        /**
         * Returns the offset where the scanner resumes.
         *
         * @return an offset after the opening delimiter and no later than the parse limit
         */
        @Range(from = 0, to = Integer.MAX_VALUE)
        int end();
    }

    /**
     * Marks an opener not followed by a macro-name start as ordinary text.
     *
     * @param end the offset immediately after the opening delimiter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Literal(@Range(from = 0, to = Integer.MAX_VALUE) int end) implements Result {
    }

    /**
     * Marks a parsed name that is not followed by one complete closing form.
     *
     * @param nameStart the inclusive macro-name start
     * @param nameEnd the exclusive macro-name end
     * @param end the scanner resume offset, equal to {@code nameEnd}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Unterminated(@Range(from = 0, to = Integer.MAX_VALUE) int nameStart,
            @Range(from = 0, to = Integer.MAX_VALUE) int nameEnd,
            @Range(from = 0, to = Integer.MAX_VALUE) int end) implements Result {
    }

    /**
     * Describes one complete invocation with compact trimmed argument bounds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Invocation implements Result {

        /**
         * Stores the inclusive macro-name start.
         */
        private final int nameStart;

        /**
         * Stores the exclusive macro-name end.
         */
        private final int nameEnd;

        /**
         * Stores alternating trimmed argument starts and ends.
         */
        @NotNull
        private final int[] arguments;

        /**
         * Records whether explicit argument punctuation occurred.
         */
        private final boolean argumentList;

        /**
         * Stores the offset after the closing delimiter.
         */
        private final int end;

        /**
         * Stores one completed parse result.
         *
         * @param nameStart the inclusive macro-name start
         * @param nameEnd the exclusive macro-name end
         * @param arguments alternating trimmed argument bounds
         * @param argumentList whether explicit argument punctuation occurred
         * @param end the offset after the closing delimiter
         */
        private Invocation(final int nameStart,
                final int nameEnd,
                @NotNull final int[] arguments,
                final boolean argumentList,
                final int end) {
            this.nameStart = nameStart;
            this.nameEnd = nameEnd;
            this.arguments = arguments;
            this.argumentList = argumentList;
            this.end = end;
        }

        /**
         * Returns the inclusive macro-name start.
         *
         * @return the name start offset
         */
        @Contract(pure = true)
        public int nameStart() {
            return this.nameStart;
        }

        /**
         * Returns the exclusive macro-name end.
         *
         * @return the name end offset
         */
        @Contract(pure = true)
        public int nameEnd() {
            return this.nameEnd;
        }

        /**
         * Reports whether explicit argument punctuation occurred.
         *
         * @return {@code true} for an invocation with an argument list
         */
        @Contract(pure = true)
        public boolean hasArgumentList() {
            return this.argumentList;
        }

        /**
         * Returns the parsed argument count.
         *
         * @return zero without an argument list, otherwise separators plus one
         */
        @Contract(pure = true)
        public int argumentCount() {
            return this.arguments.length / 2;
        }

        /**
         * Returns one trimmed argument's inclusive start.
         *
         * @param index the zero-based argument index
         * @return the argument start offset
         * @throws IndexOutOfBoundsException if {@code index} is outside the argument list
         */
        public int argumentStart(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
            Objects.checkIndex(index, this.argumentCount());
            return this.arguments[index * 2];
        }

        /**
         * Returns one trimmed argument's exclusive end.
         *
         * @param index the zero-based argument index
         * @return the argument end offset
         * @throws IndexOutOfBoundsException if {@code index} is outside the argument list
         */
        public int argumentEnd(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
            Objects.checkIndex(index, this.argumentCount());
            return this.arguments[index * 2 + 1];
        }

        /**
         * Returns the scanner resume offset after the closing delimiter.
         *
         * @return the invocation end
         */
        @Override
        @Contract(pure = true)
        public int end() {
            return this.end;
        }

        /**
         * Returns a bounded structural summary without argument text.
         *
         * @return name bounds, argument count, list flag, and end
         */
        @NotNull
        @Override
        public String toString() {
            return "Invocation[name=" + this.nameStart + ".." + this.nameEnd + ", arguments="
                    + this.argumentCount() + ", list=" + this.argumentList + ", end=" + this.end + ']';
        }
    }
}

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

package de.splatgames.aether.nodes.driver.input;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Expands bounded brace alternatives and parses glob segments without regular expressions.
 *
 * <p>Brace parsing recurses only to the enforced depth limit of eight. Expansion stops before materialising a 1,025th
 * alternative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GlobCompiler {

    /**
     * Prevents construction of the stateless compiler.
     */
    private GlobCompiler() {
    }

    /**
     * Compiles a prevalidated non-null pattern into immutable alternatives.
     *
     * @param pattern source pattern
     * @return alternatives or a stable rejection reason
     */
    @NotNull
    static Compilation compile(@NotNull final String pattern) {
        if (pattern.isEmpty()) {
            return Compilation.failure("the pattern is empty");
        }
        if (pattern.length() > Glob.MAX_PATTERN_LENGTH) {
            return Compilation.failure("the pattern is longer than 4096 characters");
        }
        if (pattern.indexOf('\0') >= 0) {
            return Compilation.failure("the pattern contains NUL");
        }
        for (int index = 0; index < pattern.length(); index++) {
            final char character = pattern.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= pattern.length() || !Character.isLowSurrogate(pattern.charAt(index + 1))) {
                    return Compilation.failure("the pattern contains an unpaired surrogate");
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                return Compilation.failure("the pattern contains an unpaired surrogate");
            }
        }
        try {
            final ExpansionParser parser = new ExpansionParser(pattern);
            final List<String> expanded = parser.expand();
            final List<List<Segment>> alternatives = new ArrayList<>(expanded.size());
            for (final String alternative : expanded) {
                alternatives.add(compileAlternative(alternative));
            }
            return Compilation.success(alternatives);
        } catch (final CompilationFailure failure) {
            return Compilation.failure(failure.getMessage());
        }
    }

    /**
     * Splits and parses one expanded alternative.
     *
     * @param alternative expanded text retaining escapes
     * @return immutable parsed segments
     * @throws CompilationFailure if the alternative violates segment grammar
     */
    @NotNull
    private static List<Segment> compileAlternative(@NotNull final String alternative) {
        if (alternative.startsWith("/")) {
            throw failure("alternative " + alternative + " is absolute");
        }
        rejectSlashInClass(alternative);
        final List<Segment> segments = new ArrayList<>();
        int start = 0;
        for (int index = 0; index <= alternative.length(); index++) {
            if (index == alternative.length() || alternative.charAt(index) == '/') {
                if (start == index) {
                    throw failure("alternative " + alternative + " has an empty segment");
                }
                final String text = alternative.substring(start, index);
                if (text.equals(".") || text.equals("..")) {
                    throw failure("alternative " + alternative + " has a . or .. segment");
                }
                segments.add(compileSegment(text));
                start = index + 1;
            }
        }
        return List.copyOf(segments);
    }

    /**
     * Rejects a slash lexically inside a character class before path segmentation consumes it.
     *
     * <p>The first closing bracket is a literal class member, including after a negation marker. Escapes consume one
     * complete code point but cannot make a slash legal inside a class.
     *
     * @param alternative expanded alternative retaining escapes
     * @throws CompilationFailure if a character class contains a slash
     */
    private static void rejectSlashInClass(@NotNull final String alternative) {
        boolean inClass = false;
        boolean firstMember = false;
        boolean mayNegate = false;
        int index = 0;
        while (index < alternative.length()) {
            final int codePoint = alternative.codePointAt(index);
            final int width = Character.charCount(codePoint);
            if (codePoint == '\\') {
                index += width;
                if (index < alternative.length()) {
                    final int escaped = alternative.codePointAt(index);
                    if (inClass && escaped == '/') {
                        throw failure("a character class cannot contain a slash");
                    }
                    if (inClass) {
                        firstMember = false;
                        mayNegate = false;
                    }
                    index += Character.charCount(escaped);
                }
                continue;
            }
            if (!inClass) {
                if (codePoint == '[') {
                    inClass = true;
                    firstMember = true;
                    mayNegate = true;
                }
            } else if (firstMember && mayNegate && (codePoint == '!' || codePoint == '^')) {
                mayNegate = false;
            } else if (codePoint == ']' && !firstMember) {
                inClass = false;
            } else {
                if (codePoint == '/') {
                    throw failure("a character class cannot contain a slash");
                }
                firstMember = false;
                mayNegate = false;
            }
            index += width;
        }
    }

    /**
     * Parses wildcard elements of one non-empty segment.
     *
     * @param text segment text retaining escapes
     * @return immutable segment representation
     * @throws CompilationFailure if a character class is malformed
     */
    @NotNull
    private static Segment compileSegment(@NotNull final String text) {
        if (text.equals("**")) {
            return new Segment(List.of(), true);
        }
        final List<GlobElement> elements = new ArrayList<>();
        int index = 0;
        while (index < text.length()) {
            final int codePoint = text.codePointAt(index);
            final int width = Character.charCount(codePoint);
            if (codePoint == '\\') {
                final int literal = text.codePointAt(index + width);
                elements.add(new Literal(literal));
                index += width + Character.charCount(literal);
            } else if (codePoint == '*') {
                elements.add(AnyRun.INSTANCE);
                index += width;
                while (index < text.length() && text.codePointAt(index) == '*') {
                    index++;
                }
            } else if (codePoint == '?') {
                elements.add(AnyOne.INSTANCE);
                index += width;
            } else if (codePoint == '[') {
                final ParsedClass parsed = parseClass(text, index + width);
                elements.add(parsed.element());
                index = parsed.nextIndex();
            } else {
                elements.add(new Literal(codePoint));
                index += width;
            }
        }
        return new Segment(elements, false);
    }

    /**
     * Parses one character class after its opening bracket.
     *
     * @param text containing segment
     * @param start first offset after the opening bracket
     * @return class element and first offset after its closing bracket
     * @throws CompilationFailure if the class is unclosed, contains a slash, or has a reversed range
     */
    @NotNull
    private static ParsedClass parseClass(@NotNull final String text, final int start) {
        int index = start;
        boolean negated = false;
        if (index < text.length() && (text.charAt(index) == '!' || text.charAt(index) == '^')) {
            negated = true;
            index++;
        }
        final List<ClassToken> tokens = new ArrayList<>();
        boolean firstMember = true;
        boolean closed = false;
        while (index < text.length()) {
            int codePoint = text.codePointAt(index);
            int width = Character.charCount(codePoint);
            boolean escaped = false;
            if (codePoint == '\\') {
                index += width;
                if (index >= text.length()) {
                    break;
                }
                codePoint = text.codePointAt(index);
                width = Character.charCount(codePoint);
                escaped = true;
            } else if (codePoint == ']' && !firstMember) {
                index += width;
                closed = true;
                break;
            }
            if (codePoint == '/') {
                throw failure("a character class cannot contain a slash");
            }
            tokens.add(new ClassToken(codePoint, escaped));
            firstMember = false;
            index += width;
        }
        if (!closed) {
            throw failure("a character class is not closed");
        }
        final List<Integer> ranges = new ArrayList<>();
        for (int tokenIndex = 0; tokenIndex < tokens.size();) {
            if (tokenIndex + 2 < tokens.size()
                    && tokens.get(tokenIndex + 1).codePoint() == '-'
                    && !tokens.get(tokenIndex + 1).escaped()) {
                final int rangeStart = tokens.get(tokenIndex).codePoint();
                final int rangeEnd = tokens.get(tokenIndex + 2).codePoint();
                if (rangeStart > rangeEnd) {
                    throw failure("the range " + new String(Character.toChars(rangeStart)) + '-'
                            + new String(Character.toChars(rangeEnd)) + " is reversed");
                }
                ranges.add(rangeStart);
                ranges.add(rangeEnd);
                tokenIndex += 3;
            } else {
                final int member = tokens.get(tokenIndex).codePoint();
                ranges.add(member);
                ranges.add(member);
                tokenIndex++;
            }
        }
        final int[] packed = new int[ranges.size()];
        for (int rangeIndex = 0; rangeIndex < ranges.size(); rangeIndex++) {
            packed[rangeIndex] = ranges.get(rangeIndex);
        }
        return new ParsedClass(new CharClass(packed, negated), index);
    }

    /**
     * Creates an internal control-flow failure with no externally visible stack semantics.
     *
     * @param reason stable diagnostic reason
     * @return newly allocated failure
     */
    @NotNull
    private static CompilationFailure failure(@NotNull final String reason) {
        return new CompilationFailure(reason);
    }

    /**
     * Carries either compiled alternatives or a rejection reason.
     *
     * @param alternatives compiled alternatives, or {@code null}
     * @param reason rejection reason, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Compilation(@Nullable List<List<Segment>> alternatives,
            @Nullable String reason) {

        /**
         * Creates a successful compilation result.
         *
         * @param alternatives compiled alternatives
         * @return immutable success result
         */
        @NotNull
        static Compilation success(@NotNull final List<List<Segment>> alternatives) {
            final List<List<Segment>> copied = alternatives.stream().map(List::copyOf).toList();
            return new Compilation(copied, null);
        }

        /**
         * Creates a failed compilation result.
         *
         * @param reason stable reason text
         * @return failure result
         */
        @NotNull
        static Compilation failure(@NotNull final String reason) {
            return new Compilation(null, reason);
        }
    }

    /**
     * Marks one parsed element of an ordinary path segment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface GlobElement permits Literal, AnyOne, AnyRun, CharClass {
    }

    /**
     * Matches one exact Unicode code point.
     *
     * @param codePoint literal code point
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Literal(int codePoint) implements GlobElement {
    }

    /**
     * Matches one arbitrary Unicode code point.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum AnyOne implements GlobElement {
        /**
         * Shared marker instance.
         */
        INSTANCE
    }

    /**
     * Matches any run of Unicode code points within one segment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum AnyRun implements GlobElement {
        /**
         * Shared marker instance.
         */
        INSTANCE
    }

    /**
     * Matches one code point against packed inclusive ranges.
     *
     * @param ranges alternating inclusive starts and ends
     * @param negated whether membership is inverted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ArrayRecordComponent")
    record CharClass(int @NotNull [] ranges, boolean negated) implements GlobElement {

        /**
         * Copies packed ranges so compiled patterns remain immutable.
         *
         * @throws NullPointerException if {@code ranges} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CharClass {
            ranges = ranges.clone();
        }

        /**
         * Returns an independent packed-range copy.
         *
         * @return copied alternating inclusive starts and ends
         */
        @Override
        public int @NotNull [] ranges() {
            return this.ranges.clone();
        }

        /**
         * Reports whether one code point belongs to an inclusive range.
         *
         * @param codePoint candidate code point
         * @return {@code true} when a packed range contains the candidate
         */
        boolean contains(final int codePoint) {
            for (int index = 0; index < this.ranges.length; index += 2) {
                if (codePoint >= this.ranges[index] && codePoint <= this.ranges[index + 1]) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Compares range contents and negation rather than array identity.
         *
         * @param other candidate value
         * @return whether both class definitions are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof CharClass that
                    && this.negated == that.negated
                    && Arrays.equals(this.ranges, that.ranges));
        }

        /**
         * Hashes range contents and negation consistently with equality.
         *
         * @return deterministic value hash
         */
        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(this.ranges) + Boolean.hashCode(this.negated);
        }
    }

    /**
     * Represents one ordinary pattern segment or a whole-segment double star.
     *
     * @param elements ordinary segment elements
     * @param wholeSegments whether the segment is exactly an unescaped double star
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Segment(@NotNull List<GlobElement> elements, boolean wholeSegments) {

        /**
         * Copies ordinary elements into immutable storage.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Segment {
            elements = List.copyOf(elements);
        }
    }

    /**
     * Carries the parsed character class and continuation offset.
     *
     * @param element class element
     * @param nextIndex first offset after the closing bracket
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedClass(@NotNull CharClass element, int nextIndex) {
    }

    /**
     * Retains whether a class member was escaped for range-operator recognition.
     *
     * @param codePoint class member
     * @param escaped whether it followed a backslash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ClassToken(int codePoint, boolean escaped) {
    }

    /**
     * Parses braces and escapes while preserving escape spellings for segment parsing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExpansionParser {

        /**
         * Pattern being expanded.
         */
        @NotNull
        private final String pattern;

        /**
         * Current UTF-16 offset.
         */
        private int index;

        /**
         * Starts an expansion parser at offset zero.
         *
         * @param pattern validated pattern text
         */
        private ExpansionParser(@NotNull final String pattern) {
            this.pattern = pattern;
        }

        /**
         * Expands the complete top-level sequence.
         *
         * @return alternatives in written cartesian-product order
         * @throws CompilationFailure if brace or escape grammar is invalid
         */
        @NotNull
        private List<String> expand() {
            final List<Expansion> expanded = this.sequence(0, false);
            if (this.index != this.pattern.length()) {
                throw failure("a closing brace has no opening brace");
            }
            final List<String> result = new ArrayList<>(expanded.size());
            for (final Expansion expansion : expanded) {
                result.add(materialize(expansion));
            }
            return List.copyOf(result);
        }

        /**
         * Parses one sequence until a current-level comma or closing brace.
         *
         * @param depth current brace nesting depth
         * @param inBrace whether comma and closing brace terminate the sequence
         * @return expanded sequence fragments
         * @throws CompilationFailure if escape or brace grammar is invalid
         */
        @NotNull
        private List<Expansion> sequence(final int depth, final boolean inBrace) {
            List<Expansion> result = List.of(new TextExpansion(""));
            while (this.index < this.pattern.length()) {
                final int codePoint = this.pattern.codePointAt(this.index);
                final int width = Character.charCount(codePoint);
                if (inBrace && (codePoint == ',' || codePoint == '}')) {
                    break;
                }
                if (!inBrace && codePoint == '}') {
                    throw failure("a closing brace has no opening brace");
                }
                if (codePoint == '\\') {
                    final int escapedOffset = this.index + width;
                    if (escapedOffset >= this.pattern.length()) {
                        throw failure("the pattern ends with a backslash");
                    }
                    final int escaped = this.pattern.codePointAt(escapedOffset);
                    if (escaped == '/') {
                        throw failure("a slash cannot be escaped");
                    }
                    final String spelling = this.pattern.substring(
                            this.index,
                            escapedOffset + Character.charCount(escaped));
                    result = append(result, spelling);
                    this.index = escapedOffset + Character.charCount(escaped);
                } else if (codePoint == '{') {
                    this.index += width;
                    final List<Expansion> choices = this.brace(depth + 1);
                    result = product(result, choices);
                } else {
                    final int literalStart = this.index;
                    this.advanceLiteral(inBrace);
                    result = append(result, this.pattern.substring(literalStart, this.index));
                }
            }
            return result;
        }

        /**
         * Advances over a maximal literal run so one suffix does not copy every prefix repeatedly.
         *
         * @param inBrace whether a comma or closing brace terminates the current sequence
         */
        private void advanceLiteral(final boolean inBrace) {
            while (this.index < this.pattern.length()) {
                final int codePoint = this.pattern.codePointAt(this.index);
                if (codePoint == '\\' || codePoint == '{' || (!inBrace && codePoint == '}')
                        || (inBrace && (codePoint == ',' || codePoint == '}'))) {
                    return;
                }
                this.index += Character.charCount(codePoint);
            }
        }

        /**
         * Parses one comma-separated brace after its opening delimiter.
         *
         * @param depth one-based brace depth
         * @return all written choices in order
         * @throws CompilationFailure if the brace is too deep, unclosed, or expands too far
         */
        @NotNull
        private List<Expansion> brace(final int depth) {
            if (depth > Glob.MAX_BRACE_DEPTH) {
                throw failure("braces are nested deeper than 8");
            }
            final List<Expansion> choices = new ArrayList<>();
            while (true) {
                final List<Expansion> choice = this.sequence(depth, true);
                addBounded(choices, choice);
                if (this.index >= this.pattern.length()) {
                    throw failure("a brace is not closed");
                }
                final char delimiter = this.pattern.charAt(this.index);
                this.index++;
                if (delimiter == '}') {
                    return choices;
                }
            }
        }
    }

    /**
     * Appends literal source text to every partial expansion without copying its existing prefix.
     *
     * @param prefixes current expansions
     * @param suffix literal spelling
     * @return expansion fragments retaining shared prefixes
     */
    @NotNull
    private static List<Expansion> append(@NotNull final List<Expansion> prefixes,
            @NotNull final String suffix) {
        final TextExpansion text = new TextExpansion(suffix);
        final List<Expansion> result = new ArrayList<>(prefixes.size());
        for (final Expansion prefix : prefixes) {
            result.add(new ConcatenatedExpansion(prefix, text));
        }
        return result;
    }

    /**
     * Forms a bounded cartesian product in prefix-major and choice-minor order without materialising partial strings.
     *
     * @param prefixes existing sequence expansions
     * @param choices brace choices
     * @return combined alternatives
     * @throws CompilationFailure if the result would exceed the alternative limit
     */
    @NotNull
    private static List<Expansion> product(@NotNull final List<Expansion> prefixes,
            @NotNull final List<Expansion> choices) {
        if ((long) prefixes.size() * choices.size() > Glob.MAX_ALTERNATIVES) {
            throw failure("the pattern expands to more than 1024 alternatives");
        }
        final List<Expansion> result = new ArrayList<>(prefixes.size() * choices.size());
        for (final Expansion prefix : prefixes) {
            for (final Expansion choice : choices) {
                result.add(new ConcatenatedExpansion(prefix, choice));
            }
        }
        return result;
    }

    /**
     * Adds alternatives while enforcing the global expansion cap.
     *
     * @param target accumulated alternatives
     * @param additions next written choice expansions
     * @throws CompilationFailure if the combined count exceeds the alternative limit
     */
    private static void addBounded(@NotNull final List<Expansion> target,
            @NotNull final List<Expansion> additions) {
        if ((long) target.size() + additions.size() > Glob.MAX_ALTERNATIVES) {
            throw failure("the pattern expands to more than 1024 alternatives");
        }
        target.addAll(additions);
    }

    /**
     * Materializes one shared expansion with an explicit stack rather than recursive concatenation.
     *
     * @param expansion shared alternative fragments
     * @return complete alternative text
     */
    @NotNull
    private static String materialize(@NotNull final Expansion expansion) {
        final StringBuilder result = new StringBuilder();
        final ArrayDeque<Expansion> pending = new ArrayDeque<>();
        pending.push(expansion);
        while (!pending.isEmpty()) {
            final Expansion current = pending.pop();
            if (current instanceof TextExpansion text) {
                result.append(text.value());
            } else if (current instanceof ConcatenatedExpansion concatenated) {
                pending.push(concatenated.right());
                pending.push(concatenated.left());
            }
        }
        return result.toString();
    }

    /**
     * Represents a shareable piece of one expanded alternative.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Expansion permits TextExpansion, ConcatenatedExpansion {
    }

    /**
     * Retains literal source text within an expanded alternative.
     *
     * @param value literal text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TextExpansion(@NotNull String value) implements Expansion {
    }

    /**
     * Joins two shareable expansion pieces without copying their text.
     *
     * @param left earlier piece
     * @param right later piece
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ConcatenatedExpansion(@NotNull Expansion left, @NotNull Expansion right) implements Expansion {
    }

    /**
     * Carries a stable parser rejection through bounded recursive brace parsing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CompilationFailure extends RuntimeException {

        /**
         * Serialization version for the internal control-flow exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stackless internal parser failure.
         *
         * @param reason stable diagnostic reason
         */
        private CompilationFailure(@NotNull final String reason) {
            super(reason, null, false, false);
        }
    }
}

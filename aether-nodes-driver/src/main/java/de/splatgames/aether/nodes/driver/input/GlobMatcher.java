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

import de.splatgames.aether.nodes.driver.input.GlobCompiler.AnyOne;
import de.splatgames.aether.nodes.driver.input.GlobCompiler.AnyRun;
import de.splatgames.aether.nodes.driver.input.GlobCompiler.CharClass;
import de.splatgames.aether.nodes.driver.input.GlobCompiler.GlobElement;
import de.splatgames.aether.nodes.driver.input.GlobCompiler.Literal;
import de.splatgames.aether.nodes.driver.input.GlobCompiler.Segment;
import de.splatgames.aether.nodes.driver.internal.CaseFold;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Matches compiled glob elements with rolling segment dynamic programming and bounded wildcard backtracking.
 *
 * <p>The segment dynamic program uses memory proportional to the path segment count. Ordinary segment matching keeps
 * one backtrack point at the latest star and never recurses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GlobMatcher {

    /**
     * Prevents construction of the stateless matcher.
     */
    private GlobMatcher() {
    }

    /**
     * Reports whether any compiled alternative matches a valid portable path.
     *
     * @param alternatives compiled alternatives
     * @param path valid root-relative path
     * @param options matching options
     * @return whether an alternative matches the complete path
     */
    static boolean matches(@NotNull final List<List<Segment>> alternatives,
            @NotNull final String path,
            @NotNull final GlobOptions options) {
        final List<String> pathSegments = split(path);
        for (final List<Segment> alternative : alternatives) {
            if (matchesAlternative(alternative, pathSegments, options)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Splits a validated portable path without a regular expression.
     *
     * @param path valid non-empty path
     * @return path segments in order
     */
    @NotNull
    private static List<String> split(@NotNull final String path) {
        final List<String> segments = new ArrayList<>();
        int start = 0;
        for (int index = 0; index <= path.length(); index++) {
            if (index == path.length() || path.charAt(index) == '/') {
                segments.add(path.substring(start, index));
                start = index + 1;
            }
        }
        return segments;
    }

    /**
     * Matches pattern segments against path segments with rolling dynamic programming.
     *
     * @param pattern compiled pattern segments
     * @param path path segments
     * @param options matching options
     * @return whether both complete sequences match
     */
    private static boolean matchesAlternative(@NotNull final List<Segment> pattern,
            @NotNull final List<String> path,
            @NotNull final GlobOptions options) {
        boolean[] current = new boolean[path.size() + 1];
        current[0] = true;
        for (final Segment segment : pattern) {
            final boolean[] next = new boolean[path.size() + 1];
            if (segment.wholeSegments()) {
                next[0] = current[0];
                for (int index = 1; index <= path.size(); index++) {
                    final boolean dotAllowed = options.dotfiles() || !startsWithDot(path.get(index - 1));
                    next[index] = current[index] || (next[index - 1] && dotAllowed);
                }
            } else {
                for (int index = 1; index <= path.size(); index++) {
                    next[index] = current[index - 1] && matchesSegment(segment, path.get(index - 1), options);
                }
            }
            current = next;
        }
        return current[path.size()];
    }

    /**
     * Matches one ordinary segment with one remembered star backtrack point.
     *
     * @param pattern compiled ordinary segment
     * @param text one path segment
     * @param options matching options
     * @return whether the complete segment matches
     */
    private static boolean matchesSegment(@NotNull final Segment pattern,
            @NotNull final String text,
            @NotNull final GlobOptions options) {
        final List<GlobElement> elements = pattern.elements();
        if (!options.dotfiles() && startsWithDot(text) && !startsWithLiteralDot(elements, options)) {
            return false;
        }
        final int[] codePoints = text.codePoints().toArray();
        int elementIndex = 0;
        int textIndex = 0;
        int starElement = -1;
        int starText = -1;
        while (textIndex < codePoints.length) {
            if (elementIndex < elements.size() && elements.get(elementIndex) instanceof AnyRun) {
                starElement = elementIndex;
                starText = textIndex;
                elementIndex++;
            } else if (elementIndex < elements.size()
                    && matchesOne(elements.get(elementIndex), codePoints[textIndex], options)) {
                elementIndex++;
                textIndex++;
            } else if (starElement >= 0 && starText < codePoints.length) {
                starText++;
                textIndex = starText;
                elementIndex = starElement + 1;
            } else {
                return false;
            }
        }
        while (elementIndex < elements.size() && elements.get(elementIndex) instanceof AnyRun) {
            elementIndex++;
        }
        return elementIndex == elements.size();
    }

    /**
     * Reports whether a segment starts with a dot code point.
     *
     * @param segment non-empty path segment
     * @return whether its first code point is a dot
     */
    private static boolean startsWithDot(@NotNull final String segment) {
        return segment.codePointAt(0) == '.';
    }

    /**
     * Reports whether the first pattern element explicitly matches a literal dot.
     *
     * @param elements ordinary segment elements
     * @param options matching options
     * @return whether the first element is a dot literal
     */
    private static boolean startsWithLiteralDot(@NotNull final List<GlobElement> elements,
            @NotNull final GlobOptions options) {
        if (elements.isEmpty() || !(elements.getFirst() instanceof Literal literal)) {
            return false;
        }
        return equalLiteral(literal.codePoint(), '.', options.caseInsensitive());
    }

    /**
     * Matches one non-star element against one code point.
     *
     * @param element literal, single wildcard, or class
     * @param codePoint path code point
     * @param options matching options
     * @return whether the element accepts the code point
     * @throws IllegalStateException if an ordinary star reaches this non-star matcher
     */
    private static boolean matchesOne(@NotNull final GlobElement element,
            final int codePoint,
            @NotNull final GlobOptions options) {
        return switch (element) {
            case Literal literal -> equalLiteral(literal.codePoint(), codePoint, options.caseInsensitive());
            case AnyOne _ -> true;
            case CharClass characterClass -> matchesClass(characterClass, codePoint, options.caseInsensitive());
            case AnyRun _ -> throw new IllegalStateException("star is handled by the segment matcher");
        };
    }

    /**
     * Compares literal code points with optional simple folding.
     *
     * @param expected pattern code point
     * @param actual path code point
     * @param caseInsensitive whether simple folding is active
     * @return whether the code points match
     */
    private static boolean equalLiteral(final int expected, final int actual, final boolean caseInsensitive) {
        return expected == actual || (caseInsensitive
                && CaseFold.foldCodePoint(expected) == CaseFold.foldCodePoint(actual));
    }

    /**
     * Applies raw or case-insensitive membership and then optional class negation.
     *
     * @param characterClass compiled inclusive ranges
     * @param codePoint path code point
     * @param caseInsensitive whether case variants are considered
     * @return whether the class accepts the code point
     */
    private static boolean matchesClass(@NotNull final CharClass characterClass,
            final int codePoint,
            final boolean caseInsensitive) {
        boolean contained = characterClass.contains(codePoint);
        if (caseInsensitive) {
            contained = contained
                    || characterClass.contains(Character.toLowerCase(codePoint))
                    || characterClass.contains(Character.toUpperCase(codePoint))
                    || characterClass.contains(Character.toTitleCase(codePoint));
        }
        return characterClass.negated() != contained;
    }
}

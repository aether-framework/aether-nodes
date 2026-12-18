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

package de.splatgames.aether.nodes.kit.config;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Identifies a configuration leaf or table by a non-empty sequence of segments.
 *
 * <p>Segments are stored verbatim. In particular, dots do not split a segment and no key normalization is applied.
 * Paths compare segment by segment with {@link String#compareTo(String)}; a path that is a proper prefix sorts first.
 * The resulting order is UTF-16 based and independent of the default locale.
 *
 * <p>The text form joins segments with dots and quotes segments whose spelling would otherwise be ambiguous. Quotes and
 * backslashes are escaped, and control and invisible format characters are rendered with an upper-case
 * {@code \\uXXXX} escape. The text form is always one line, but it is intended for diagnostics rather than parsing.
 *
 * <p>The following compiled example creates a plain path and a path containing a literal dot.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configPath :
 * final ConfigPath port = ConfigPath.of("server", "port");
 * final ConfigPath fileName = ConfigPath.of("logging", "file.name");
 * // port.toString()     -> server.port
 * // fileName.toString() -> logging."file.name"
 * // port.parent()       -> server
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe. Operations are linear in the number of segments, or in the total segment
 * length when rendering. No depth limit is imposed while constructing a path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KeyNormalizer
 */
public final class ConfigPath implements Comparable<ConfigPath> {

    /**
     * The immutable, non-empty sequence of verbatim segments.
     */
    @NotNull
    private final List<String> segments;

    /**
     * Caches the list hash with zero as the uncomputed sentinel.
     *
     * <p>A benign race can only repeat the deterministic computation. A real hash of zero is recomputed, so publication
     * does not need a volatile write.
     */
    private int hash;

    /**
     * Creates a path from already validated segments.
     *
     * @param segments the immutable, non-empty segment list
     */
    private ConfigPath(@NotNull final List<String> segments) {
        this.segments = segments;
    }

    /**
     * Creates a path from one or more verbatim segments.
     *
     * <p>The array and its strings are copied into immutable storage. A dot inside one string remains part of that
     * single
     * segment.
     *
     * @param segments the non-empty sequence of non-empty segments
     * @return a new path containing the supplied segments
     * @throws NullPointerException if {@code segments} or one of its elements is {@code null}
     * @throws IllegalArgumentException if no segment is supplied or a segment is empty
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ConfigPath of(@NotNull final String... segments) {
        Objects.requireNonNull(segments, "segments");
        if (segments.length == 0) {
            throw new IllegalArgumentException("a configuration path needs at least one segment");
        }
        final List<String> copy = new ArrayList<>(segments.length);
        for (int index = 0; index < segments.length; index++) {
            copy.add(requireSegment(segments[index], index, "segments[" + index + "]"));
        }
        return new ConfigPath(List.copyOf(copy));
    }

    /**
     * Creates a path from one or more verbatim segments.
     *
     * <p>The list is copied into immutable storage. A dot inside one string remains part of that single segment.
     *
     * @param segments the non-empty list of non-empty segments
     * @return a new path containing the supplied segments
     * @throws NullPointerException if {@code segments} or one of its elements is {@code null}
     * @throws IllegalArgumentException if the list is empty or a segment is empty
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ConfigPath of(@NotNull final List<String> segments) {
        Objects.requireNonNull(segments, "segments");
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("a configuration path needs at least one segment");
        }
        final List<String> copy = new ArrayList<>(segments.size());
        int index = 0;
        for (final String segment : segments) {
            copy.add(requireSegment(segment, index, "segments[" + index + "]"));
            index++;
        }
        return new ConfigPath(List.copyOf(copy));
    }

    /**
     * Returns the verbatim segments in path order.
     *
     * @return the immutable, non-empty segment list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<String> segments() {
        return this.segments;
    }

    /**
     * Returns the number of segments in the path.
     *
     * @return the positive path depth
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int depth() {
        return this.segments.size();
    }

    /**
     * Returns the final segment of the path.
     *
     * @return the non-empty final segment
     */
    @Contract(pure = true)
    @NotNull
    public String last() {
        return this.segments.getLast();
    }

    /**
     * Returns the path without its final segment.
     *
     * @return a new parent path, or {@code null} when this path contains one segment
     */
    @Contract(pure = true)
    @Nullable
    public ConfigPath parent() {
        if (this.segments.size() == 1) {
            return null;
        }
        return new ConfigPath(List.copyOf(this.segments.subList(0, this.segments.size() - 1)));
    }

    /**
     * Returns a path formed by appending one verbatim segment.
     *
     * @param segment the non-empty segment to append
     * @return a new child path
     * @throws NullPointerException if {@code segment} is {@code null}
     * @throws IllegalArgumentException if {@code segment} is empty
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ConfigPath child(@NotNull final String segment) {
        final String checked = requireSegment(segment, this.segments.size(), "segment");
        final List<String> childSegments = new ArrayList<>(this.segments.size() + 1);
        childSegments.addAll(this.segments);
        childSegments.add(checked);
        return new ConfigPath(List.copyOf(childSegments));
    }

    /**
     * Tests whether another path is a segment-wise prefix of this path.
     *
     * <p>A path starts with itself. Segment spelling must be equal, so a segment {@code ab} does not start with the
     * segment {@code a}.
     *
     * @param prefix the candidate prefix
     * @return {@code true} when every prefix segment equals the segment at the same position
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @Contract(pure = true)
    public boolean startsWith(@NotNull final ConfigPath prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (prefix.segments.size() > this.segments.size()) {
            return false;
        }
        for (int index = 0; index < prefix.segments.size(); index++) {
            if (!this.segments.get(index).equals(prefix.segments.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares paths lexicographically by verbatim segment spelling.
     *
     * @param other the path to compare with
     * @return a negative value, zero, or a positive value as this path sorts before, equals, or sorts after {@code
     * other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final ConfigPath other) {
        Objects.requireNonNull(other, "other");
        final int common = Math.min(this.segments.size(), other.segments.size());
        for (int index = 0; index < common; index++) {
            final int comparison = this.segments.get(index).compareTo(other.segments.get(index));
            if (comparison != 0) {
                return comparison;
            }
        }
        return Integer.compare(this.segments.size(), other.segments.size());
    }

    /**
     * Compares paths by their verbatim segment sequence.
     *
     * @param other the candidate value
     * @return {@code true} when {@code other} is a path with the same segments in the same order
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof final ConfigPath path && this.segments.equals(path.segments);
    }

    /**
     * Returns the deterministic list hash of the path segments.
     *
     * @return the segment-list hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.hash;
        if (result == 0) {
            result = this.segments.hashCode();
            this.hash = result;
        }
        return result;
    }

    /**
     * Returns a single-line dotted rendering with ambiguous segments quoted.
     *
     * @return the diagnostic text form of the path
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < this.segments.size(); index++) {
            if (index != 0) {
                result.append('.');
            }
            appendSegment(result, this.segments.get(index));
        }
        return result.toString();
    }

    /**
     * Validates one segment while preserving a parameter-specific null message.
     *
     * @param segment the candidate segment
     * @param index the segment index used in the empty-segment message
     * @param nullName the parameter name used by the null check
     * @return the validated segment
     * @throws NullPointerException if {@code segment} is {@code null}
     * @throws IllegalArgumentException if {@code segment} is empty
     */
    @NotNull
    private static String requireSegment(@Nullable final String segment,
            final int index,
            @NotNull final String nullName
    ) {
        Objects.requireNonNull(segment, nullName);
        if (segment.isEmpty()) {
            throw new IllegalArgumentException("segment " + index + " of a configuration path is empty");
        }
        return segment;
    }

    /**
     * Appends one segment, quoting and escaping it when its spelling requires disambiguation.
     *
     * @param target the destination builder
     * @param segment the non-empty verbatim segment
     */
    private static void appendSegment(@NotNull final StringBuilder target, @NotNull final String segment) {
        if (!needsQuotes(segment)) {
            target.append(segment);
            return;
        }
        target.append('"');
        for (int offset = 0; offset < segment.length();) {
            final int codePoint = segment.codePointAt(offset);
            if (codePoint == '"') {
                target.append("\\\"");
            } else if (codePoint == '\\') {
                target.append("\\\\");
            } else if (requiresUnicodeEscape(codePoint)) {
                target.append("\\u");
                appendHex4(target, codePoint);
            } else {
                target.appendCodePoint(codePoint);
            }
            offset += Character.charCount(codePoint);
        }
        target.append('"');
    }

    /**
     * Tests whether one segment needs quoting in the dotted representation.
     *
     * @param segment the non-empty verbatim segment
     * @return {@code true} for punctuation, whitespace, or invisible characters requiring quotes
     */
    @Contract(pure = true)
    private static boolean needsQuotes(@NotNull final String segment) {
        for (int offset = 0; offset < segment.length();) {
            final int codePoint = segment.codePointAt(offset);
            if (codePoint == '.' || codePoint == '"' || codePoint == '\\'
                    || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                    || requiresUnicodeEscape(codePoint)) {
                return true;
            }
            offset += Character.charCount(codePoint);
        }
        return false;
    }

    /**
     * Reports whether one BMP code point must be written as a visible Unicode escape.
     *
     * <p>The chosen format characters include bidirectional controls and line separators, preserving one-line,
     * unambiguous diagnostic text.
     *
     * @param codePoint the code point to classify
     * @return {@code true} for controls and invisible format characters
     */
    @Contract(pure = true)
    private static boolean requiresUnicodeEscape(final int codePoint) {
        return Character.isISOControl(codePoint)
                || codePoint == 0x00AD
                || codePoint == 0x061C
                || (codePoint >= 0x200B && codePoint <= 0x200F)
                || (codePoint >= 0x2028 && codePoint <= 0x202E)
                || (codePoint >= 0x2060 && codePoint <= 0x2064)
                || (codePoint >= 0x2066 && codePoint <= 0x2069)
                || codePoint == 0xFEFF;
    }

    /**
     * Appends the low four hexadecimal digits of a code point that requires escaping.
     *
     * @param target the destination builder
     * @param codePoint the escaped BMP code point
     */
    private static void appendHex4(@NotNull final StringBuilder target, final int codePoint) {
        final char[] digits = "0123456789ABCDEF".toCharArray();
        target.append(digits[(codePoint >>> 12) & 0xF]);
        target.append(digits[(codePoint >>> 8) & 0xF]);
        target.append(digits[(codePoint >>> 4) & 0xF]);
        target.append(digits[codePoint & 0xF]);
    }
}

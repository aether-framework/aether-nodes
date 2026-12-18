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

package de.splatgames.aether.nodes.json.codec;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Identifies a location inside a JSON value using RFC 6901 segments.
 *
 * <p>The root pointer has no segments and renders as the empty string. Each non-root segment is preceded by {@code /};
 * {@code ~} becomes {@code ~0} and {@code /} becomes {@code ~1}. Empty segment text is valid, so {@code /} identifies
 * an object member whose name is empty. Instances copy their segment list and are immutable and thread-safe.
 *
 * @param segments the unescaped path segments from outermost to innermost
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record JsonPointer(@NotNull @Unmodifiable List<String> segments) {

    /**
     * Shared root pointer.
     */
    private static final JsonPointer ROOT = new JsonPointer(List.of());

    /**
     * Copies and validates the segment list.
     *
     * @throws NullPointerException if {@code segments} or one of its elements is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public JsonPointer {
        segments = List.copyOf(segments);
    }

    /**
     * Returns the shared pointer to the whole document.
     *
     * @return the root pointer with no segments
     */
    @NotNull
    @Contract(pure = true)
    public static JsonPointer root() {
        return ROOT;
    }

    /**
     * Creates a pointer from unescaped segment text.
     *
     * @param segments the path segments from outermost to innermost
     * @return a new pointer containing a defensive copy of the segments
     * @throws NullPointerException if {@code segments} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonPointer of(@NotNull final String... segments) {
        Objects.requireNonNull(segments, "segments");
        return new JsonPointer(Arrays.asList(segments.clone()));
    }

    /**
     * Parses an RFC 6901 JSON pointer.
     *
     * @param pointer the encoded pointer text
     * @return the decoded immutable pointer
     * @throws NullPointerException if {@code pointer} is {@code null}
     * @throws IllegalArgumentException if non-empty text does not start with {@code /} or contains an invalid escape
     */
    @NotNull
    @Contract(pure = true)
    public static JsonPointer parse(@NotNull final String pointer) {
        Objects.requireNonNull(pointer, "pointer");
        if (pointer.isEmpty()) {
            return ROOT;
        }
        if (pointer.charAt(0) != '/') {
            throw new IllegalArgumentException("a JSON pointer must be empty or start with '/': " + pointer);
        }
        final List<String> decoded = new ArrayList<>();
        int start = 1;
        while (start <= pointer.length()) {
            final int slash = pointer.indexOf('/', start);
            final int end = slash < 0 ? pointer.length() : slash;
            decoded.add(decodeSegment(pointer, start, end));
            if (slash < 0) {
                break;
            }
            start = slash + 1;
        }
        return new JsonPointer(decoded);
    }

    /**
     * Returns a pointer extended by one unescaped child segment.
     *
     * @param segment the member name or decimal array index
     * @return a new pointer containing the existing path and {@code segment}
     * @throws NullPointerException if {@code segment} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JsonPointer child(@NotNull final String segment) {
        Objects.requireNonNull(segment, "segment");
        final List<String> result = new ArrayList<>(this.segments.size() + 1);
        result.addAll(this.segments);
        result.add(segment);
        return new JsonPointer(result);
    }

    /**
     * Reports whether the pointer identifies the whole document.
     *
     * @return {@code true} when there are no path segments
     */
    @Contract(pure = true)
    public boolean isRoot() {
        return this.segments.isEmpty();
    }

    /**
     * Compares the exact unescaped segment sequence.
     *
     * @param other the candidate value
     * @return {@code true} for another pointer with equal segments in order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof JsonPointer pointer && this.segments.equals(pointer.segments);
    }

    /**
     * Computes the specified list hash of the unescaped segments.
     *
     * @return the deterministic segment-list hash
     */
    @Override
    public int hashCode() {
        return this.segments.hashCode();
    }

    /**
     * Encodes the pointer in RFC 6901 string form.
     *
     * @return the empty string for root, otherwise slash-prefixed escaped segments
     */
    @NotNull
    @Override
    public String toString() {
        if (this.segments.isEmpty()) {
            return "";
        }
        final StringBuilder result = new StringBuilder();
        for (final String segment : this.segments) {
            result.append('/');
            for (int index = 0; index < segment.length(); index++) {
                final char unit = segment.charAt(index);
                if (unit == '~') {
                    result.append("~0");
                } else if (unit == '/') {
                    result.append("~1");
                } else {
                    result.append(unit);
                }
            }
        }
        return result.toString();
    }

    /**
     * Decodes one segment and rejects every non-RFC escape.
     *
     * @param pointer the complete pointer text
     * @param start the segment start after a slash
     * @param end the segment end at a slash or input end
     * @return the unescaped segment
     * @throws IllegalArgumentException if the segment contains an invalid tilde escape
     */
    @NotNull
    private static String decodeSegment(@NotNull final String pointer, final int start, final int end) {
        final StringBuilder result = new StringBuilder(end - start);
        int index = start;
        while (index < end) {
            final char unit = pointer.charAt(index++);
            if (unit != '~') {
                result.append(unit);
                continue;
            }
            if (index == end) {
                throw new IllegalArgumentException("invalid '~' escape at index " + (index - 1) + " in " + pointer);
            }
            final char escaped = pointer.charAt(index++);
            if (escaped == '0') {
                result.append('~');
            } else if (escaped == '1') {
                result.append('/');
            } else {
                throw new IllegalArgumentException(
                        "invalid '~" + escaped + "' escape at index " + (index - 2) + " in " + pointer);
            }
        }
        return result.toString();
    }
}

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

package de.splatgames.aether.nodes.jvm.output;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Enforces portable relative-path and ZIP entry-name limits before output begins.
 *
 * <p>The portable grammar mirrors
 * {@code de.splatgames.aether.nodes.driver.internal.RelativePathRule}; both copies intentionally remain aligned because
 * the JVM module cannot depend on the driver module. Validation is iterative and stops after the first violated rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryPaths {

    /**
     * Maximum resource-path length in UTF-16 units.
     */
    static final int MAX_RESOURCE_UNITS = 4_096;

    /**
     * Maximum safe ZIP entry-name length including possible Zip64 central-directory data.
     */
    static final int MAX_ENTRY_NAME_BYTES = 65_461;

    /**
     * Maximum path units retained in an oversized entry-name failure.
     */
    private static final int MAX_FAILURE_PATH_UNITS = 80;

    /**
     * Prevents construction of the stateless path validator.
     */
    private EntryPaths() {
    }

    /**
     * Returns the first violated portable-path rule.
     *
     * @param path path text to inspect
     * @param maxUnits maximum accepted UTF-16 units
     * @return stable rule text, or {@code null} when valid
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    static String violation(@NotNull final String path, final int maxUnits) {
        Objects.requireNonNull(path, "path");
        if (path.isEmpty()) {
            return "path is empty";
        }
        if (path.length() > maxUnits) {
            return "more than " + maxUnits + " UTF-16 units";
        }
        if (path.charAt(0) == '/') {
            return "leading slash";
        }
        int segmentStart = 0;
        for (int index = 0; index < path.length(); index++) {
            final char character = path.charAt(index);
            if (character == '\\') {
                return "backslash";
            }
            if (character == '\0') {
                return "NUL character";
            }
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= path.length() || !Character.isLowSurrogate(path.charAt(index + 1))) {
                    return "unpaired surrogate";
                }
                index++;
                continue;
            }
            if (Character.isLowSurrogate(character)) {
                return "unpaired surrogate";
            }
            if (character == '/') {
                final String problem = segmentViolation(path, segmentStart, index);
                if (problem != null) {
                    return problem;
                }
                segmentStart = index + 1;
            }
        }
        return segmentViolation(path, segmentStart, path.length());
    }

    /**
     * Rejects a path outside the portable relative-path grammar.
     *
     * @param path path text to validate
     * @param what subject named by the exception
     * @param maxUnits maximum accepted UTF-16 units
     * @throws NullPointerException if {@code path} or {@code what} is {@code null}
     * @throws IllegalArgumentException if the path violates the grammar
     */
    static void requireValid(@NotNull final String path,
            @NotNull final String what,
            final int maxUnits) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(what, "what");
        final String problem = violation(path, maxUnits);
        if (problem != null) {
            throw new IllegalArgumentException(what + " \"" + path + "\" is invalid: " + problem);
        }
    }

    /**
     * Rejects a path whose UTF-8 spelling cannot safely fit a ZIP central-directory entry.
     *
     * @param path surrogate-valid portable path
     * @param what subject named by the exception
     * @throws NullPointerException if {@code path} or {@code what} is {@code null}
     * @throws IllegalArgumentException if the UTF-8 path exceeds {@link #MAX_ENTRY_NAME_BYTES}
     */
    static void requireEntryName(@NotNull final String path, @NotNull final String what) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(what, "what");
        if (utf8Length(path) > MAX_ENTRY_NAME_BYTES) {
            throw new IllegalArgumentException(
                    what + " \"" + boundedPath(path) + "\" is invalid: more than 65461 UTF-8 bytes");
        }
    }

    /**
     * Counts exact UTF-8 bytes without allocating an encoded copy.
     *
     * @param path surrogate-valid text
     * @return exact UTF-8 byte count
     * @throws NullPointerException if {@code path} is {@code null}
     */
    static int utf8Length(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        int bytes = 0;
        for (int index = 0; index < path.length(); index++) {
            final char character = path.charAt(index);
            if (character <= 0x7f) {
                bytes++;
            } else if (character <= 0x7ff) {
                bytes += 2;
            } else if (Character.isHighSurrogate(character)) {
                bytes += 4;
                index++;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }

    /**
     * Returns a bounded path spelling without separating a surrogate pair.
     *
     * @param path oversized path
     * @return first safe 79 or 80 units followed by an ellipsis
     */
    @NotNull
    private static String boundedPath(@NotNull final String path) {
        if (path.length() <= MAX_FAILURE_PATH_UNITS) {
            return path;
        }
        int end = MAX_FAILURE_PATH_UNITS;
        if (Character.isHighSurrogate(path.charAt(end - 1))) {
            end--;
        }
        return path.substring(0, end) + "...";
    }

    /**
     * Finds a segment-level violation without allocating a split array.
     *
     * @param path complete path text
     * @param start inclusive segment start
     * @param end exclusive segment end
     * @return stable rule text, or {@code null}
     */
    @Nullable
    private static String segmentViolation(@NotNull final String path, final int start, final int end) {
        if (start == end) {
            return "empty segment";
        }
        final int length = end - start;
        if (length == 1 && path.charAt(start) == '.') {
            return "segment .";
        }
        if (length == 2 && path.charAt(start) == '.' && path.charAt(start + 1) == '.') {
            return "segment ..";
        }
        return null;
    }
}

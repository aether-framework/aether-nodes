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

package de.splatgames.aether.nodes.driver.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Enforces the portable relative-path grammar shared by driver identities.
 *
 * <p>Validation is iterative and examines at most 4,097 UTF-16 units before rejecting an oversized value. Portable
 * class-output validation is mirrored by {@code de.splatgames.aether.nodes.jvm.output.EntryPaths}; the copies remain
 * separate because the driver cannot be a dependency of the JVM backend. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RelativePathRule {

    /**
     * Maximum accepted path length in UTF-16 units.
     */
    private static final int MAX_LENGTH = 4_096;

    /**
     * Prevents construction of the stateless validation utility.
     */
    private RelativePathRule() {
    }

    /**
     * Returns the first violated portable-path rule without throwing for malformed text.
     *
     * @param path path text to validate
     * @return the stable rule text, or {@code null} when the path is valid
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public static String violation(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        if (path.isEmpty()) {
            return "path is empty";
        }
        if (path.length() > MAX_LENGTH) {
            return "more than 4096 UTF-16 units";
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
                final String segmentProblem = segmentViolation(path, segmentStart, index);
                if (segmentProblem != null) {
                    return segmentProblem;
                }
                segmentStart = index + 1;
            }
        }
        return segmentViolation(path, segmentStart, path.length());
    }

    /**
     * Rejects a value that is not a canonical forward-slash relative path.
     *
     * @param path path text to validate
     * @param what subject named at the start of an exception message
     * @throws NullPointerException if {@code path} or {@code what} is {@code null}
     * @throws IllegalArgumentException if the path violates the portable relative-path grammar
     */
    public static void requireValid(@NotNull final String path, @NotNull final String what) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(what, "what");
        final String rule = violation(path);
        if (rule != null) {
            throw new IllegalArgumentException(what + " \"" + path + "\" is invalid: " + rule);
        }
    }

    /**
     * Rejects a logical source-root id outside the compact portable grammar.
     *
     * @param root root id to validate
     * @param what subject named at the start of an exception message
     * @throws NullPointerException if {@code root} or {@code what} is {@code null}
     * @throws IllegalArgumentException if the root is empty, too long, or contains another character
     */
    public static void requireValidRoot(@NotNull final String root, @NotNull final String what) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(what, "what");
        if (root.isEmpty() || root.length() > 128) {
            throw new IllegalArgumentException(what + " \"" + root + "\" is invalid: expected 1..128 characters");
        }
        for (int index = 0; index < root.length(); index++) {
            final char character = root.charAt(index);
            final boolean valid = (character >= 'A' && character <= 'Z')
                    || (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9')
                    || character == '.' || character == '_' || character == '-';
            if (!valid) {
                throw new IllegalArgumentException(
                        what + " \"" + root
                                + "\" is invalid: expected only ASCII letters, digits, '.', '_' or '-'");
            }
        }
    }

    /**
     * Finds a segment-level rule violation without allocating a split array.
     *
     * @param path complete path text
     * @param start inclusive segment start
     * @param end exclusive segment end
     * @return the violated rule, or {@code null}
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

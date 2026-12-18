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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.internal.RelativePathRule;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names one output by a portable relative path independent of the host file system.
 *
 * <p>A path contains at most 4,096 UTF-16 units, uses forward slashes, is relative, and has no empty, {@code .}, or
 * {@code ..} segment, backslash, NUL, or unpaired surrogate. Values are immutable, thread-safe, and ordered by
 * {@link String#compareTo(String)}.
 *
 * @param value canonical portable relative path
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitId
 */
public record OutputPath(@NotNull String value) implements Comparable<OutputPath> {

    /**
     * Validates the portable relative path.
     *
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} violates the portable relative-path grammar
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OutputPath {
        Objects.requireNonNull(value, "value");
        RelativePathRule.requireValid(value, "output path");
    }

    /**
     * Creates an output path from its validated portable spelling.
     *
     * @param value portable relative path
     * @return the validated output path
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} violates the portable relative-path grammar
     */
    @NotNull
    public static OutputPath of(@NotNull final String value) {
        return new OutputPath(Objects.requireNonNull(value, "value"));
    }

    /**
     * Uses a unit's path as an output path.
     *
     * @param unit unit whose path is reused
     * @return an output path containing {@link UnitId#path()}
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    public static OutputPath of(@NotNull final UnitId unit) {
        Objects.requireNonNull(unit, "unit");
        return new OutputPath(unit.path());
    }

    /**
     * Replaces the last extension of the final path segment.
     *
     * <p>An empty extension removes an existing extension. A non-empty extension starts with a dot, contains at least
     * one character after that dot, and contains no slash, backslash, or NUL. A leading dot of a dotfile is not an
     * extension. If removal would leave {@code .} or {@code ..} as the final segment, that dot is not treated as an
     * extension and the path is preserved.
     *
     * @param extension empty text or a dot-prefixed extension
     * @return a new validated output path
     * @throws NullPointerException if {@code extension} is {@code null}
     * @throws IllegalArgumentException if {@code extension} violates the extension grammar
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public OutputPath withExtension(@NotNull final String extension) {
        Objects.requireNonNull(extension, "extension");
        requireValidExtension(extension);
        final int segmentStart = this.value.lastIndexOf('/') + 1;
        final int dot = this.value.lastIndexOf('.');
        final int baseEnd = dot > segmentStart ? dot : this.value.length();
        final String base = this.value.substring(0, baseEnd);
        if (extension.isEmpty() && (base.endsWith("/.") || base.endsWith("/..")
                || base.equals(".") || base.equals(".."))) {
            return new OutputPath(this.value);
        }
        return new OutputPath(base + extension);
    }

    /**
     * Appends another canonical relative path below this path.
     *
     * @param child child path, which may contain multiple segments
     * @return a new validated path formed as {@code value + "/" + child}
     * @throws NullPointerException if {@code child} is {@code null}
     * @throws IllegalArgumentException if {@code child} or the combined path violates the path grammar
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public OutputPath resolve(@NotNull final String child) {
        Objects.requireNonNull(child, "child");
        RelativePathRule.requireValid(child, "output child");
        return new OutputPath(this.value + '/' + child);
    }

    /**
     * Returns the final path segment.
     *
     * @return non-empty text after the final slash, or the entire value when no slash is present
     */
    @NotNull
    public String fileName() {
        return this.value.substring(this.value.lastIndexOf('/') + 1);
    }

    /**
     * Compares output paths in deterministic string order.
     *
     * @param other path to compare with
     * @return a negative integer, zero, or a positive integer as this path sorts before, with, or after the other
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final OutputPath other) {
        Objects.requireNonNull(other, "other");
        return this.value.compareTo(other.value);
    }

    /**
     * Returns the portable path spelling.
     *
     * @return {@link #value()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.value;
    }

    /**
     * Rejects an extension that cannot be appended without changing path structure.
     *
     * @param extension extension text to validate
     * @throws IllegalArgumentException if the extension is invalid
     */
    private static void requireValidExtension(@NotNull final String extension) {
        if (extension.isEmpty()) {
            return;
        }
        if (extension.length() < 2 || extension.charAt(0) != '.') {
            throw new IllegalArgumentException(
                    "extension \"" + extension + "\" is invalid: expected empty text or a dot followed by text");
        }
        for (int index = 1; index < extension.length(); index++) {
            final char character = extension.charAt(index);
            if (character == '/' || character == '\\' || character == '\0') {
                throw new IllegalArgumentException(
                        "extension \"" + extension + "\" is invalid: path separators and NUL are not allowed");
            }
        }
    }
}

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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Records a position exactly as an external tool reported it.
 *
 * <p>Lines and columns are one-based. Zero means that the tool did not report that component. End coordinates identify
 * the position after the final character and are also one-based; both are zero when the tool reported no range. A file
 * value can be a path, a presumed source name, or a spelling such as {@code <stdin>}.
 *
 * <p>The value is immutable and thread-safe.
 *
 * @param file exact tool-reported file spelling
 * @param line one-based line, or zero when absent
 * @param column one-based column in {@code columnKind}, or zero when absent
 * @param endLine one-based exclusive-end line, or zero when absent
 * @param endColumn one-based exclusive-end column, or zero when absent
 * @param columnKind unit used by the reported columns
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LocationMapper
 */
public record ToolLocation(@NotNull String file,
        @Range(from = 0, to = Integer.MAX_VALUE) int line,
        @Range(from = 0, to = Integer.MAX_VALUE) int column,
        @Range(from = 0, to = Integer.MAX_VALUE) int endLine,
        @Range(from = 0, to = Integer.MAX_VALUE) int endColumn,
        @NotNull ColumnKind columnKind) {

    /**
     * Multiplier that spreads adjacent line-column pairs across hash buckets.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Validates non-empty file text and consistent non-negative coordinates.
     *
     * @throws NullPointerException if {@code file} or {@code columnKind} is {@code null}
     * @throws IllegalArgumentException if {@code file} is empty, a coordinate is negative, a coordinate follows an
     *         absent line, or {@code endLine} precedes {@code line}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolLocation {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(columnKind, "columnKind");
        if (file.isEmpty()) {
            throw new IllegalArgumentException("file must not be empty");
        }
        if (line < 0 || column < 0 || endLine < 0 || endColumn < 0) {
            throw new IllegalArgumentException("tool location coordinates must not be negative");
        }
        if (line == 0 && (column != 0 || endLine != 0 || endColumn != 0)) {
            throw new IllegalArgumentException("a tool location without a line cannot have other coordinates");
        }
        if (endLine != 0 && endLine < line) {
            throw new IllegalArgumentException("endLine " + endLine + " precedes line " + line);
        }
    }

    /**
     * Creates a point location without an end range.
     *
     * @param file exact tool-reported file spelling
     * @param line one-based line, or zero when absent
     * @param column one-based column, or zero when absent
     * @param columnKind unit used by {@code column}
     * @return a new location whose end coordinates are zero
     * @throws NullPointerException if {@code file} or {@code columnKind} is {@code null}
     * @throws IllegalArgumentException if the components violate the location invariants
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static ToolLocation of(@NotNull final String file,
            final int line,
            final int column,
            @NotNull final ColumnKind columnKind) {
        return new ToolLocation(file, line, column, 0, 0, columnKind);
    }

    /**
     * Compares every reported component.
     *
     * @param other candidate value
     * @return {@code true} when all components are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ToolLocation location
                && this.line == location.line
                && this.column == location.column
                && this.endLine == location.endLine
                && this.endColumn == location.endColumn
                && this.file.equals(location.file)
                && this.columnKind == location.columnKind;
    }

    /**
     * Hashes coordinates with a multiplier that avoids the ordinary line-column grid collision.
     *
     * @return a deterministic component hash
     */
    @Override
    public int hashCode() {
        int hash = this.file.hashCode();
        hash = hash * HASH_MULTIPLIER + this.line;
        hash = hash * HASH_MULTIPLIER + this.column;
        hash = hash * HASH_MULTIPLIER + this.endLine;
        hash = hash * HASH_MULTIPLIER + this.endColumn;
        return hash * HASH_MULTIPLIER + this.columnKind.ordinal();
    }

    /**
     * Returns the compact file, line and column spelling reported by the tool.
     *
     * @return {@code file}, optionally followed by {@code :line} and {@code :column}
     */
    @NotNull
    @Override
    public String toString() {
        if (this.line == 0) {
            return this.file;
        }
        if (this.column == 0) {
            return this.file + ':' + this.line;
        }
        return this.file + ':' + this.line + ':' + this.column;
    }

    /**
     * Names the unit in which a tool counted columns.
     *
     * <p>The set is open to additional external formats in later releases. Source-compatible switches include a
     * {@code default} branch. Values are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum ColumnKind {

        /**
         * Counts UTF-8 bytes.
         */
        BYTE,

        /**
         * Counts terminal display cells, including tab expansion and wide characters.
         */
        DISPLAY,

        /**
         * Counts UTF-16 code units.
         */
        UTF16,

        /**
         * Counts Unicode code points.
         */
        CODE_POINT,

        /**
         * Does not identify the column unit.
         */
        UNKNOWN
    }
}

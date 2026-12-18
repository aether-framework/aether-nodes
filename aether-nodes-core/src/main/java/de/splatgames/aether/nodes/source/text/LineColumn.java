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

package de.splatgames.aether.nodes.source.text;

import org.jetbrains.annotations.Range;

/**
 * Identifies a zero-based line and column in source text.
 *
 * <p>The column's unit is not stored. Values may be compared or converted only when their producers used the same
 * {@link ColumnUnit}. A user-facing one-based location is formed by adding one to both components. The record is
 * immutable and thread-safe.
 *
 * @param line the zero-based line
 * @param column the zero-based column in the unit selected by the producer
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineMap#lineColumn(int, ColumnUnit)
 * @see LineMap#offsetOf(LineColumn, ColumnUnit)
 */
public record LineColumn(@Range(from = 0, to = Integer.MAX_VALUE) int line,
                         @Range(from = 0, to = Integer.MAX_VALUE) int column) {

    /**
     * Validates and creates a line-column pair.
     *
     * @throws IllegalArgumentException if {@code line} or {@code column} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LineColumn {
        if (line < 0) {
            throw new IllegalArgumentException("line must not be negative: " + line);
        }
        if (column < 0) {
            throw new IllegalArgumentException("column must not be negative: " + column);
        }
    }
}

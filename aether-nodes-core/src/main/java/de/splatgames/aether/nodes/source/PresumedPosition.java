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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.LineColumn;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Stores a presentation name and one-based line and column.
 *
 * <p>Both numeric components are one-based for direct use in diagnostics and external tool output. By contrast,
 * {@link LineColumn} stores zero-based coordinates. A presumed position can reflect a {@link LineRemap}; it does not
 * alter the underlying source offsets or provenance.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param name the presented source name
 * @param line the positive one-based line
 * @param column the positive one-based column in the requested column unit
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap#presumedPosition(SourceId, int, ColumnUnit)
 * @see LineColumn
 */
public record PresumedPosition(@NotNull String name,
                               @Range(from = 1, to = Integer.MAX_VALUE) int line,
                               @Range(from = 1, to = Integer.MAX_VALUE) int column) {

    /**
     * Validates the name and one-based coordinates.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code line} or {@code column} is less than one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PresumedPosition {
        Objects.requireNonNull(name, "name");
        if (line < 1) {
            throw new IllegalArgumentException("line must be positive: " + line);
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be positive: " + column);
        }
    }
}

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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Describes one explicit Source Map v3 segment before span resolution.
 *
 * <p>Generated lines and columns are zero-based. Columns use the unit appropriate to the generated format: UTF-16 code
 * units for JavaScript and CSS, or byte offsets when binary content is represented as one line. A {@code null} original
 * creates an explicit unmapped segment and therefore cannot carry a symbol name.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param line the zero-based generated line
 * @param column the zero-based generated column
 * @param original the source span, or {@code null} for an unmapped segment
 * @param name the optional source symbol name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMapV3Writer#write(String, java.util.List, de.splatgames.aether.nodes.source.SourceMap,
 *         SourceMapV3Options)
 */
public record GeneratedMapping(@Range(from = 0, to = Integer.MAX_VALUE) int line,
                               @Range(from = 0, to = Integer.MAX_VALUE) int column,
                               @Nullable Span original,
                               @Nullable String name) {

    /**
     * Validates and creates an explicit generated mapping.
     *
     * @throws IllegalArgumentException if {@code line} or {@code column} is negative, or if {@code name} is non-null
     *         while {@code original} is null
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GeneratedMapping {
        if (line < 0) {
            throw new IllegalArgumentException("line must not be negative: " + line);
        }
        if (column < 0) {
            throw new IllegalArgumentException("column must not be negative: " + column);
        }
        if (name != null && original == null) {
            throw new IllegalArgumentException("a name requires an original span");
        }
    }
}

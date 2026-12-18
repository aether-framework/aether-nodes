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

package de.splatgames.aether.nodes.emit;

import org.jetbrains.annotations.Range;

/**
 * Identifies a generated-text position by offset, line and column.
 *
 * <p>All components are zero-based and count UTF-16 code units. The record validates each component independently; it
 * does not require the line and column to describe the offset in a particular text.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param offset the offset in the complete generated text
 * @param line the generated line index
 * @param column the UTF-16 column on the generated line
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeWriter#position()
 */
public record OutputPosition(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                             @Range(from = 0, to = Integer.MAX_VALUE) int line,
                             @Range(from = 0, to = Integer.MAX_VALUE) int column) {

    /**
     * Validates and creates a generated position.
     *
     * @throws IllegalArgumentException if any component is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OutputPosition {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (line < 0) {
            throw new IllegalArgumentException("line must not be negative: " + line);
        }
        if (column < 0) {
            throw new IllegalArgumentException("column must not be negative: " + column);
        }
    }
}

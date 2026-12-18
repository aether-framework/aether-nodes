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

package de.splatgames.aether.nodes.format;

import org.jetbrains.annotations.Range;

/**
 * Locates a listener event within the output produced by one print call.
 *
 * <p>{@code offset} counts UTF-16 units written by the call before the event. {@code line} counts line separators
 * written by the call and is zero-based. {@code column} counts UTF-16 units after the last separator written by the
 * call, or after the beginning of its output on line zero. A CRLF separator adds two to the offset and one to the line
 * count. Layout columns measured by {@link ColumnWidth} are a separate unit.
 *
 * <p>All coordinates are relative to one call. In particular, line-zero columns exclude the caller's
 * {@code startIndent}; an embedding caller adds its own position. Values are immutable and thread-safe.
 *
 * @param offset the zero-based UTF-16 offset in this call's output
 * @param line the zero-based output line
 * @param column the zero-based UTF-16 column within this call's output line
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocPrintListener
 */
public record PrintPosition(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                            @Range(from = 0, to = Integer.MAX_VALUE) int line,
                            @Range(from = 0, to = Integer.MAX_VALUE) int column) {

    /**
     * Rejects a negative coordinate.
     *
     * @throws IllegalArgumentException if any coordinate is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PrintPosition {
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

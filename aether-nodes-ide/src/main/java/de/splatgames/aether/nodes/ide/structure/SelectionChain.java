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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes strictly growing selection ranges for one caret offset.
 *
 * <p>Ranges are ordered from innermost to outermost. Caret containment is closed at both ends, allowing a caret exactly
 * at a token end to select that token even though source ranges are otherwise half-open. The empty file is represented
 * by the one-element chain {@code [0, 0)} at offset zero. Instances are immutable and thread-safe.
 *
 * @param offset the requested UTF-16 caret offset
 * @param ranges immutable ranges from innermost to outermost
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.ide.Analysis
 */
public record SelectionChain(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                             @NotNull @Unmodifiable List<TextRange> ranges) {

    /**
     * Copies and validates one non-empty strictly growing chain.
     *
     * @throws NullPointerException if {@code ranges} or an element is {@code null}
     * @throws IllegalArgumentException if the offset is negative, the list is empty, a range excludes the offset or the
     *                                  ranges do not grow strictly by containment
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SelectionChain {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges"));
        if (ranges.isEmpty()) {
            throw new IllegalArgumentException("selection ranges must not be empty");
        }
        TextRange previous = null;
        for (final TextRange range : ranges) {
            if (range.start() > offset || range.end() < offset) {
                throw new IllegalArgumentException("selection range " + range + " does not contain offset " + offset);
            }
            if (previous != null && (!range.contains(previous) || range.equals(previous))) {
                throw new IllegalArgumentException("selection ranges must grow strictly by containment");
            }
            previous = range;
        }
    }
}

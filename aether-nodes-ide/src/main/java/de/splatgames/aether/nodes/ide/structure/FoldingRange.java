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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one half-open foldable source range in UTF-16 offsets.
 *
 * <p>Line conversion and the exclusion of single-line ranges belong to protocol adapters. An optional collapsed text is
 * displayed instead of the hidden content when a client supports it. Instances are immutable and thread-safe.
 *
 * @param start the inclusive UTF-16 start offset
 * @param end the exclusive UTF-16 end offset, not before {@code start}
 * @param kind the folding category
 * @param collapsedText optional text displayed for a collapsed range
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FoldingProvider
 */
public record FoldingRange(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                           @Range(from = 0, to = Integer.MAX_VALUE) int end,
                           @NotNull FoldingKind kind,
                           @Nullable String collapsedText) {

    /**
     * Validates the half-open range and required kind.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code start} is negative or {@code end} precedes it
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoldingRange {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid range " + start + ".." + end);
        }
        Objects.requireNonNull(kind, "kind");
    }

    /**
     * Returns the half-open source range.
     *
     * @return a new range from {@link #start()} through {@link #end()}
     */
    @NotNull
    @Contract("-> new")
    public TextRange range() {
        return TextRange.of(this.start, this.end);
    }
}

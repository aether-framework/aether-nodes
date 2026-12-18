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

package de.splatgames.aether.nodes.ide.highlight;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one half-open highlighted range in UTF-16 offsets.
 *
 * <p>Normalized analysis results contain only non-empty, sorted, non-overlapping tokens. The value type also accepts an
 * empty range so sinks can validate and discard a provider's empty emission without a separate representation.
 * Instances are immutable and thread-safe.
 *
 * @param start the inclusive UTF-16 start offset
 * @param end the exclusive UTF-16 end offset, not before {@code start}
 * @param kind the semantic kind
 * @param modifiers the bitwise union of standard modifier masks
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightSink
 */
public record HighlightToken(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                             @Range(from = 0, to = Integer.MAX_VALUE) int end,
                             @NotNull HighlightKind kind,
                             @Range(from = 0, to = HighlightModifier.ALL_MASK) int modifiers) {

    /**
     * Validates the half-open range, kind and modifier mask.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the range is invalid or a non-standard modifier bit is set
     */
    @SuppressWarnings("RequireJavadocComplete")
    public HighlightToken {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid range " + start + ".." + end);
        }
        Objects.requireNonNull(kind, "kind");
        if ((modifiers & ~HighlightModifier.ALL_MASK) != 0) {
            throw new IllegalArgumentException("invalid highlight modifier mask " + modifiers);
        }
    }

    /**
     * Returns the token's half-open text range.
     *
     * @return a new range from {@link #start()} through {@link #end()}
     */
    @NotNull
    @Contract("-> new")
    public TextRange range() {
        return TextRange.of(this.start, this.end);
    }

    /**
     * Reports whether the token carries one standard modifier.
     *
     * @param modifier the modifier to test
     * @return {@code true} when the modifier's bit is set
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @Contract(pure = true)
    public boolean has(@NotNull final HighlightModifier modifier) {
        return (this.modifiers & Objects.requireNonNull(modifier, "modifier").mask()) != 0;
    }
}

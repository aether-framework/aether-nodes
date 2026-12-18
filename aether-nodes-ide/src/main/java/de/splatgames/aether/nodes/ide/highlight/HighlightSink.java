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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Receives semantic tokens during one {@link HighlightProvider} call.
 *
 * <p>Ranges are UTF-16 offsets in the context text. The sink accepts an empty range and drops it. Other ranges must lie
 * within the text, kinds must occur in the language legend and masks may contain only standard modifier bits. A sink is
 * confined to the provider call's thread and every method becomes invalid when that call returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightProvider
 */
@ApiStatus.NonExtendable
public interface HighlightSink {

    /**
     * Emits one semantic token.
     *
     * @param start the inclusive UTF-16 start offset
     * @param end the exclusive UTF-16 end offset
     * @param kind the registered highlight kind
     * @param modifiers the bitwise union of standard modifier masks
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the range is invalid or outside the text, the kind is not in the legend or
     *                                  the mask contains an unsupported bit
     * @throws IllegalStateException if the provider call has ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    void token(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
               @Range(from = 0, to = Integer.MAX_VALUE) final int end,
               @NotNull final HighlightKind kind,
               @Range(from = 0, to = HighlightModifier.ALL_MASK) final int modifiers);

    /**
     * Emits one semantic token from a range value.
     *
     * @param range the half-open UTF-16 range
     * @param kind the registered highlight kind
     * @param modifiers the bitwise union of standard modifier masks
     * @throws NullPointerException if {@code range} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if the range is outside the text, the kind is absent or the mask is invalid
     * @throws IllegalStateException if the provider call has ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    default void token(@NotNull final TextRange range, @NotNull final HighlightKind kind, final int modifiers) {
        Objects.requireNonNull(range, "range");
        this.token(range.start(), range.end(), Objects.requireNonNull(kind, "kind"), modifiers);
    }
}

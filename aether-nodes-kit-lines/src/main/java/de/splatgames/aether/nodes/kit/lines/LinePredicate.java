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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Decides whether a bounded physical line is eligible to head a continuation.
 *
 * <p>An implementation is pure and deterministic: its answer depends only on the supplied immutable text and bounds.
 * It must be thread-safe because an immutable continuation strategy may be shared by multiple readers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IndentationContinuation.Builder#headPredicate(LinePredicate)
 */
@FunctionalInterface
public interface LinePredicate {

    /**
     * Tests one physical line's content range.
     *
     * @param text the complete source-unit text
     * @param start the inclusive physical-line start
     * @param contentEnd the exclusive line-content end
     * @return {@code true} when the line may head a continuation
     */
    @ApiStatus.OverrideOnly
    @Contract(pure = true)
    boolean test(@NotNull final String text,
            @Range(from = 0, to = Integer.MAX_VALUE) final int start,
            @Range(from = 0, to = Integer.MAX_VALUE) final int contentEnd
    );
}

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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Publishes one successful value together with exact dependency and side-channel arrays.
 *
 * <p>Arrays are trimmed before construction and never mutated afterwards. The slot's volatile publication makes every
 * final field and array element visible to later readers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Memo {

    /**
     * Shared empty dependency array.
     */
    @NotNull
    static final Slot[] EMPTY_DEPS = new Slot[0];

    /**
     * Published result value or the evaluator's private absence sentinel.
     */
    @NotNull
    final Object value;

    /**
     * Exact dependency array in read order.
     */
    @NotNull
    final Slot[] deps;

    /**
     * Packed accumulator-index and dependency-position tags, or {@code null}.
     */
    @Nullable
    final long[] tags;

    /**
     * Side-channel values parallel to {@link #tags}, or {@code null}.
     */
    @Nullable
    final Object[] values;

    /**
     * Creates one safely publishable immutable memo.
     *
     * @param value the non-null result or absence sentinel
     * @param deps the exact dependency array
     * @param tags the exact packed tags, or {@code null}
     * @param values the exact parallel values, or {@code null}
     * @throws NullPointerException if {@code value} or {@code deps} is {@code null}
     * @throws IllegalArgumentException if the tag and value arrays are inconsistent
     */
    Memo(@NotNull final Object value, @NotNull final Slot[] deps,
         @Nullable final long[] tags, @Nullable final Object[] values) {
        this.value = Objects.requireNonNull(value, "value");
        this.deps = Objects.requireNonNull(deps, "deps");
        if ((tags == null) != (values == null)) {
            throw new IllegalArgumentException("memo tags and values must both be null or both be present");
        }
        if (tags != null && tags.length != Objects.requireNonNull(values, "values").length) {
            throw new IllegalArgumentException("memo tags and values must have equal lengths");
        }
        this.tags = tags;
        this.values = values;
    }
}

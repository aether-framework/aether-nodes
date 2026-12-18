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

package de.splatgames.aether.nodes.diagnostic.render;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Retains the beginning and end of an ordered sequence while counting omitted middle elements.
 *
 * <p>A zero limit disables elision. For a positive limit smaller than the input, the head receives
 * {@code limit / 2} elements and the tail receives the remainder, so an odd retained count favors the tail. The
 * invariant {@code head().size() + skipped() + tail().size() == input.size()} always holds for values returned by
 * {@link #of(List, int)}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=elideFrames :
 * final Elision<Integer> shown = Elision.of(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), 6);
 * return shown.head() + " | " + shown.skipped() + " | " + shown.tail();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Both lists are unmodifiable defensive copies. The record is immutable and thread-safe when its elements are.
 *
 * @param <T> the retained element type
 * @param head the retained prefix in input order
 * @param skipped the number of omitted middle elements
 * @param tail the retained suffix in input order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Elision<T>(@NotNull @Unmodifiable List<T> head,
                         @Range(from = 0, to = Integer.MAX_VALUE) int skipped,
                         @NotNull @Unmodifiable List<T> tail) {

    /**
     * Copies both lists and rejects a negative skipped count.
     *
     * @throws NullPointerException if a list or any list element is {@code null}
     * @throws IllegalArgumentException if {@code skipped} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Elision {
        head = List.copyOf(Objects.requireNonNull(head, "head"));
        tail = List.copyOf(Objects.requireNonNull(tail, "tail"));
        if (skipped < 0) {
            throw new IllegalArgumentException("skipped must not be negative: " + skipped);
        }
    }

    /**
     * Elides the middle of a copied list to a bounded retained count.
     *
     * <p>If {@code limit} is zero or the input fits, the complete input becomes {@link #head()}, nothing is skipped and
     * the tail is empty. Otherwise exactly {@code limit} values are retained around the skipped middle.
     *
     * @param <T> the retained element type
     * @param frames the ordered values to copy and possibly elide
     * @param limit the retained-element limit in {@code [0, 1000]}; zero disables elision
     * @return a new immutable elision value
     * @throws NullPointerException if {@code frames} or any element is {@code null}
     * @throws IllegalArgumentException if {@code limit} is outside {@code [0, 1000]}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <T> Elision<T> of(@NotNull final List<T> frames,
                                    @Range(from = 0, to = 1000) final int limit) {
        Objects.requireNonNull(frames, "frames");
        if (limit < 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be in [0, 1000]: " + limit);
        }
        final List<T> copy = List.copyOf(frames);
        final int size = copy.size();
        if (limit == 0 || size <= limit) {
            return new Elision<>(copy, 0, List.of());
        }
        final int headSize = limit / 2;
        final int tailSize = limit / 2 + limit % 2;
        return new Elision<>(copy.subList(0, headSize), size - limit,
                copy.subList(size - tailSize, size));
    }
}

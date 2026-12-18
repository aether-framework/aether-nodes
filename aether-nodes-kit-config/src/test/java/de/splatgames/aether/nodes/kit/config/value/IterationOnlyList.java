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

package de.splatgames.aether.nodes.kit.config.value;

import org.jetbrains.annotations.NotNull;

import java.util.AbstractList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Records indexed reads while exposing a stable iteration order for collection-construction tests.
 *
 * <p>The wrapper proves that constructors validate list inputs by iteration rather than repeated indexed access. It is
 * immutable except for the indexed-read counter used by an individual test.
 *
 * @param <T> the element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IterationOnlyList<T> extends AbstractList<T> {

    /**
     * The immutable values returned by iteration and indexed access.
     */
    @NotNull
    private final List<T> values;

    /**
     * The number of calls to {@link #get(int)}.
     */
    private int indexedReads;

    /**
     * Wraps an immutable snapshot of values.
     *
     * @param values the source values
     * @throws NullPointerException if {@code values} or one of its elements is {@code null}
     */
    public IterationOnlyList(@NotNull final List<T> values) {
        this.values = List.copyOf(Objects.requireNonNull(values, "values"));
    }

    /**
     * Returns one value while recording the indexed read.
     *
     * @param index the zero-based element index
     * @return the value at {@code index}
     * @throws IndexOutOfBoundsException if {@code index} is outside this list
     */
    @Override
    @NotNull
    public T get(final int index) {
        this.indexedReads++;
        return this.values.get(index);
    }

    /**
     * Returns the number of wrapped values.
     *
     * @return the list size
     */
    @Override
    public int size() {
        return this.values.size();
    }

    /**
     * Returns the source-order iterator without recording indexed reads.
     *
     * @return the immutable list iterator
     */
    @Override
    @NotNull
    public Iterator<T> iterator() {
        return this.values.iterator();
    }

    /**
     * Returns the count of indexed reads observed so far.
     *
     * @return the indexed read count
     */
    public int indexedReads() {
        return this.indexedReads;
    }
}

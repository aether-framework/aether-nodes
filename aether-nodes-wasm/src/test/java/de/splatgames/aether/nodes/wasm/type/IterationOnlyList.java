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

package de.splatgames.aether.nodes.wasm.type;

import org.jetbrains.annotations.NotNull;

import java.util.AbstractList;
import java.util.Iterator;
import java.util.List;

/**
 * Fails indexed reads while preserving encounter-order iteration for collection-copy tests.
 *
 * @param <E> the element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IterationOnlyList<E> extends AbstractList<E> {

    /**
     * Immutable delegate used only through its iterator and size.
     */
    @NotNull
    private final List<E> delegate;

    /**
     * Creates a fixture over immutable elements.
     *
     * @param delegate the ordered elements
     */
    public IterationOnlyList(@NotNull final List<E> delegate) {
        this.delegate = List.copyOf(delegate);
    }

    /**
     * Fails if production code performs an indexed read.
     *
     * @param index the rejected index
     * @return never returns normally
     * @throws AssertionError always
     */
    @NotNull
    @Override
    public E get(final int index) {
        throw new AssertionError("indexed list access at " + index);
    }

    /**
     * Returns the delegate size without indexed access.
     *
     * @return the element count
     */
    @Override
    public int size() {
        return this.delegate.size();
    }

    /**
     * Iterates the immutable delegate in encounter order.
     *
     * @return the delegate iterator
     */
    @NotNull
    @Override
    public Iterator<E> iterator() {
        return this.delegate.iterator();
    }
}

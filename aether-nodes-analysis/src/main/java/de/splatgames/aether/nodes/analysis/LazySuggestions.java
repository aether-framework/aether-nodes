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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.AbstractList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Defers an unmodifiable suggestion-list snapshot until its first observation.
 *
 * <p>A monitor serialises the first successful materialisation. A volatile published list then gives later accesses a
 * lock-free path. The computing flag rejects supplier reentrance, which a reentrant monitor alone would not prevent.
 * Every direct or sub-list mutation throws {@link UnsupportedOperationException} without materialising the values.
 *
 * @param <E> the suggestion element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LazySuggestions<E> extends AbstractList<E> implements RandomAccess {

    /**
     * Supplier retained until one call succeeds; all accesses occur while holding the monitor.
     */
    @Nullable
    private Supplier<? extends List<? extends E>> supplier;

    /**
     * Successfully copied snapshot published to all accessing threads.
     */
    @Nullable
    private volatile List<E> values;

    /**
     * Reentrance marker guarded by the instance monitor.
     */
    private boolean computing;

    /**
     * Stores a supplier without invoking it.
     *
     * @param supplier the non-null deferred list supplier
     * @throws NullPointerException if {@code supplier} is {@code null}
     */
    LazySuggestions(@NotNull final Supplier<? extends List<? extends E>> supplier) {
        this.supplier = Objects.requireNonNull(supplier, "supplier");
    }

    /**
     * Returns the copied snapshot, running and then clearing the supplier when necessary.
     *
     * @return the immutable materialised values
     * @throws IllegalStateException if access is reentrant or the supplier returns {@code null}
     * @throws NullPointerException if a supplied list element is {@code null}
     */
    @NotNull
    private List<E> materialize() {
        final List<E> observed = this.values;
        if (observed != null) {
            return observed;
        }
        synchronized (this) {
            final List<E> rechecked = this.values;
            if (rechecked != null) {
                return rechecked;
            }
            if (this.computing) {
                throw new IllegalStateException("suggestions were accessed while being computed");
            }
            this.computing = true;
            try {
                final Supplier<? extends List<? extends E>> current =
                        Objects.requireNonNull(this.supplier, "supplier");
                final List<? extends E> supplied = current.get();
                if (supplied == null) {
                    throw new IllegalStateException("suggestion supplier returned null");
                }
                final List<E> copy = List.copyOf(supplied);
                this.values = copy;
                this.supplier = null;
                return copy;
            } finally {
                this.computing = false;
            }
        }
    }

    /**
     * Returns the element at an index, materialising the list first.
     *
     * @param index the zero-based element index
     * @return the element at {@code index}
     * @throws IndexOutOfBoundsException if {@code index} is outside the materialised list
     * @throws IllegalStateException if materialisation detects supplier reentrance or a null result
     * @throws NullPointerException if the supplied list contains a null element
     */
    @NotNull
    @Override
    public E get(final int index) {
        return materialize().get(index);
    }

    /**
     * Returns the element count, materialising the list first.
     *
     * @return the materialised list size
     * @throws IllegalStateException if materialisation detects supplier reentrance or a null result
     * @throws NullPointerException if the supplied list contains a null element
     */
    @Override
    public int size() {
        return materialize().size();
    }

    /**
     * Rejects adding an element without observing the deferred values.
     *
     * @param element the ignored element
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean add(@Nullable final E element) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects adding an element at an index without observing the deferred values.
     *
     * @param index the ignored insertion index
     * @param element the ignored element
     * @throws UnsupportedOperationException always
     */
    @Override
    public void add(final int index, @Nullable final E element) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects adding elements without observing the deferred values.
     *
     * @param elements the ignored elements
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean addAll(@Nullable final Collection<? extends E> elements) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects adding elements at an index without observing the deferred values.
     *
     * @param index the ignored insertion index
     * @param elements the ignored elements
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean addAll(final int index, @Nullable final Collection<? extends E> elements) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects replacing an element without observing the deferred values.
     *
     * @param index the ignored replacement index
     * @param element the ignored replacement element
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public E set(final int index, @Nullable final E element) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects removing an element by index without observing the deferred values.
     *
     * @param index the ignored removal index
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public E remove(final int index) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects removing an element by value without observing the deferred values.
     *
     * @param element the ignored element
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean remove(@Nullable final Object element) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects removing a collection of elements without observing the deferred values.
     *
     * @param elements the ignored elements
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean removeAll(@Nullable final Collection<?> elements) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects retaining a collection of elements without observing the deferred values.
     *
     * @param elements the ignored elements
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean retainAll(@Nullable final Collection<?> elements) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects conditional removal without observing the deferred values.
     *
     * @param predicate the ignored removal predicate
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public boolean removeIf(@Nullable final Predicate<? super E> predicate) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects replacing every element without observing the deferred values.
     *
     * @param operator the ignored replacement operator
     * @throws UnsupportedOperationException always
     */
    @Override
    public void replaceAll(@Nullable final UnaryOperator<E> operator) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects sorting without observing the deferred values.
     *
     * @param comparator the ignored ordering comparator, or {@code null} for natural ordering
     * @throws UnsupportedOperationException always
     */
    @Override
    public void sort(@Nullable final Comparator<? super E> comparator) {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects clearing without observing the deferred values.
     *
     * @throws UnsupportedOperationException always
     */
    @Override
    public void clear() {
        throw new UnsupportedOperationException();
    }

    /**
     * Rejects mutations routed from sub-list views without observing the deferred values.
     *
     * @param fromIndex the ignored inclusive range start
     * @param toIndex the ignored exclusive range end
     * @throws UnsupportedOperationException always
     */
    @Override
    protected void removeRange(final int fromIndex, final int toIndex) {
        throw new UnsupportedOperationException();
    }
}

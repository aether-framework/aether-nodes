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

package de.splatgames.aether.nodes.syntax.green.internal;

import de.splatgames.aether.nodes.syntax.green.GreenElement;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.AbstractList;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Exposes an owned green-child array as an allocation-only, unmodifiable random-access view.
 *
 * <p>The constructor deliberately retains the array without copying. Callers must pass an immutable array owned by a
 * green node and never mutate it afterwards. Instances are immutable and thread-safe under that condition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ChildList extends AbstractList<GreenElement> implements RandomAccess {

    /**
     * Retains the green node's private immutable array.
     */
    @NotNull
    private final GreenElement[] elements;

    /**
     * Creates a view over an immutable, caller-owned array without copying it.
     *
     * @param elements the array retained by reference
     * @throws NullPointerException if {@code elements} is {@code null}
     */
    public ChildList(@NotNull final GreenElement[] elements) {
        this.elements = Objects.requireNonNull(elements, "elements");
    }

    /**
     * Returns one child identity.
     *
     * @param index the zero-based child index
     * @return the stored child
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..size()-1}
     */
    @NotNull
    @Override
    public GreenElement get(final int index) {
        return this.elements[Objects.checkIndex(index, this.elements.length)];
    }

    /**
     * Returns the fixed child count.
     *
     * @return the array length
     */
    @Override
    public int size() {
        return this.elements.length;
    }
}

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

package de.splatgames.aether.nodes.json;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.AbstractList;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Stores an ordered immutable sequence of JSON values.
 *
 * <p>{@link #of(List)} copies values into an immutable list. {@link #ofInts(int[])} instead stores one cloned primitive
 * array and boxes an element as a {@link JsonNumber} only when the public list view is accessed. Equality is structural
 * across both storage forms and remains order-sensitive. Hashing and equality walk nested values iteratively.
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Construction is linear in element count. The first hash computation is
 * linear in the complete nested model and is cached; access by index is constant time. An int-backed array retains four
 * bytes per element plus array overhead rather than one object per number.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
@Debug.Renderer(text = "toString()", childrenArray = "elements().toArray()", hasChildren = "size() > 0")
public final class JsonArray implements JsonValue {

    /**
     * Shared immutable empty array.
     */
    private static final JsonArray EMPTY = new JsonArray(List.of());

    /**
     * Immutable reference-value storage, or {@code null} for primitive storage.
     */
    @Nullable
    private final List<JsonValue> list;

    /**
     * Owned primitive storage, or {@code null} for reference storage.
     */
    private final int @Nullable [] ints;

    /**
     * Stable unmodifiable public view.
     */
    @NotNull
    private final List<JsonValue> view;

    /**
     * Lazily computed deterministic structural hash.
     */
    private int hash;

    /**
     * Distinguishes an uncomputed zero hash from the computed value zero.
     */
    private boolean hashIsZero;

    /**
     * Takes ownership of an already immutable element list.
     *
     * @param owned the non-null list owned by the new value
     * @throws NullPointerException if {@code owned} is {@code null}
     */
    JsonArray(@NotNull final List<JsonValue> owned) {
        this.list = Objects.requireNonNull(owned, "owned");
        this.ints = null;
        this.view = owned;
    }

    /**
     * Takes ownership of a cloned primitive array.
     *
     * @param owned the primitive array owned by the new value
     */
    private JsonArray(@NotNull final int @NotNull [] owned) {
        this.list = null;
        this.ints = owned;
        this.view = new IntView(owned);
    }

    /**
     * Returns the shared empty array.
     *
     * @return the same immutable empty instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static JsonArray empty() {
        return EMPTY;
    }

    /**
     * Copies a list of JSON elements in iteration order.
     *
     * @param elements the element sequence
     * @return a new immutable array
     * @throws NullPointerException if {@code elements} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonArray of(@NotNull final List<? extends JsonValue> elements) {
        Objects.requireNonNull(elements, "elements");
        return new JsonArray(List.copyOf(elements));
    }

    /**
     * Copies primitive integers into a compact lazily boxed array.
     *
     * @param values the integer values to retain
     * @return a new immutable array independent of {@code values}
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonArray ofInts(@NotNull final int @NotNull [] values) {
        Objects.requireNonNull(values, "values");
        return new JsonArray(values.clone());
    }

    /**
     * Returns the stable unmodifiable element view.
     *
     * <p>For primitive storage, each {@link List#get(int)} call creates a fresh {@link JsonNumber}. The view's own
     * {@code equals} and {@code hashCode} follow the ordinary {@link List} contract.
     *
     * @return elements in array order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<JsonValue> elements() {
        return this.view;
    }

    /**
     * Returns the number of elements.
     *
     * @return the non-negative array size
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.view.size();
    }

    /**
     * Reports whether the array has no elements.
     *
     * @return {@code true} exactly when {@link #size()} is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.view.isEmpty();
    }

    /**
     * Returns one element by zero-based array index.
     *
     * @param index the index in the range {@code 0..size()-1}
     * @return the stored value, or a newly boxed integer value
     * @throws IndexOutOfBoundsException if {@code index} is outside the array
     */
    @NotNull
    @Contract(pure = true)
    public JsonValue get(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.checkIndex(index, this.size());
        return this.view.get(index);
    }

    /**
     * Returns primitive storage to package-local iterative algorithms.
     *
     * @return the owned immutable-by-convention array, or {@code null}
     */
    int @Nullable [] ints() {
        return this.ints;
    }

    /**
     * Returns reference storage to package-local iterative algorithms.
     *
     * @return the immutable element list, or {@code null}
     */
    @Nullable
    List<JsonValue> list() {
        return this.list;
    }

    /**
     * Returns one single-read observation of the benign-race hash cache.
     *
     * <p>Each cache field is read once so a racing writer cannot make one invocation observe availability and a later
     * invocation observe an uncomputed value. A stale observation only causes duplicate deterministic computation.
     *
     * @return the cached value, including zero, or {@code null} when this observation has no completed hash
     */
    @Nullable
    Integer cachedHashOrNull() {
        final int cachedHash = this.hash;
        final boolean cachedHashIsZero = this.hashIsZero;
        if (cachedHash != 0) {
            return cachedHash;
        }
        return cachedHashIsZero ? 0 : null;
    }

    /**
     * Publishes a deterministic structural hash through a benign data race.
     *
     * @param value the fully computed hash
     */
    void cacheHash(final int value) {
        this.hash = value;
        if (value == 0) {
            this.hashIsZero = true;
        }
    }

    /**
     * Compares arrays structurally and in element order without recursive calls.
     *
     * @param other the candidate value
     * @return {@code true} for pairwise equal arrays of the same size
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof JsonArray array && ValueEquality.equal(this, array);
    }

    /**
     * Computes and caches the deterministic iterative structural hash.
     *
     * @return the array hash
     */
    @Override
    public int hashCode() {
        return ValueEquality.hash(this);
    }

    /**
     * Returns compact JSON bounded to a surrogate-safe prefix.
     *
     * @return the complete text when short enough, otherwise at most 259 units ending in three dots
     */
    @NotNull
    @Override
    public String toString() {
        return JsonPrinter.bounded(this);
    }

    /**
     * Exposes primitive storage through an immutable random-access boxing view.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IntView extends AbstractList<JsonValue> implements RandomAccess {

        /**
         * Primitive values owned by the enclosing array.
         */
        private final int[] values;

        /**
         * Creates a view over an array no caller can mutate.
         *
         * @param values the owned primitive storage
         */
        private IntView(@NotNull final int @NotNull [] values) {
            this.values = values;
        }

        /**
         * Boxes one integer as a fresh JSON number.
         *
         * @param index the checked list index
         * @return a new exact number
         * @throws IndexOutOfBoundsException if {@code index} is outside the list
         */
        @NotNull
        @Override
        public JsonValue get(final int index) {
            Objects.checkIndex(index, this.values.length);
            return JsonNumber.of(this.values[index]);
        }

        /**
         * Returns the primitive array length.
         *
         * @return the number of values
         */
        @Override
        public int size() {
            return this.values.length;
        }
    }
}

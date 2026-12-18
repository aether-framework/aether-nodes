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

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonPointer;
import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Stores an immutable set of named JSON members with deterministic insertion order.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildJson :
 * final JsonValue document = JsonObject.builder()
 *         .put("name", "Aether")
 *         .put("versions", JsonArray.ofInts(new int[] {1, 2}))
 *         .put("active", true)
 *         .build();
 * return document.toJson();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Iteration and serialization preserve the first insertion position of every name. Structural equality ignores that
 * order because JSON objects are unordered: equal name sets with equal values compare equal and hash equally.
 * {@link #find(String)} and {@link #has(String)} have expected constant lookup cost; a heavily colliding string-key
 * table
 * uses the JDK's tree bins. {@link #require(String)} distinguishes a missing member from a present {@link JsonNull}.
 *
 * <h2>Building</h2>
 * {@link #builder()} rejects duplicate names rather than replacing them. Each {@link Builder#build()} copies the
 * current
 * members, so later builder mutation cannot affect an existing value.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Builders are mutable, reusable, and confined to one thread. The first
 * structural hash walk is linear in the complete nested value and is cached through a benign deterministic race.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
@Debug.Renderer(text = "toString()", childrenArray = "members().entrySet().toArray()", hasChildren = "size() > 0")
public final class JsonObject implements JsonValue {

    /**
     * Shared immutable empty object.
     */
    private static final JsonObject EMPTY = new JsonObject(new LinkedHashMap<>());

    /**
     * Owned insertion-ordered storage.
     */
    @NotNull
    private final LinkedHashMap<String, JsonValue> owned;

    /**
     * Stable unmodifiable sequenced view.
     */
    @NotNull
    private final SequencedMap<String, JsonValue> members;

    /**
     * Lazily computed deterministic structural hash.
     */
    private int hash;

    /**
     * Distinguishes an uncomputed zero hash from the computed value zero.
     */
    private boolean hashIsZero;

    /**
     * Takes ownership of an insertion-ordered member map without copying it.
     *
     * @param owned the map owned exclusively by the new value
     * @throws NullPointerException if {@code owned} is {@code null}
     */
    JsonObject(@NotNull final LinkedHashMap<String, JsonValue> owned) {
        this.owned = Objects.requireNonNull(owned, "owned");
        this.members = Collections.unmodifiableSequencedMap(owned);
    }

    /**
     * Returns the shared empty object.
     *
     * @return the same immutable empty instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static JsonObject empty() {
        return EMPTY;
    }

    /**
     * Creates a reusable insertion-ordered object builder.
     *
     * @return a new empty builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the stable unmodifiable member view.
     *
     * @return members in first-insertion order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<String, JsonValue> members() {
        return this.members;
    }

    /**
     * Finds a member without distinguishing absence from a Java null return.
     *
     * <p>Stored JSON null is returned as {@link JsonNull#INSTANCE}, never as Java {@code null}.
     *
     * @param name the exact decoded member name
     * @return the member value, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public JsonValue find(@NotNull final String name) {
        return this.owned.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns a required member or reports its escaped JSON pointer.
     *
     * @param name the exact decoded member name
     * @return the present value, including {@link JsonNull#INSTANCE}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws JsonDecodeException if the member is absent
     */
    @NotNull
    @Contract(pure = true)
    public JsonValue require(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        final JsonValue value = this.owned.get(name);
        if (value == null) {
            throw new JsonDecodeException("missing required member", JsonPointer.of(name));
        }
        return value;
    }

    /**
     * Reports whether a member name is present.
     *
     * @param name the exact decoded member name
     * @return {@code true} even when the stored value is JSON null
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public boolean has(@NotNull final String name) {
        return this.owned.containsKey(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the number of members.
     *
     * @return the non-negative object size
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.owned.size();
    }

    /**
     * Reports whether the object has no members.
     *
     * @return {@code true} exactly when {@link #size()} is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.owned.isEmpty();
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
     * Compares objects by name and nested value independently of member order.
     *
     * @param other the candidate value
     * @return {@code true} for equal name-to-value mappings
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof JsonObject object && ValueEquality.equal(this, object);
    }

    /**
     * Computes and caches the deterministic order-independent structural hash.
     *
     * @return the object hash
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
     * Builds immutable JSON objects while rejecting ambiguous duplicate names.
     *
     * <p>Insertion order is stable. A failed duplicate or codec call leaves the builder unchanged. The mutable builder
     * is
     * reusable after {@link #build()} and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Mutable insertion-ordered members not shared with built values.
         */
        @NotNull
        private final LinkedHashMap<String, JsonValue> members = new LinkedHashMap<>();

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Adds one value under a new member name.
         *
         * @param name the exact decoded member name
         * @param value the immutable JSON value
         * @return this builder
         * @throws NullPointerException if {@code name} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code name} is already present
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder put(@NotNull final String name, @NotNull final JsonValue value) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
            this.ensureNew(name);
            this.members.put(name, value);
            return this;
        }

        /**
         * Adds one string value under a new member name.
         *
         * @param name the exact decoded member name
         * @param value the string content
         * @return this builder
         * @throws NullPointerException if {@code name} or {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code name} is already present
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder put(@NotNull final String name, @NotNull final String value) {
            Objects.requireNonNull(value, "value");
            return this.put(name, new JsonString(value));
        }

        /**
         * Adds one exact integer value under a new member name.
         *
         * @param name the exact decoded member name
         * @param value the signed long value
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is already present
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder put(@NotNull final String name, final long value) {
            return this.put(name, JsonNumber.of(value));
        }

        /**
         * Adds one boolean value under a new member name.
         *
         * @param name the exact decoded member name
         * @param value the primitive boolean value
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is already present
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder put(@NotNull final String name, final boolean value) {
            return this.put(name, JsonBoolean.of(value));
        }

        /**
         * Encodes and adds one Java value under a new member name.
         *
         * <p>Duplicate detection happens before codec invocation. A codec exception propagates unchanged. A null codec
         * result is rejected and no member is added.
         *
         * @param <T> the encoded Java type
         * @param name the exact decoded member name
         * @param value the non-null Java value
         * @param codec the explicit immutable codec
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}, or the codec returns {@code null}
         * @throws IllegalArgumentException if {@code name} is already present
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public <T> Builder put(@NotNull final String name,
                @NotNull final T value,
                @NotNull final JsonCodec<T> codec) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(codec, "codec");
            this.ensureNew(name);
            final JsonValue encoded = codec.encode(value);
            if (encoded == null) {
                throw new NullPointerException("codec returned null for member " + JsonEscapes.display(name));
            }
            this.members.put(name, encoded);
            return this;
        }

        /**
         * Encodes and adds a Java value only when it is non-null.
         *
         * <p>The codec is validated even when {@code value} is {@code null}; no duplicate check or codec call occurs
         * for
         * a null value.
         *
         * @param <T> the encoded Java type
         * @param name the exact decoded member name
         * @param value the optional Java value
         * @param codec the explicit immutable codec
         * @return this builder
         * @throws NullPointerException if {@code name} or {@code codec} is {@code null}, or the codec returns null
         * @throws IllegalArgumentException if a non-null value uses an existing name
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public <T> Builder putIfNotNull(@NotNull final String name,
                @Nullable final T value,
                @NotNull final JsonCodec<T> codec) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(codec, "codec");
            if (value != null) {
                this.put(name, value, codec);
            }
            return this;
        }

        /**
         * Returns the current number of members.
         *
         * @return the non-negative builder size
         */
        @Contract(pure = true)
        public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
            return this.members.size();
        }

        /**
         * Copies the current members into an independent immutable object.
         *
         * @return the shared empty object or a new non-empty object snapshot
         */
        @NotNull
        @CheckReturnValue
        public JsonObject build() {
            return this.members.isEmpty() ? EMPTY : new JsonObject(new LinkedHashMap<>(this.members));
        }

        /**
         * Rejects a name already present without changing builder state.
         *
         * @param name the validated non-null name
         * @throws IllegalArgumentException if the name is already present
         */
        private void ensureNew(@NotNull final String name) {
            if (this.members.containsKey(name)) {
                throw new IllegalArgumentException("duplicate member name " + JsonEscapes.display(name));
            }
        }
    }
}

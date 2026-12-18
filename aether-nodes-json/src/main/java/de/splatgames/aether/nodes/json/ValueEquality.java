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

import de.splatgames.aether.nodes.json.internal.NumberGrammar;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements structural JSON equality and hashing without recursive calls.
 *
 * <p>Object hashing sums independently mixed member hashes so insertion order does not affect the result. Array hashing
 * remains order-sensitive. Per-kind salts keep cheap empty shapes apart. The five-step finalizer is duplicated by
 * {@link NumberGrammar} because that internal package cannot depend on this package-private implementation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueEquality {

    /**
     * Deterministic child hash substituted for JSON null's enum identity hash.
     */
    private static final int NULL_HASH = 0x6e756c6c;

    /**
     * Separates object shapes from scalar and array hash domains.
     */
    private static final int OBJECT_SALT = 0x4f424a45;

    /**
     * Prevents utility-class construction.
     */
    private ValueEquality() {
    }

    /**
     * Compares two values using an explicit worklist for nested children.
     *
     * @param left the first non-null value
     * @param right the second non-null value
     * @return {@code true} for exact structural equality
     * @throws NullPointerException if either value is {@code null}
     */
    static boolean equal(@NotNull final JsonValue left, @NotNull final JsonValue right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (left == right) {
            return true;
        }
        if (hash(left) != hash(right)) {
            return false;
        }
        final ArrayDeque<Pair> pending = new ArrayDeque<>();
        pending.addLast(new Pair(left, right));
        while (!pending.isEmpty()) {
            final Pair pair = pending.removeLast();
            if (pair.left == pair.right) {
                continue;
            }
            if (pair.left instanceof JsonString leftString && pair.right instanceof JsonString rightString) {
                if (!leftString.value().equals(rightString.value())) {
                    return false;
                }
            } else if (pair.left instanceof JsonNumber leftNumber && pair.right instanceof JsonNumber rightNumber) {
                if (!leftNumber.equals(rightNumber)) {
                    return false;
                }
            } else if (pair.left instanceof JsonBoolean leftBoolean && pair.right instanceof JsonBoolean rightBoolean) {
                if (leftBoolean != rightBoolean) {
                    return false;
                }
            } else if (pair.left instanceof JsonNull && pair.right instanceof JsonNull) {
                continue;
            } else if (pair.left instanceof JsonArray leftArray && pair.right instanceof JsonArray rightArray) {
                if (!enqueueArrays(leftArray, rightArray, pending)) {
                    return false;
                }
            } else if (pair.left instanceof JsonObject leftObject && pair.right instanceof JsonObject rightObject) {
                if (!enqueueObjects(leftObject, rightObject, pending)) {
                    return false;
                }
            } else {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes a deterministic structural hash using explicit post-order frames.
     *
     * @param value the non-null value to hash
     * @return the cached or newly computed hash
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalStateException if internal traversal terminates without a result
     */
    static int hash(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        if (!(value instanceof JsonArray) && !(value instanceof JsonObject)) {
            return scalarHash(value);
        }
        final Integer cached = cachedContainerHash(value);
        if (cached != null) {
            return cached;
        }
        final List<HashFrame> frames = new ArrayList<>();
        frames.add(new HashFrame(value));
        while (!frames.isEmpty()) {
            final HashFrame frame = frames.getLast();
            if (frame.hasDirectInt()) {
                frame.accept(NumberGrammar.hashOfLong(frame.nextDirectInt()));
                continue;
            }
            final JsonValue child = frame.nextChild();
            if (child != null) {
                if (child instanceof JsonArray || child instanceof JsonObject) {
                    final Integer childCached = cachedContainerHash(child);
                    if (childCached == null) {
                        frames.add(new HashFrame(child));
                    } else {
                        frame.accept(childCached);
                    }
                } else {
                    frame.accept(scalarHash(child));
                }
                continue;
            }
            final int computed = frame.finish();
            cacheContainerHash(frame.container, computed);
            frames.removeLast();
            if (frames.isEmpty()) {
                return computed;
            }
            frames.getLast().accept(computed);
        }
        throw new IllegalStateException("hash computation ended without a result");
    }

    /**
     * Applies an invertible avalanche to an accumulated hash.
     *
     * @param value the accumulated field hash
     * @return the mixed deterministic value
     */
    static int fmix32(final int value) {
        int mixed = value;
        mixed ^= mixed >>> 16;
        mixed *= 0x85ebca6b;
        mixed ^= mixed >>> 13;
        mixed *= 0xc2b2ae35;
        mixed ^= mixed >>> 16;
        return mixed;
    }

    /**
     * Compares array storage and enqueues reference children when needed.
     *
     * @param left the first array
     * @param right the second array
     * @param pending the shared equality worklist
     * @return {@code false} for an immediate size or primitive mismatch
     */
    private static boolean enqueueArrays(@NotNull final JsonArray left,
            @NotNull final JsonArray right,
            @NotNull final ArrayDeque<Pair> pending) {
        if (left.size() != right.size()) {
            return false;
        }
        final int[] leftInts = left.ints();
        final int[] rightInts = right.ints();
        if (leftInts != null && rightInts != null) {
            return Arrays.equals(leftInts, rightInts);
        }
        for (int index = left.size() - 1; index >= 0; index--) {
            pending.addLast(new Pair(elementAt(left, index), elementAt(right, index)));
        }
        return true;
    }

    /**
     * Compares object name sets and enqueues matched member values.
     *
     * @param left the first object
     * @param right the second object
     * @param pending the shared equality worklist
     * @return {@code false} for an immediate name-set mismatch
     */
    private static boolean enqueueObjects(@NotNull final JsonObject left,
            @NotNull final JsonObject right,
            @NotNull final ArrayDeque<Pair> pending) {
        if (left.size() != right.size()) {
            return false;
        }
        for (final Map.Entry<String, JsonValue> entry : left.members().entrySet()) {
            final JsonValue other = right.find(entry.getKey());
            if (other == null) {
                return false;
            }
            pending.addLast(new Pair(entry.getValue(), other));
        }
        return true;
    }

    /**
     * Reads one array element without boxing when both sides can compare primitive arrays directly.
     *
     * @param array the array storage
     * @param index the checked index
     * @return the stored reference or a fresh exact integer value
     */
    @NotNull
    private static JsonValue elementAt(@NotNull final JsonArray array, final int index) {
        final List<JsonValue> list = array.list();
        return list == null ? JsonNumber.of(array.ints()[index]) : list.get(index);
    }

    /**
     * Computes a deterministic scalar hash without enum identity values.
     *
     * @param value the scalar value
     * @return the scalar hash
     * @throws IllegalArgumentException if a container is supplied
     */
    private static int scalarHash(@NotNull final JsonValue value) {
        return switch (value) {
            case final JsonString string -> string.hashCode();
            case final JsonNumber number -> number.hashCode();
            case JsonBoolean.TRUE -> Boolean.hashCode(true);
            case JsonBoolean.FALSE -> Boolean.hashCode(false);
            case JsonNull.INSTANCE -> NULL_HASH;
            case final JsonArray ignored -> throw new IllegalArgumentException("array is not a scalar");
            case final JsonObject ignored -> throw new IllegalArgumentException("object is not a scalar");
        };
    }

    /**
     * Reads a container's benign-race cache when available.
     *
     * @param value the array or object
     * @return the boxed cached hash, or {@code null} when uncomputed
     */
    @Nullable
    private static Integer cachedContainerHash(@NotNull final JsonValue value) {
        if (value instanceof JsonArray array) {
            return array.cachedHashOrNull();
        }
        final JsonObject object = (JsonObject) value;
        return object.cachedHashOrNull();
    }

    /**
     * Publishes a completed hash on the matching container implementation.
     *
     * @param value the array or object
     * @param hash the completed deterministic hash
     */
    private static void cacheContainerHash(@NotNull final JsonValue value, final int hash) {
        if (value instanceof JsonArray array) {
            array.cacheHash(hash);
        } else {
            ((JsonObject) value).cacheHash(hash);
        }
    }

    /**
     * Holds one equality pair without invoking either value's recursive methods.
     *
     * @param left the first non-null value
     * @param right the second non-null value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(@NotNull JsonValue left, @NotNull JsonValue right) {

        /**
         * Rejects null worklist values.
         *
         * @throws NullPointerException if either component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Pair {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Stores one container's post-order hash state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HashFrame {

        /**
         * Container whose children are consumed by the frame.
         */
        @NotNull
        private final JsonValue container;

        /**
         * Reference array storage, or {@code null}.
         */
        @Nullable
        private final List<JsonValue> arrayValues;

        /**
         * Primitive array storage, or {@code null}.
         */
        private final int @Nullable [] intValues;

        /**
         * Object member iterator, or {@code null}.
         */
        @Nullable
        private final Iterator<Map.Entry<String, JsonValue>> members;

        /**
         * Next array index.
         */
        private int index;

        /**
         * Array rolling hash or object commutative sum.
         */
        private int accumulator;

        /**
         * Name hash awaiting the corresponding object child hash.
         */
        private int pendingNameHash;

        /**
         * Creates a frame for an uncached array or object.
         *
         * @param container the non-null container
         * @throws IllegalArgumentException if {@code container} is scalar
         */
        private HashFrame(@NotNull final JsonValue container) {
            this.container = container;
            if (container instanceof JsonArray array) {
                this.arrayValues = array.list();
                this.intValues = array.ints();
                this.members = null;
                this.accumulator = 1;
            } else if (container instanceof JsonObject object) {
                this.arrayValues = null;
                this.intValues = null;
                this.members = object.members().entrySet().iterator();
                this.accumulator = 0;
            } else {
                throw new IllegalArgumentException("hash frame requires a JSON container");
            }
        }

        /**
         * Reports whether the next array child can be hashed without boxing.
         *
         * @return {@code true} when a primitive integer remains
         */
        private boolean hasDirectInt() {
            return this.intValues != null && this.index < this.intValues.length;
        }

        /**
         * Consumes one primitive integer child.
         *
         * @return the next exact integer
         * @throws IllegalStateException if no primitive child remains
         */
        private long nextDirectInt() {
            if (!this.hasDirectInt()) {
                throw new IllegalStateException("no direct integer remains");
            }
            return this.intValues[this.index++];
        }

        /**
         * Returns the next reference child and records object-name context.
         *
         * @return the next child, or {@code null} when all children are consumed
         */
        @Nullable
        private JsonValue nextChild() {
            if (this.arrayValues != null) {
                return this.index < this.arrayValues.size() ? this.arrayValues.get(this.index++) : null;
            }
            if (this.members != null && this.members.hasNext()) {
                final Map.Entry<String, JsonValue> entry = this.members.next();
                this.pendingNameHash = entry.getKey().hashCode();
                return entry.getValue();
            }
            return null;
        }

        /**
         * Incorporates one completed child hash.
         *
         * @param childHash the deterministic scalar or container hash
         */
        private void accept(final int childHash) {
            if (this.members == null) {
                this.accumulator = 31 * this.accumulator + childHash;
            } else {
                this.accumulator += fmix32(31 * this.pendingNameHash + childHash);
            }
        }

        /**
         * Finalizes the current container after all children have been accepted.
         *
         * @return the mixed array hash or salted order-independent object hash
         */
        private int finish() {
            if (this.container instanceof JsonArray) {
                return fmix32(this.accumulator);
            }
            return fmix32(this.accumulator + ((JsonObject) this.container).size()) ^ OBJECT_SALT;
        }
    }
}

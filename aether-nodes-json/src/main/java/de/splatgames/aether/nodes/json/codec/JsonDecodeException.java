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

package de.splatgames.aether.nodes.json.codec;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reports a JSON shape mismatch at a path relative to the value being decoded.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=decodeFailure :
 * final JsonDecodeException failure = new JsonDecodeException("expected a number")
 *         .within("start")
 *         .within("range");
 * return failure.getMessage();
 * }
 * <!-- @formatter:on -->
 *
 * <p>The exception is stackless and immutable so codec failures remain cheap while unwinding nested fields. Calling
 * {@link #within(String)} prepends one path segment in constant time; {@link #path()} materializes all prefixes once
 * per
 * call in linear time. Instances are safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonCodec
 */
public final class JsonDecodeException extends RuntimeException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Human-readable mismatch independent of its location.
     */
    @NotNull
    private final String reason;

    /**
     * Serializable segments of the innermost path supplied at construction.
     */
    @NotNull
    private final String @NotNull [] baseSegments;

    /**
     * Lazily accumulated outer prefixes, outermost first through the linked chain.
     *
     * <p>The serialization proxy writes their flat equivalent instead of following this persistent chain.
     */
    @Nullable
    private final transient Prefix prefix;

    /**
     * Creates a root-relative decode failure.
     *
     * @param reason the mismatch explanation, which may be empty
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public JsonDecodeException(@NotNull final String reason) {
        this(reason, new String[0], null);
    }

    /**
     * Creates a decode failure at an explicit relative path.
     *
     * @param reason the mismatch explanation, which may be empty
     * @param path the relative location of the mismatch
     * @throws NullPointerException if {@code reason} or {@code path} is {@code null}
     */
    public JsonDecodeException(@NotNull final String reason, @NotNull final JsonPointer path) {
        this(
                reason,
                Objects.requireNonNull(path, "path").segments().toArray(String[]::new),
                null);
    }

    /**
     * Creates one immutable stackless failure with a persistent prefix chain.
     *
     * @param reason the non-null mismatch explanation
     * @param baseSegments the non-null innermost base-path segments
     * @param prefix the optional outer prefix chain
     * @throws NullPointerException if {@code reason} or {@code baseSegments} is {@code null}
     */
    private JsonDecodeException(@NotNull final String reason,
            @NotNull final String @NotNull [] baseSegments,
            @Nullable final Prefix prefix) {
        super(Objects.requireNonNull(reason, "reason"), null, false, false);
        this.reason = reason;
        this.baseSegments = Objects.requireNonNull(baseSegments, "baseSegments");
        this.prefix = prefix;
    }

    /**
     * Returns the mismatch explanation without path suffix.
     *
     * @return the stable reason, which may be empty
     */
    @NotNull
    @Contract(pure = true)
    public String reason() {
        return this.reason;
    }

    /**
     * Materializes the complete relative location.
     *
     * @return the shared root pointer for a root failure, otherwise a new immutable pointer
     */
    @NotNull
    @Contract(pure = true)
    public JsonPointer path() {
        if (this.prefix == null) {
            return this.baseSegments.length == 0
                    ? JsonPointer.root()
                    : new JsonPointer(List.of(this.baseSegments));
        }
        int prefixCount = 0;
        Prefix current = this.prefix;
        while (current != null) {
            prefixCount++;
            current = current.next;
        }
        final List<String> segments = new ArrayList<>(prefixCount + this.baseSegments.length);
        current = this.prefix;
        while (current != null) {
            segments.add(current.segment);
            current = current.next;
        }
        segments.addAll(List.of(this.baseSegments));
        return new JsonPointer(segments);
    }

    /**
     * Returns a failure whose path is nested within one surrounding member or array index.
     *
     * @param nameOrIndex the surrounding object name or decimal array index
     * @return a new stackless failure with the prepended segment
     * @throws NullPointerException if {@code nameOrIndex} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JsonDecodeException within(@NotNull final String nameOrIndex) {
        Objects.requireNonNull(nameOrIndex, "nameOrIndex");
        return new JsonDecodeException(this.reason, this.baseSegments, new Prefix(nameOrIndex, this.prefix));
    }

    /**
     * Replaces the persistent prefix chain with a flat serialization form.
     *
     * <p>Java serialization traverses object fields recursively. Flattening keeps serialization stack-safe for paths
     * accumulated while unwinding deeply nested values.
     *
     * @return the flat serialization form
     */
    @Serial
    @NotNull
    private Object writeReplace() {
        return new SerializationProxy(this.reason, this.path().segments().toArray(String[]::new));
    }

    /**
     * Returns the reason followed by the encoded path when it is not the root.
     *
     * @return the complete stable failure message
     */
    @NotNull
    @Override
    public String getMessage() {
        final JsonPointer path = this.path();
        return path.isRoot() ? this.reason : this.reason + " at " + path;
    }

    /**
     * Carries the exception's flattened state through Java serialization.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SerializationProxy implements Serializable {

        /**
         * Serialization id for the stable flattened shape.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Human-readable mismatch independent of its location.
         */
        @NotNull
        private final String reason;

        /**
         * Full path segments in outermost-first order.
         */
        @NotNull
        private final String @NotNull [] segments;

        /**
         * Captures the exception state in an array that serialization can traverse without a deep call chain.
         *
         * @param reason the non-null mismatch explanation
         * @param segments the non-null full path segments
         * @throws NullPointerException if {@code reason} or {@code segments} is {@code null}
         */
        private SerializationProxy(@NotNull final String reason, @NotNull final String @NotNull [] segments) {
            this.reason = Objects.requireNonNull(reason, "reason");
            this.segments = Objects.requireNonNull(segments, "segments").clone();
        }

        /**
         * Reconstitutes a stackless decode failure from the flattened serialized state.
         *
         * @return the equivalent decode failure
         */
        @Serial
        @NotNull
        private Object readResolve() {
            return new JsonDecodeException(this.reason, new JsonPointer(List.of(this.segments)));
        }
    }

    /**
     * Stores one immutable path prefix without copying the remainder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Prefix {

        /**
         * Segment prepended at this unwind level.
         */
        @NotNull
        private final String segment;

        /**
         * Next inner prefix in the persistent chain, or {@code null}.
         */
        @Nullable
        private final Prefix next;

        /**
         * Creates one persistent prefix node.
         *
         * @param segment the non-null surrounding segment
         * @param next the optional prior prefix
         */
        private Prefix(@NotNull final String segment, @Nullable final Prefix next) {
            this.segment = segment;
            this.next = next;
        }
    }
}

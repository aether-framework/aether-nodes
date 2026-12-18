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
package de.splatgames.aether.nodes.lsp.protocol.structure;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents one recursively widening LSP {@code SelectionRange}.
 *
 * <p>The required range may have an optional parent. JSON null and an absent parent both mean no parent. No containment
 * or endpoint-order validation is imposed. The depth and value hash are cached at construction.
 *
 * <h2>Thread safety and performance</h2>
 * Values are immutable and thread-safe. Construction is constant time. Equality, encoding, and decoding are iterative
 * and linear in depth, so deeply nested protocol values do not consume the Java call stack. Hashing, depth, and
 * descriptions are constant time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LspSelectionRange {

    /**
     * Iterative codec for recursive range chains.
     */
    @NotNull
    public static final JsonCodec<LspSelectionRange> CODEC = new Codec();

    /**
     * Range at this selection level.
     */
    @NotNull
    private final LspRange range;

    /**
     * Optional immediately wider selection range.
     */
    @Nullable
    private final LspSelectionRange parent;

    /**
     * Cached number of nodes in this chain.
     */
    private final int depth;

    /**
     * Cached component hash.
     */
    private final int hash;

    /**
     * Creates one immutable selection-range node.
     *
     * @param range range at this level
     * @param parent optional wider range
     * @throws NullPointerException if {@code range} is {@code null}
     */
    private LspSelectionRange(@NotNull final LspRange range, @Nullable final LspSelectionRange parent) {
        this.range = Objects.requireNonNull(range, "range");
        this.parent = parent;
        this.depth = parent == null ? 1 : parent.depth + 1;
        this.hash = 31 * range.hashCode() + Objects.hashCode(parent);
    }

    /**
     * Creates one selection-range node.
     *
     * @param range range at this level
     * @param parent optional wider range
     * @return a new immutable node
     * @throws NullPointerException if {@code range} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static LspSelectionRange of(@NotNull final LspRange range,
            @Nullable final LspSelectionRange parent) {
        return new LspSelectionRange(range, parent);
    }

    /**
     * Returns the range at this selection level.
     *
     * @return selection range
     */
    @NotNull
    @Contract(pure = true)
    public LspRange range() {
        return this.range;
    }

    /**
     * Returns the immediately wider selection range.
     *
     * @return parent range, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public LspSelectionRange parent() {
        return this.parent;
    }

    /**
     * Returns the number of nodes from this range through its outermost parent.
     *
     * @return positive chain depth
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Compares complete chains iteratively, with cached hash and depth fast exits.
     *
     * @param other candidate value
     * @return {@code true} for equal range chains
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LspSelectionRange candidate)
                || this.depth != candidate.depth || this.hash != candidate.hash) {
            return false;
        }
        LspSelectionRange left = this;
        LspSelectionRange right = candidate;
        while (true) {
            if (left == right) {
                return true;
            }
            if (!left.range.equals(right.range)) {
                return false;
            }
            final LspSelectionRange leftParent = left.parent;
            final LspSelectionRange rightParent = right.parent;
            if (leftParent == null || rightParent == null) {
                return leftParent == rightParent;
            }
            if (leftParent.depth != rightParent.depth || leftParent.hash != rightParent.hash) {
                return false;
            }
            left = leftParent;
            right = rightParent;
        }
    }

    /**
     * Returns the eagerly cached chain hash.
     *
     * @return deterministic chain hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Reports only the current range and cached depth.
     *
     * @return bounded range summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspSelectionRange[range=" + this.range + ", depth=" + this.depth + ']';
    }

    /**
     * Encodes and decodes recursive range chains without recursion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Codec implements JsonCodec<LspSelectionRange> {

        /**
         * Encodes the outermost parent first and wraps inward iteratively.
         *
         * @param value selection range
         * @return recursive JSON object
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final LspSelectionRange value) {
            Objects.requireNonNull(value, "value");
            final List<LspSelectionRange> chain = new ArrayList<>(value.depth);
            for (LspSelectionRange cursor = value; cursor != null; cursor = cursor.parent) {
                chain.add(cursor);
            }
            JsonObject parent = null;
            for (int index = chain.size() - 1; index >= 0; index--) {
                final JsonObject.Builder builder = JsonObject.builder()
                        .put("range", chain.get(index).range, LspRange.CODEC);
                if (parent != null) {
                    builder.put("parent", parent);
                }
                parent = builder.build();
            }
            return Objects.requireNonNull(parent, "selection range chain");
        }

        /**
         * Walks recursive parent objects, preserving every nested path segment on failure.
         *
         * @param json candidate JSON value
         * @return decoded selection range
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if any nested shape is invalid
         */
        @NotNull
        @Override
        public LspSelectionRange decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            final List<LspRange> ranges = new ArrayList<>();
            JsonObject object = JsonFields.requireObject(json);
            int nesting = 0;
            while (true) {
                try {
                    ranges.add(JsonFields.require(object, "range", LspRange.CODEC));
                } catch (final JsonDecodeException failure) {
                    throw prefix(failure, nesting);
                }
                final JsonValue parent = object.find("parent");
                if (parent == null || parent == JsonNull.INSTANCE) {
                    break;
                }
                if (!(parent instanceof JsonObject parentObject)) {
                    throw prefix(new JsonDecodeException(
                            "expected an object, found " + Wire.kind(parent)).within("parent"), nesting);
                }
                object = parentObject;
                nesting++;
            }
            LspSelectionRange result = null;
            for (int index = ranges.size() - 1; index >= 0; index--) {
                result = new LspSelectionRange(ranges.get(index), result);
            }
            return Objects.requireNonNull(result, "decoded selection range");
        }

        /**
         * Returns the public codec field name.
         *
         * @return stable codec display name
         */
        @NotNull
        @Override
        public String toString() {
            return "LspSelectionRange.CODEC";
        }

        /**
         * Prefixes a nested decoding failure with every traversed parent segment.
         *
         * @param failure local failure
         * @param nesting number of containing parent members
         * @return prefixed failure
         */
        @NotNull
        private static JsonDecodeException prefix(@NotNull final JsonDecodeException failure,
                @Range(from = 0, to = Integer.MAX_VALUE) final int nesting) {
            JsonDecodeException result = failure;
            for (int index = 0; index < nesting; index++) {
                result = result.within("parent");
            }
            return result;
        }
    }
}

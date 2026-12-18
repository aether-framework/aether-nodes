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
package de.splatgames.aether.nodes.lsp.protocol.semantic;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Stores the flat unsigned-integer data of an LSP {@code SemanticTokens} result without boxing.
 *
 * <p>Each token occupies five integers: delta line, delta start, length, token-type index, and modifier bit set. Data
 * length must therefore be a multiple of five and every element is an LSP {@code uinteger}. The optional result id is
 * omitted when Java null. Arrays are copied in and out. The codec's streaming path writes primitive integers directly;
 * decode failures retain the exact {@code /data/index} path.
 *
 * <h2>Thread safety and performance</h2>
 * Values are immutable and thread-safe. Construction, equality, hashing, encoding, and decoding are linear in data
 * length. The description reports only result id and token count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LspSemanticTokens {

    /**
     * Codec with a primitive-array streaming write path.
     */
    @NotNull
    public static final JsonCodec<LspSemanticTokens> CODEC = new Codec();

    /**
     * Optional result identifier.
     */
    @Nullable
    private final String resultId;

    /**
     * Owned non-negative flat token data with length divisible by five.
     */
    @NotNull
    private final int @NotNull [] data;

    /**
     * Validates and copies one semantic-token result.
     *
     * @param resultId optional result identifier
     * @param data source token data
     * @throws NullPointerException if {@code data} is {@code null}
     * @throws IllegalArgumentException if an element is negative or length is not a multiple of five
     */
    private LspSemanticTokens(@Nullable final String resultId, @NotNull final int @NotNull [] data) {
        Objects.requireNonNull(data, "data");
        for (int index = 0; index < data.length; index++) {
            if (data[index] < 0) {
                throw new IllegalArgumentException(
                        "data[" + index + "] must be non-negative: " + data[index]);
            }
        }
        if (data.length % 5 != 0) {
            throw new IllegalArgumentException("data length must be a multiple of 5: " + data.length);
        }
        this.resultId = resultId;
        this.data = data.clone();
    }

    /**
     * Creates an immutable semantic-token result from primitive data.
     *
     * @param resultId optional result identifier
     * @param data flat token data, five unsigned integers per token
     * @return a new independent token result
     * @throws NullPointerException if {@code data} is {@code null}
     * @throws IllegalArgumentException if an element is negative or length is not a multiple of five
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static LspSemanticTokens of(@Nullable final String resultId,
            @NotNull final int @NotNull [] data) {
        return new LspSemanticTokens(resultId, data);
    }

    /**
     * Returns the optional result identifier used for later deltas.
     *
     * @return result identifier, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String resultId() {
        return this.resultId;
    }

    /**
     * Returns an independent copy of the flat token data.
     *
     * @return copied primitive array
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public int @NotNull [] data() {
        return this.data.clone();
    }

    /**
     * Returns the number of primitive data elements, not the number of tokens.
     *
     * @return non-negative data length divisible by five
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.data.length;
    }

    /**
     * Returns one primitive data element.
     *
     * @param index index in {@code 0..size()-1}
     * @return non-negative data value
     * @throws IndexOutOfBoundsException if {@code index} is outside the data array
     */
    @Contract(pure = true)
    public int get(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        Objects.checkIndex(index, this.data.length);
        return this.data[index];
    }

    /**
     * Compares optional result id and every primitive data element.
     *
     * @param other candidate value
     * @return {@code true} for equal token results
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspSemanticTokens tokens
                && Objects.equals(this.resultId, tokens.resultId)
                && Arrays.equals(this.data, tokens.data);
    }

    /**
     * Hashes optional result id and primitive data with array value semantics.
     *
     * @return deterministic value hash
     */
    @Override
    public int hashCode() {
        return 31 * Objects.hashCode(this.resultId) + Arrays.hashCode(this.data);
    }

    /**
     * Reports result id and token count without rendering primitive data.
     *
     * @return bounded result summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspSemanticTokens[resultId=" + Texts.text(this.resultId) + ", tokens=" + this.data.length / 5 + ']';
    }

    /**
     * Implements tree and direct primitive streaming representations for semantic tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Codec implements JsonCodec<LspSemanticTokens> {

        /**
         * Encodes primitive data into a compact immutable JSON array.
         *
         * @param value semantic-token result
         * @return JSON object
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final LspSemanticTokens value) {
            Objects.requireNonNull(value, "value");
            final JsonObject.Builder builder = JsonObject.builder();
            if (value.resultId != null) {
                builder.put("resultId", value.resultId);
            }
            return builder.put("data", JsonArray.ofInts(value.data)).build();
        }

        /**
         * Decodes optional result id and validates every primitive data element before construction.
         *
         * @param json candidate JSON value
         * @return decoded semantic-token result
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the JSON shape, value, or data length is invalid
         */
        @NotNull
        @Override
        public LspSemanticTokens decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            final JsonObject object = JsonFields.requireObject(json);
            final String resultId = JsonFields.find(object, "resultId", JsonCodecs.STRING);
            final JsonValue dataValue = object.require("data");
            final int[] data;
            try {
                data = decodeData(dataValue);
            } catch (final JsonDecodeException failure) {
                throw failure.within("data");
            }
            return new LspSemanticTokens(resultId, data);
        }

        /**
         * Streams the primitive array without constructing boxed JSON number values.
         *
         * @param writer destination writer
         * @param value semantic-token result
         * @throws NullPointerException if {@code writer} or {@code value} is {@code null}
         * @throws IllegalStateException if the writer cannot accept a value
         */
        @Override
        public void write(@NotNull final JsonWriter writer, @NotNull final LspSemanticTokens value) {
            Objects.requireNonNull(writer, "writer");
            Objects.requireNonNull(value, "value");
            writer.beginObject();
            if (value.resultId != null) {
                writer.name("resultId").value(value.resultId);
            }
            writer.name("data").ints(value.data, 0, value.data.length).endObject();
        }

        /**
         * Returns the public codec field name.
         *
         * @return stable codec display name
         */
        @NotNull
        @Override
        public String toString() {
            return "LspSemanticTokens.CODEC";
        }

        /**
         * Decodes a primitive unsigned array and validates tuple length.
         *
         * @param value candidate data array
         * @return primitive values
         * @throws JsonDecodeException if shape, an element, or tuple length is invalid
         */
        private static int @NotNull [] decodeData(@NotNull final JsonValue value) {
            if (!(value instanceof JsonArray array)) {
                throw new JsonDecodeException("expected an array, found "
                        + de.splatgames.aether.nodes.lsp.protocol.internal.Wire.kind(value));
            }
            final int[] data = new int[array.size()];
            for (int index = 0; index < data.length; index++) {
                try {
                    data[index] = JsonCodecs.UINT.decode(array.get(index));
                } catch (final JsonDecodeException failure) {
                    throw failure.within(Integer.toString(index));
                }
            }
            if (data.length % 5 != 0) {
                throw new JsonDecodeException(
                        "expected a multiple of 5 integers, found " + data.length);
            }
            return data;
        }
    }
}

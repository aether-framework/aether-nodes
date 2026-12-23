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

package de.splatgames.aether.nodes.lsp.protocol.internal;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Shares total protocol-codec adapters, range checks, failure wording and deterministic raw-value hashes.
 *
 * <p>The kind wording duplicates {@code de.splatgames.aether.nodes.json.codec.DecodeFailures.kind}; the JSON helper is
 * package-private, and both copies must change together. All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Wire {

    /**
     * Codec that retains a raw JSON object while rejecting every other JSON shape.
     *
     * <p>Protocol structures use this shared codec for required raw object members so their shape and failure wording
     * remain identical.
     */
    @NotNull
    public static final JsonCodec<JsonObject> OBJECT_CODEC =
            Wire.codec("JsonObject", value -> value, JsonFields::requireObject);

    /**
     * Prevents construction of the protocol wire namespace.
     */
    private Wire() {
    }

    /**
     * Encodes one protocol value into an immutable JSON value.
     *
     * @param <T> the Java value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Encoder<T> {

        /**
         * Encodes one non-null value.
         *
         * @param value the Java value
         * @return the immutable JSON representation
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        JsonValue encode(@NotNull final T value);
    }

    /**
     * Decodes one protocol value from an immutable JSON value.
     *
     * @param <T> the Java value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Decoder<T> {

        /**
         * Decodes one JSON representation.
         *
         * @param json the candidate JSON value
         * @return the decoded Java value
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the value has the wrong protocol shape
         */
        @NotNull
        T decode(@NotNull final JsonValue json);
    }

    /**
     * Creates a named immutable codec from separate stateless operations.
     *
     * @param <T> the Java value type
     * @param name the public protocol type name used by {@link Object#toString()}
     * @param encoder the encoding operation
     * @param decoder the decoding operation
     * @return a new codec rejecting Java nulls and null operation results
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <T> JsonCodec<T> codec(@NotNull final String name,
            @NotNull final Encoder<T> encoder,
            @NotNull final Decoder<T> decoder) {
        return new WireCodec<>(
                Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(encoder, "encoder"),
                Objects.requireNonNull(decoder, "decoder"));
    }

    /**
     * Decodes an exact integer and checks a caller-supplied closed range.
     *
     * @param json the candidate JSON value
     * @param min the inclusive lower bound
     * @param max the inclusive upper bound
     * @param label the noun used in a range failure
     * @return the decoded integer
     * @throws NullPointerException if {@code json} or {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code min} is greater than {@code max}
     * @throws JsonDecodeException if the value is not an exact integer in the range
     */
    public static int intIn(@NotNull final JsonValue json,
            final int min,
            final int max,
            @NotNull final String label) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(label, "label");
        if (min > max) {
            throw new IllegalArgumentException("min must not exceed max: " + min + " > " + max);
        }
        final int value = JsonCodecs.INT.decode(json);
        if (value < min || value > max) {
            throw new JsonDecodeException(
                    "expected a " + label + " in [" + min + ", " + max + "], found " + json);
        }
        return value;
    }

    /**
     * Decodes an optional exact integer member inside a closed range.
     *
     * @param object the source object
     * @param name the exact member name
     * @param min the inclusive lower bound
     * @param max the inclusive upper bound
     * @param label the noun used in a range failure
     * @return the decoded value, or {@code null} when absent or JSON null
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code min} is greater than {@code max}
     * @throws JsonDecodeException if a present value is invalid
     */
    @Nullable
    public static Integer findIntIn(@NotNull final JsonObject object,
            @NotNull final String name,
            final int min,
            final int max,
            @NotNull final String label) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(label, "label");
        final JsonValue value = object.find(name);
        if (value == null || value == JsonNull.INSTANCE) {
            return null;
        }
        try {
            return intIn(value, min, max, label);
        } catch (final JsonDecodeException failure) {
            throw failure.within(name);
        }
    }

    /**
     * Decodes a required exact integer member inside a closed range.
     *
     * @param object the source object
     * @param name the exact member name
     * @param min the inclusive lower bound
     * @param max the inclusive upper bound
     * @param label the noun used in a range failure
     * @return the decoded integer
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code min} is greater than {@code max}
     * @throws JsonDecodeException if the member is absent or invalid
     */
    public static int requireIntIn(@NotNull final JsonObject object,
            @NotNull final String name,
            final int min,
            final int max,
            @NotNull final String label) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(label, "label");
        final JsonValue value = object.require(name);
        try {
            return intIn(value, min, max, label);
        } catch (final JsonDecodeException failure) {
            throw failure.within(name);
        }
    }

    /**
     * Decodes an optional member that may be a signed integer or a string.
     *
     * @param object the source object
     * @param name the exact member name
     * @return string content, decimal integer text, or {@code null} when absent or JSON null
     * @throws NullPointerException if an argument is {@code null}
     * @throws JsonDecodeException if a present value is neither a string nor an exact signed integer
     */
    @Nullable
    public static String findIntegerOrString(@NotNull final JsonObject object,
            @NotNull final String name) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        final JsonValue value = object.find(name);
        if (value == null || value == JsonNull.INSTANCE) {
            return null;
        }
        if (value instanceof JsonString string) {
            return string.value();
        }
        if (value instanceof JsonNumber) {
            try {
                return Integer.toString(JsonCodecs.INT.decode(value));
            } catch (final JsonDecodeException failure) {
                throw failure.within(name);
            }
        }
        throw new JsonDecodeException(
                "expected an integer or a string, found " + kind(value)).within(name);
    }

    /**
     * Copies an object with one member set.
     *
     * <p>Every other member keeps its value and its place, also when this server does not know it. That is what the
     * protocol asks of the answer to a resolve request.
     *
     * @param object the source object
     * @param name the exact member name
     * @param value the new value; it replaces a present member in place and is otherwise added at the end
     * @return a new object
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static JsonObject withMember(@NotNull final JsonObject object, @NotNull final String name,
                                        @NotNull final JsonValue value) {
        final Map<String, JsonValue> members = new LinkedHashMap<>(
                Objects.requireNonNull(object, "object").members());
        members.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(value, "value"));
        final JsonObject.Builder result = JsonObject.builder();
        members.forEach(result::put);
        return result.build();
    }

    /**
     * Computes a deterministic hash for an arbitrary optional JSON value.
     *
     * @param value the optional immutable JSON value
     * @return zero for Java null, stable constants for JSON null and booleans, otherwise the value hash
     */
    public static int hash(@Nullable final JsonValue value) {
        if (value == null) {
            return 0;
        }
        if (value == JsonNull.INSTANCE) {
            return 0x6e756c6c;
        }
        if (value instanceof JsonBoolean bool) {
            return Boolean.hashCode(bool.value());
        }
        return value.hashCode();
    }

    /**
     * Names a JSON value kind using the JSON codec failure vocabulary.
     *
     * @param value the JSON value
     * @return one of {@code an object}, {@code an array}, {@code a string}, {@code a number}, {@code a boolean}, or
     *         {@code null}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String kind(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case JsonObject ignored -> "an object";
            case JsonArray ignored -> "an array";
            case JsonString ignored -> "a string";
            case JsonNumber ignored -> "a number";
            case JsonBoolean ignored -> "a boolean";
            case JsonNull ignored -> "null";
        };
    }

    /**
     * Implements the common null and display contract once for every protocol codec.
     *
     * @param <T> the Java value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WireCodec<T> implements JsonCodec<T> {

        /**
         * Stable public codec display name without the suffix.
         */
        @NotNull
        private final String name;

        /**
         * Stateless encoding operation.
         */
        @NotNull
        private final Encoder<T> encoder;

        /**
         * Stateless decoding operation.
         */
        @NotNull
        private final Decoder<T> decoder;

        /**
         * Retains validated codec operations.
         *
         * @param name the protocol type name
         * @param encoder the encoding operation
         * @param decoder the decoding operation
         */
        private WireCodec(@NotNull final String name,
                @NotNull final Encoder<T> encoder,
                @NotNull final Decoder<T> decoder) {
            this.name = name;
            this.encoder = encoder;
            this.decoder = decoder;
        }

        /**
         * Encodes through the retained operation and rejects a broken null result.
         *
         * @param value the Java value
         * @return the immutable JSON representation
         * @throws NullPointerException if {@code value} or the operation result is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final T value) {
            Objects.requireNonNull(value, "value");
            return Objects.requireNonNull(this.encoder.encode(value), "encode returned null");
        }

        /**
         * Decodes through the retained operation and rejects a broken null result.
         *
         * @param json the candidate JSON value
         * @return the decoded Java value
         * @throws NullPointerException if {@code json} or the operation result is {@code null}
         * @throws JsonDecodeException if the value has the wrong protocol shape
         */
        @NotNull
        @Override
        public T decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            return Objects.requireNonNull(this.decoder.decode(json), "decode returned null");
        }

        /**
         * Returns the public field-style codec name.
         *
         * @return the protocol type name followed by {@code .CODEC}
         */
        @NotNull
        @Override
        public String toString() {
            return this.name + ".CODEC";
        }
    }
}

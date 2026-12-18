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

import de.splatgames.aether.nodes.json.DuplicateKeyPolicy;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Decodes required and optional object members while composing relative failure paths.
 *
 * <h2>Usage</h2>
 * A hand-written record codec combines object building, enum mapping, defaults, and optional-member omission:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=recordCodec :
 * final JsonCodec<Level> levels = JsonCodecs.stringEnum(Level.class,
 *         level -> level.name().toLowerCase(Locale.ROOT));
 * final JsonCodec<Task> tasks = new JsonCodec<>() {
 *     @NotNull
 *     @Override
 *     public JsonValue encode(@NotNull final Task value) {
 *         Objects.requireNonNull(value, "value");
 *         return JsonObject.builder()
 *                 .put("title", value.title())
 *                 .put("level", value.level(), levels)
 *                 .putIfNotNull("owner", value.owner(), JsonCodecs.STRING)
 *                 .build();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Task decode(@NotNull final JsonValue json) {
 *         Objects.requireNonNull(json, "json");
 *         final JsonObject object = JsonFields.requireObject(json);
 *         return new Task(
 *                 JsonFields.require(object, "title", JsonCodecs.STRING),
 *                 JsonFields.findOr(object, "level", levels, Level.LOW),
 *                 JsonFields.find(object, "owner", JsonCodecs.STRING));
 *     }
 * };
 * final Task task = tasks.decode(Json.parse("{\"title\":\"ship\",\"owner\":null,\"extra\":1}"));
 * return task + " -> " + tasks.encode(task).toJson();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Each nesting layer prepends exactly one member or array segment:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fieldFailure :
 * final JsonCodec<Level> levels = JsonCodecs.stringEnum(Level.class,
 *         level -> level.name().toLowerCase(Locale.ROOT));
 * final JsonObject object = JsonFields.requireObject(Json.parse("{\"levels\":[\"low\",\"urgent\"]}"));
 * try {
 *     return JsonFields.require(object, "levels", JsonCodecs.listOf(levels)).toString();
 * } catch (final JsonDecodeException failure) {
 *     return failure.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Missing, null, and extra members</h2>
 * {@link #require(JsonObject, String, JsonCodec)} distinguishes absence from a present JSON null and always asks the
 * codec to interpret a present value. {@link #find(JsonObject, String, JsonCodec)} returns Java {@code null} for
 * absence and also for JSON null unless the codec is the {@link JsonCodecs#RAW} constant itself. Raw identity is
 * deliberate: a wrapper around {@code RAW}, including a list codec, receives optional-null treatment at the member
 * boundary.
 * {@link #findOr(JsonObject, String, JsonCodec, Object)} substitutes its non-null fallback only in those cases; a
 * present value that fails decoding never falls back.
 *
 * <p>Members that a codec does not request are ignored, enabling forward-compatible readers. A {@link JsonObject}
 * cannot retain duplicate names: builders reject them, and readers either reject them or apply
 * {@link DuplicateKeyPolicy#LAST_WINS} before a codec sees the model. There is no strict unknown-member mode.
 *
 * <h2>Failures</h2>
 * A missing required name reports {@code missing required member} at that name. A nested
 * {@link JsonDecodeException} receives the member segment in constant time, preserving all inner array and object
 * segments. Other exceptions from a user codec propagate unchanged; user codecs validate input before invoking an
 * application constructor when constructor exceptions should not escape as framework decode failures. A protocol or
 * application boundary translates decode failures into its own invalid-input result.
 *
 * <h2>Thread safety and performance</h2>
 * Operations are stateless and thread-safe when their codec is thread-safe. Member lookup has expected constant cost,
 * followed by the codec's work; no cancellation overload is needed because the immutable object is already held by the
 * caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonCodecs
 * @see JsonObject.Builder
 */
public final class JsonFields {

    /**
     * Prevents construction of the member-decoding namespace.
     */
    private JsonFields() {
    }

    /**
     * Decodes a member that must be present.
     *
     * <p>A present JSON null is passed to {@code codec}; only absence reports {@code missing required member}. A codec
     * failure is returned with {@code name} prepended to its relative path.
     *
     * @param <T> the non-null Java result type
     * @param object the source object
     * @param name the exact decoded member name
     * @param codec the codec for the present value
     * @return the non-null decoded member
     * @throws NullPointerException if an argument is {@code null} or {@code codec} returns {@code null}
     * @throws JsonDecodeException if the member is absent or cannot be decoded
     */
    @NotNull
    public static <T> T require(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final JsonCodec<T> codec) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(codec, "codec");
        final JsonValue value = object.require(name);
        return decodeMember(value, name, codec);
    }

    /**
     * Decodes an optional member.
     *
     * <p>Absence returns Java {@code null}. A present JSON null also returns Java {@code null} unless {@code codec} is
     * the {@link JsonCodecs#RAW} constant by identity; that constant returns {@link JsonNull#INSTANCE}. A present
     * non-null value that fails decoding throws rather than returning {@code null}.
     *
     * @param <T> the non-null Java result type when present
     * @param object the source object
     * @param name the exact decoded member name
     * @param codec the codec for a present non-null value, or the raw constant for explicit null
     * @return the decoded value, {@link JsonNull#INSTANCE} through the raw codec, or Java {@code null} when absent
     * @throws NullPointerException if an argument is {@code null} or {@code codec} returns {@code null}
     * @throws JsonDecodeException if a value selected for decoding cannot be decoded
     */
    @Nullable
    public static <T> T find(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final JsonCodec<T> codec) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(codec, "codec");
        return findChecked(object, name, codec);
    }

    /**
     * Decodes an optional member or returns a non-null fallback.
     *
     * <p>The fallback is used only when {@link #find(JsonObject, String, JsonCodec)} would return Java {@code null}. A
     * present JSON null decoded through {@link JsonCodecs#RAW} remains {@link JsonNull#INSTANCE}; a present invalid
     * value throws instead of falling back.
     *
     * @param <T> the non-null Java result type
     * @param object the source object
     * @param name the exact decoded member name
     * @param codec the codec for a present non-null value, or the raw constant for explicit null
     * @param fallback the value returned for absence or optional JSON null
     * @return the decoded value or {@code fallback}
     * @throws NullPointerException if an argument is {@code null} or {@code codec} returns {@code null}
     * @throws JsonDecodeException if a value selected for decoding cannot be decoded
     */
    @NotNull
    public static <T> T findOr(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final JsonCodec<T> codec,
            @NotNull final T fallback) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(fallback, "fallback");
        final T value = findChecked(object, name, codec);
        return value == null ? fallback : value;
    }

    /**
     * Requires the root value of a record codec to be an object.
     *
     * @param value the candidate root value
     * @return {@code value} itself when it is an object
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws JsonDecodeException if {@code value} is not an object
     */
    @NotNull
    @Contract(pure = true)
    public static JsonObject requireObject(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof JsonObject object) {
            return object;
        }
        throw DecodeFailures.mismatch("an object", value);
    }

    /**
     * Looks up an optional member after public-argument validation.
     *
     * @param <T> the Java result type
     * @param object the validated source object
     * @param name the validated exact member name
     * @param codec the validated member codec
     * @return the decoded value, or Java {@code null} under optional-member rules
     * @throws NullPointerException if {@code codec} returns {@code null}
     * @throws JsonDecodeException if a selected value cannot be decoded
     */
    @Nullable
    @SuppressWarnings("ReferenceEquality")
    private static <T> T findChecked(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final JsonCodec<T> codec) {
        final JsonValue value = object.find(name);
        if (value == null || (value == JsonNull.INSTANCE && codec != JsonCodecs.RAW)) {
            return null;
        }
        return decodeMember(value, name, codec);
    }

    /**
     * Invokes one member codec, wraps only shape failures, and rejects a broken null result.
     *
     * @param <T> the Java result type
     * @param value the present JSON member value
     * @param name the surrounding object member name
     * @param codec the member codec
     * @return the non-null decoded value
     * @throws NullPointerException if {@code codec} returns {@code null}
     * @throws JsonDecodeException if the member cannot be decoded, with {@code name} prepended
     */
    @NotNull
    private static <T> T decodeMember(@NotNull final JsonValue value,
            @NotNull final String name,
            @NotNull final JsonCodec<T> codec) {
        final T decoded;
        try {
            decoded = codec.decode(value);
        } catch (final JsonDecodeException failure) {
            throw failure.within(name);
        }
        if (decoded == null) {
            throw new NullPointerException("codec returned null for member " + JsonEscapes.display(name));
        }
        return decoded;
    }
}

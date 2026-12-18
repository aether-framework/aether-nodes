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

import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Converts explicitly between one Java type and immutable JSON values.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pointCodec :
 * final JsonCodec<Point> codec = new JsonCodec<>() {
 *     @NotNull
 *     @Override
 *     public JsonValue encode(@NotNull final Point value) {
 *         Objects.requireNonNull(value, "value");
 *         return JsonObject.builder()
 *                 .put("x", value.x())
 *                 .put("y", value.y())
 *                 .build();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Point decode(@NotNull final JsonValue json) {
 *         Objects.requireNonNull(json, "json");
 *         if (!(json instanceof JsonObject object)) {
 *             throw new JsonDecodeException("expected an object");
 *         }
 *         return new Point(coordinate(object, "x"), coordinate(object, "y"));
 *     }
 *
 *     private int coordinate(@NotNull final JsonObject object, @NotNull final String name) {
 *         final JsonValue value = object.require(name);
 *         if (!(value instanceof JsonNumber number)) {
 *             throw new JsonDecodeException("expected a number").within(name);
 *         }
 *         try {
 *             return number.intValueExact();
 *         } catch (final ArithmeticException exception) {
 *             throw new JsonDecodeException("expected a 32-bit integer").within(name);
 *         }
 *     }
 * };
 * final Point point = codec.decode(codec.encode(new Point(2, 3)));
 * final JsonWriter writer = JsonWriter.compact();
 * codec.write(writer, point);
 * return point.x() + "," + point.y() + " -> " + writer.toJson();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Implementations are stateless or immutable and thread-safe. {@link #encode(Object)} never returns {@code null}.
 * {@link #decode(JsonValue)} accepts every JSON value and reports a mismatched kind, missing member, or out-of-range
 * number as {@link JsonDecodeException} with a path relative to its input; it throws no other exception for input
 * shape.
 *
 * <p>{@link #write(JsonWriter, Object)} may be overridden to stream a representation without building an intermediate
 * model. New interface operations are added only as default methods so existing codecs remain source-compatible.
 *
 * @param <T> the Java value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonPointer
 */
public interface JsonCodec<T> {

    /**
     * Encodes one non-null Java value.
     *
     * @param value the Java value
     * @return the immutable non-null JSON representation
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    JsonValue encode(@NotNull final T value);

    /**
     * Decodes one JSON representation.
     *
     * @param json the JSON value of any kind
     * @return the decoded non-null Java value
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws JsonDecodeException if the JSON shape or value cannot represent {@code T}
     */
    @NotNull
    T decode(@NotNull final JsonValue json);

    /**
     * Writes one Java value through the default tree representation.
     *
     * @param writer the destination writer in a state that accepts one value
     * @param value the non-null Java value
     * @throws NullPointerException if {@code writer} or {@code value} is {@code null}, or encoding returns null
     * @throws IllegalStateException if the writer does not currently accept a value
     */
    default void write(@NotNull final JsonWriter writer, @NotNull final T value) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(value, "value");
        writer.value(Objects.requireNonNull(this.encode(value), "encode returned null"));
    }
}

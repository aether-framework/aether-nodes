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

package de.splatgames.aether.nodes.examples.snippets.json;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Supplies complete explicit-codec and relative-failure examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CodecSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private CodecSnippets() {
    }

    /**
     * Implements a total immutable codec and uses its default streaming path.
     *
     * @return decoded coordinates and their encoded JSON
     */
    @NotNull
    public static String pointCodec() {
        // @formatter:off
        // @start region="pointCodec"
        final JsonCodec<Point> codec = new JsonCodec<>() {
            @NotNull
            @Override
            public JsonValue encode(@NotNull final Point value) {
                Objects.requireNonNull(value, "value");
                return JsonObject.builder()
                        .put("x", value.x())
                        .put("y", value.y())
                        .build();
            }

            @NotNull
            @Override
            public Point decode(@NotNull final JsonValue json) {
                Objects.requireNonNull(json, "json");
                if (!(json instanceof JsonObject object)) {
                    throw new JsonDecodeException("expected an object");
                }
                return new Point(coordinate(object, "x"), coordinate(object, "y"));
            }

            /**
             * Decodes one required exact coordinate.
             *
             * @param object source object
             * @param name coordinate member name
             * @return exact signed integer coordinate
             * @throws JsonDecodeException if the member is missing, has the wrong kind, or lies outside the int range
             */
            private int coordinate(@NotNull final JsonObject object, @NotNull final String name) {
                final JsonValue value = object.require(name);
                if (!(value instanceof JsonNumber number)) {
                    throw new JsonDecodeException("expected a number").within(name);
                }
                try {
                    return number.intValueExact();
                } catch (final ArithmeticException exception) {
                    throw new JsonDecodeException("expected a 32-bit integer").within(name);
                }
            }
        };
        final Point point = codec.decode(codec.encode(new Point(2, 3)));
        final JsonWriter writer = JsonWriter.compact();
        codec.write(writer, point);
        return point.x() + "," + point.y() + " -> " + writer.toJson();
        // @end
        // @formatter:on
    }

    /**
     * Accumulates an outer path while a stackless shape failure unwinds.
     *
     * @return the complete path-qualified failure message
     */
    @NotNull
    public static String decodeFailure() {
        // @formatter:off
        // @start region="decodeFailure"
        final JsonDecodeException failure = new JsonDecodeException("expected a number")
                .within("start")
                .within("range");
        return failure.getMessage();
        // @end
        // @formatter:on
    }

    /**
     * Composes the unsigned-integer codec over an immutable list.
     *
     * @return decoded values and their compact encoded JSON
     */
    @NotNull
    public static String listCodec() {
        // @formatter:off
        // @start region="listCodec"
        final JsonCodec<List<Integer>> codec = JsonCodecs.listOf(JsonCodecs.UINT);
        final List<Integer> values = codec.decode(Json.parse("[1, 2, 3]"));
        return values + " -> " + codec.encode(values).toJson();
        // @end
        // @formatter:on
    }

    /**
     * Shows the first failing array index on a composed list codec.
     *
     * @return the path-qualified unsigned-integer range failure
     */
    @NotNull
    public static String listFailure() {
        // @formatter:off
        // @start region="listFailure"
        try {
            JsonCodecs.listOf(JsonCodecs.UINT).decode(Json.parse("[0, -1]"));
            return "decoded";
        } catch (final JsonDecodeException failure) {
            return failure.getMessage();
        }
        // @end
        // @formatter:on
    }

    /**
     * Implements a record codec with a defaulted enum and omitted optional output member.
     *
     * @return decoded task and its compact encoded JSON
     */
    @NotNull
    public static String recordCodec() {
        // @formatter:off
        // @start region="recordCodec"
        final JsonCodec<Level> levels = JsonCodecs.stringEnum(Level.class,
                level -> level.name().toLowerCase(Locale.ROOT));
        final JsonCodec<Task> tasks = new JsonCodec<>() {
            @NotNull
            @Override
            public JsonValue encode(@NotNull final Task value) {
                Objects.requireNonNull(value, "value");
                return JsonObject.builder()
                        .put("title", value.title())
                        .put("level", value.level(), levels)
                        .putIfNotNull("owner", value.owner(), JsonCodecs.STRING)
                        .build();
            }

            @NotNull
            @Override
            public Task decode(@NotNull final JsonValue json) {
                Objects.requireNonNull(json, "json");
                final JsonObject object = JsonFields.requireObject(json);
                return new Task(
                        JsonFields.require(object, "title", JsonCodecs.STRING),
                        JsonFields.findOr(object, "level", levels, Level.LOW),
                        JsonFields.find(object, "owner", JsonCodecs.STRING));
            }
        };
        final Task task = tasks.decode(Json.parse("{\"title\":\"ship\",\"owner\":null,\"extra\":1}"));
        return task + " -> " + tasks.encode(task).toJson();
        // @end
        // @formatter:on
    }

    /**
     * Composes member and array paths through an enum list failure.
     *
     * @return the complete path-qualified unknown-enum failure
     */
    @NotNull
    public static String fieldFailure() {
        // @formatter:off
        // @start region="fieldFailure"
        final JsonCodec<Level> levels = JsonCodecs.stringEnum(Level.class,
                level -> level.name().toLowerCase(Locale.ROOT));
        final JsonObject object = JsonFields.requireObject(Json.parse("{\"levels\":[\"low\",\"urgent\"]}"));
        try {
            return JsonFields.require(object, "levels", JsonCodecs.listOf(levels)).toString();
        } catch (final JsonDecodeException failure) {
            return failure.getMessage();
        }
        // @end
        // @formatter:on
    }

    /**
     * Represents the immutable application value converted by the example codec.
     *
     * @param x horizontal coordinate
     * @param y vertical coordinate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Point(int x, int y) {
    }

    /**
     * Represents a task with a required title and level plus an optional owner.
     *
     * @param title required non-null task title
     * @param level required non-null priority level
     * @param owner optional owner name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Task(@NotNull String title, @NotNull Level level, @Nullable String owner) {

        /**
         * Rejects null required components while retaining a nullable owner.
         *
         * @throws NullPointerException if {@code title} or {@code level} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Task {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(level, "level");
        }
    }

    /**
     * Supplies the two task priority levels used by the record-codec examples.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Level {

        /**
         * Default task priority.
         */
        LOW,

        /**
         * Elevated task priority.
         */
        HIGH
    }
}

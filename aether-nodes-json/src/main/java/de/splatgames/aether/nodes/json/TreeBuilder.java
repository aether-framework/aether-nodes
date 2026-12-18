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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Materializes pull-reader tokens into immutable values with explicit container frames.
 *
 * <p>The object frame needs package-private ownership constructors and replacement semantics for last-wins duplicate
 * handling, neither of which belongs on the public builders. Input depth never consumes the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TreeBuilder {

    /**
     * Reader supplying one complete validated token stream.
     */
    @NotNull
    private final JsonReader reader;

    /**
     * Exact text retained by a possible failure result.
     */
    @NotNull
    private final String text;

    /**
     * Open materialization frames from outermost to innermost.
     */
    @NotNull
    private final List<Frame> frames = new ArrayList<>();

    /**
     * Completed top-level value, or {@code null} before one.
     */
    @Nullable
    private JsonValue root;

    /**
     * Creates one confined materialization pass.
     *
     * @param reader token source
     * @param text matching exact source text
     */
    private TreeBuilder(@NotNull final JsonReader reader, @NotNull final String text) {
        this.reader = reader;
        this.text = text;
    }

    /**
     * Pulls the complete stream into one success or failure result.
     *
     * @param reader token source
     * @param text matching exact source text retained for exceptions
     * @return a success tree or the reader's first error
     * @throws NullPointerException if {@code reader} or {@code text} is {@code null}
     */
    @NotNull
    static JsonParseResult build(@NotNull final JsonReader reader, @NotNull final String text) {
        return new TreeBuilder(
                Objects.requireNonNull(reader, "reader"),
                Objects.requireNonNull(text, "text")).run();
    }

    /**
     * Executes the iterative token-to-tree state machine.
     *
     * @return the completed result
     * @throws IllegalStateException if the token stream ends without exactly one root value
     */
    @NotNull
    private JsonParseResult run() {
        while (true) {
            final JsonToken token = this.reader.next();
            switch (token) {
                case BEGIN_ARRAY -> this.frames.add(new ArrayFrame());
                case BEGIN_OBJECT -> this.frames.add(new ObjectFrame());
                case NAME -> ((ObjectFrame) this.frames.getLast()).name = this.reader.name();
                case STRING -> this.add(new JsonString(this.reader.stringValue()));
                case NUMBER -> this.add(this.reader.numberValue());
                case TRUE -> this.add(JsonBoolean.TRUE);
                case FALSE -> this.add(JsonBoolean.FALSE);
                case NULL -> this.add(JsonNull.INSTANCE);
                case END_ARRAY -> {
                    final ArrayFrame frame = (ArrayFrame) this.frames.removeLast();
                    this.add(new JsonArray(List.copyOf(frame.values)));
                }
                case END_OBJECT -> {
                    final ObjectFrame frame = (ObjectFrame) this.frames.removeLast();
                    this.add(new JsonObject(frame.members));
                }
                case END -> {
                    if (this.root == null) {
                        throw new IllegalStateException("the JSON reader ended without a root value");
                    }
                    return JsonParseResult.success(this.root);
                }
                case ERROR -> {
                    return JsonParseResult.failure(
                            Objects.requireNonNull(this.reader.error(), "reader error"),
                            this.text);
                }
            }
        }
    }

    /**
     * Adds a completed scalar or container to its parent or assigns the root.
     *
     * @param value the non-null completed value
     * @throws IllegalStateException if the token stream has more than one root or an unnamed object value
     */
    private void add(@NotNull final JsonValue value) {
        if (this.frames.isEmpty()) {
            if (this.root != null) {
                throw new IllegalStateException("the JSON reader produced more than one root value");
            }
            this.root = value;
            return;
        }
        final Frame frame = this.frames.getLast();
        if (frame instanceof ArrayFrame array) {
            array.values.add(value);
        } else {
            final ObjectFrame object = (ObjectFrame) frame;
            if (object.name == null) {
                throw new IllegalStateException("the JSON reader produced an object value without a member name");
            }
            object.members.put(object.name, value);
            object.name = null;
        }
    }

    /**
     * Marks either kind of mutable open-container frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Frame {
    }

    /**
     * Accumulates ordered array children until the closing token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArrayFrame implements Frame {

        /**
         * Children in token order.
         */
        @NotNull
        private final List<JsonValue> values = new ArrayList<>();

        /**
         * Creates an empty array frame.
         */
        private ArrayFrame() {
        }
    }

    /**
     * Accumulates insertion-ordered object members and the current pending name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ObjectFrame implements Frame {

        /**
         * Members in first-name occurrence order.
         */
        @NotNull
        private final LinkedHashMap<String, JsonValue> members = new LinkedHashMap<>();

        /**
         * Name supplied by the latest NAME token, or {@code null}.
         */
        @Nullable
        private String name;

        /**
         * Creates an empty object frame.
         */
        private ObjectFrame() {
        }
    }
}

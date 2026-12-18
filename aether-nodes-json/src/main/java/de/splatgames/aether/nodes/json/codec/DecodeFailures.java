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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Centralizes the bounded, kind-aware wording used by built-in decode failures.
 *
 * <p>The helper keeps mismatch messages identical across scalar codecs, collection codecs, and member access while
 * preventing caller-controlled number text from making exception messages unbounded. The matching copy in
 * {@code de.splatgames.aether.nodes.lsp.protocol.internal.Wire#kind(JsonValue)} uses the same vocabulary because that
 * protocol helper cannot access this package-private type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DecodeFailures {

    /**
     * Prevents construction of the message helper.
     */
    private DecodeFailures() {
    }

    /**
     * Returns the article-qualified JSON kind of a non-null value.
     *
     * @param value the value whose closed-hierarchy kind is described
     * @return {@code an object}, {@code an array}, {@code a string}, {@code a number}, {@code a boolean}, or
     *         {@code null}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String kind(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case JsonObject _ -> "an object";
            case JsonArray _ -> "an array";
            case JsonString _ -> "a string";
            case JsonNumber _ -> "a number";
            case JsonBoolean _ -> "a boolean";
            case JsonNull _ -> "null";
        };
    }

    /**
     * Creates a root-relative mismatch using the shared JSON-kind vocabulary.
     *
     * @param expected the article-qualified expected kind or value category
     * @param found the value whose actual kind is reported
     * @return a new stackless root-relative failure
     * @throws NullPointerException if {@code expected} or {@code found} is {@code null}
     */
    @NotNull
    static JsonDecodeException mismatch(@NotNull final String expected, @NotNull final JsonValue found) {
        Objects.requireNonNull(expected, "expected");
        return new JsonDecodeException("expected " + expected + ", found " + kind(found));
    }

    /**
     * Creates a root-relative mismatch using caller-bounded display text.
     *
     * @param expected the article-qualified expected kind or value category
     * @param shown the bounded actual value representation
     * @return a new stackless root-relative failure
     * @throws NullPointerException if {@code expected} or {@code shown} is {@code null}
     */
    @NotNull
    static JsonDecodeException unexpected(@NotNull final String expected, @NotNull final String shown) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(shown, "shown");
        return new JsonDecodeException("expected " + expected + ", found " + shown);
    }

    /**
     * Bounds an exact number lexeme for inclusion in a failure message.
     *
     * @param number the number whose retained spelling is shown
     * @return the complete lexeme when it fits, otherwise a 64-unit surrogate-safe prefix form
     * @throws NullPointerException if {@code number} is {@code null}
     */
    @NotNull
    static String shown(@NotNull final JsonNumber number) {
        Objects.requireNonNull(number, "number");
        return JsonEscapes.truncate(number.lexeme(), 64);
    }
}

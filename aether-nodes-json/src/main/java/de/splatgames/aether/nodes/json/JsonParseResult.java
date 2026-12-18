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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries either one parsed JSON value or the first reading error.
 *
 * <p>Exactly one of {@link #value()} and {@link #error()} is non-null. Reading malformed content creates a failure
 * value;
 * only {@link #valueOrThrow()} converts it to a fresh stack-capturing {@link JsonSyntaxException}. The immutable result
 * is
 * thread-safe and intentionally uses identity equality as an operation result carrier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Json#read(String)
 */
public final class JsonParseResult {

    /**
     * Parsed root value, or {@code null} on failure.
     */
    @Nullable
    private final JsonValue value;

    /**
     * First read error, or {@code null} on success.
     */
    @Nullable
    private final JsonError error;

    /**
     * Failure text retained only for exception source location.
     */
    @Nullable
    private final String text;

    /**
     * Creates one validated disjoint result.
     *
     * @param value optional success value
     * @param error optional failure error
     * @param text optional failure text
     * @throws IllegalArgumentException if success and failure state are not exclusive
     */
    private JsonParseResult(@Nullable final JsonValue value,
            @Nullable final JsonError error,
            @Nullable final String text) {
        if ((value == null) == (error == null) || (error == null) != (text == null)) {
            throw new IllegalArgumentException("a JSON parse result must contain exactly one success or failure");
        }
        this.value = value;
        this.error = error;
        this.text = text;
    }

    /**
     * Creates one successful result.
     *
     * @param value the parsed root value
     * @return a new success result
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static JsonParseResult success(@NotNull final JsonValue value) {
        return new JsonParseResult(Objects.requireNonNull(value, "value"), null, null);
    }

    /**
     * Creates one failed result and retains its decoded source text.
     *
     * @param error the first reading error
     * @param text the exact text or decoded prefix used for source location
     * @return a new failure result
     * @throws NullPointerException if {@code error} or {@code text} is {@code null}
     */
    @NotNull
    static JsonParseResult failure(@NotNull final JsonError error, @NotNull final String text) {
        return new JsonParseResult(
                null,
                Objects.requireNonNull(error, "error"),
                Objects.requireNonNull(text, "text"));
    }

    /**
     * Returns the parsed value when successful.
     *
     * @return the immutable root value, or {@code null} on failure
     */
    @Nullable
    @Contract(pure = true)
    public JsonValue value() {
        return this.value;
    }

    /**
     * Returns the first read error when unsuccessful.
     *
     * @return the immutable error, or {@code null} on success
     */
    @Nullable
    @Contract(pure = true)
    public JsonError error() {
        return this.error;
    }

    /**
     * Reports whether a complete root value was read.
     *
     * @return {@code true} exactly when {@link #value()} is non-null
     */
    @Contract(pure = true)
    public boolean isSuccess() {
        return this.value != null;
    }

    /**
     * Returns the parsed value or converts the failure to a diagnostic exception.
     *
     * @return the immutable parsed value
     * @throws JsonSyntaxException if reading failed
     */
    @NotNull
    public JsonValue valueOrThrow() {
        if (this.value != null) {
            return this.value;
        }
        throw new JsonSyntaxException(this.error, this.text);
    }

    /**
     * Returns a bounded status description without printing the model.
     *
     * @return {@code JsonParseResult[success]} or the failed code and offset
     */
    @NotNull
    @Override
    public String toString() {
        return this.error == null
                ? "JsonParseResult[success]"
                : "JsonParseResult[" + this.error.code() + " at " + this.error.offset() + ']';
    }
}

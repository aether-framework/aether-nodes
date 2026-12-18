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

package de.splatgames.aether.nodes.json.rpc;

import de.splatgames.aether.nodes.json.JsonString;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies one JSON-RPC request and its corresponding response.
 *
 * <p>The permitted numeric and text forms preserve the JSON type as part of identity: {@code Numeric(7)} does not equal
 * {@code Text("7")}. Numeric ids accept every signed {@code long}; text ids accept every non-null string, including the
 * empty string. Both immutable implementations are thread-safe, and the permitted set is frozen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcRequest
 * @see RpcResponse
 */
public sealed interface RequestId permits RequestId.Numeric, RequestId.Text {

    /**
     * Creates a numeric request id.
     *
     * @param value the complete signed numeric id
     * @return a new numeric id
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Numeric of(final long value) {
        return new Numeric(value);
    }

    /**
     * Creates a text request id.
     *
     * @param value the exact id text, including an empty string
     * @return a new text id
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Text of(@NotNull final String value) {
        return new Text(Objects.requireNonNull(value, "value"));
    }

    /**
     * Stores a signed integer request id.
     *
     * @param value the complete signed numeric id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Numeric(long value) implements RequestId {

        /**
         * Returns the plain decimal JSON spelling.
         *
         * @return the signed decimal value without quotes
         */
        @NotNull
        @Override
        public String toString() {
            return Long.toString(this.value);
        }
    }

    /**
     * Stores an exact string request id.
     *
     * @param value the exact id text, including an empty string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Text(@NotNull String value) implements RequestId {

        /**
         * Rejects a Java-null text id.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns a bounded JSON string literal that preserves the id type.
         *
         * @return the quoted and escaped id text
         */
        @NotNull
        @Override
        public String toString() {
            return new JsonString(this.value).toString();
        }
    }
}

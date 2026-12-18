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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/**
 * Lets a request handler fail with one structured JSON-RPC error.
 *
 * <p>The eager exception message contains the code and a bounded JSON string form of the error message. Ordinary stack
 * traces are retained because handler failures need their invocation site. The immutable error state is safe to read
 * from multiple threads. Java serialization preserves the structured error by encoding its optional data as compact
 * JSON; causes remain subject to Java serialization's ordinary requirements.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcError
 */
public final class RpcException extends RuntimeException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Structured protocol failure retained for conversion to a response.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final RpcError error;

    /**
     * Creates an exception for an error without structured data.
     *
     * @param code the protocol or application error code
     * @param message the exact human-readable message
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public RpcException(final int code, @NotNull final String message) {
        this(RpcError.of(code, Objects.requireNonNull(message, "message")));
    }

    /**
     * Creates an exception without an underlying cause.
     *
     * @param error the structured error returned to the peer
     * @throws NullPointerException if {@code error} is {@code null}
     */
    public RpcException(@NotNull final RpcError error) {
        this(error, null);
    }

    /**
     * Creates an exception with an optional underlying handler failure.
     *
     * @param error the structured error returned to the peer
     * @param cause the underlying failure, or {@code null}
     * @throws NullPointerException if {@code error} is {@code null}
     */
    public RpcException(@NotNull final RpcError error, @Nullable final Throwable cause) {
        super(format(error), cause);
        this.error = Objects.requireNonNull(error, "error");
    }

    /**
     * Returns the structured error to place in a response.
     *
     * @return the immutable error supplied at construction
     */
    @NotNull
    public RpcError error() {
        return this.error;
    }

    /**
     * Replaces the non-serializable error model with its compact JSON representation.
     *
     * @return a serializable representation that preserves the structured error
     */
    @Serial
    @NotNull
    private Object writeReplace() {
        final JsonValue data = this.error.data();
        return new SerializationProxy(
                this.error.code(),
                this.error.message(),
                data == null ? null : Json.write(data),
                this.getCause());
    }

    /**
     * Builds the bounded eager exception message while validating the error.
     *
     * @param error the candidate structured error
     * @return the stable error prefix, code, and bounded message
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @NotNull
    private static String format(@NotNull final RpcError error) {
        final RpcError checked = Objects.requireNonNull(error, "error");
        return "JSON-RPC error " + checked.code() + ": " + new JsonString(checked.message());
    }

    /**
     * Carries the structured error through Java serialization without requiring JSON values to be serializable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SerializationProxy implements Serializable {

        /**
         * Serialization id for the stable exception representation.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Structured protocol or application error code.
         */
        private final int code;

        /**
         * Exact human-readable error message.
         */
        @NotNull
        private final String message;

        /**
         * Compact JSON data, or {@code null} when the error had no data member.
         */
        @Nullable
        private final String dataJson;

        /**
         * Original handler failure, or {@code null} when there was none.
         */
        @Nullable
        private final Throwable cause;

        /**
         * Captures one serializable error representation.
         *
         * @param code the protocol or application error code
         * @param message the exact human-readable error message
         * @param dataJson compact JSON data, or {@code null} when absent
         * @param cause the optional original handler failure
         * @throws NullPointerException if {@code message} is {@code null}
         */
        private SerializationProxy(final int code,
                @NotNull final String message,
                @Nullable final String dataJson,
                @Nullable final Throwable cause) {
            this.code = code;
            this.message = Objects.requireNonNull(message, "message");
            this.dataJson = dataJson;
            this.cause = cause;
        }

        /**
         * Reconstitutes an exception with the original structured error and cause.
         *
         * @return the equivalent exception
         */
        @Serial
        @NotNull
        private Object readResolve() {
            final JsonValue data = this.dataJson == null ? null : Json.parse(this.dataJson);
            return new RpcException(new RpcError(this.code, this.message, data), this.cause);
        }
    }
}

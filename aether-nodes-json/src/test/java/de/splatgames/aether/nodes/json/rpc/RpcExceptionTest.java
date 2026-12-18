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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies handler-facing structured JSON-RPC exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcExceptionTest {

    @Test
    @DisplayName("constructors retain structured errors, messages, and causes")
    void retainsErrorMessageAndCause() {
        final RpcException simple = new RpcException(RpcErrorCodes.METHOD_NOT_FOUND, "method not found");
        final RpcError error = new RpcError(7, "failure", null);
        final IllegalStateException cause = new IllegalStateException("cause");
        final RpcException caused = new RpcException(error, cause);

        assertAll(
                () -> assertThat(simple.error()).isEqualTo(RpcError.of(-32601, "method not found")),
                () -> assertThat(simple.getMessage())
                        .isEqualTo("JSON-RPC error -32601: \"method not found\""),
                () -> assertThat(caused.error()).isSameAs(error),
                () -> assertThat(caused.getCause()).isSameAs(cause),
                () -> assertThat(new RpcException(error).getCause()).isNull());
    }

    @Test
    @DisplayName("serialization preserves an error without data")
    void preservesErrorWithoutDataThroughSerialization() throws IOException, ClassNotFoundException {
        final RpcError error = new RpcError(7, "failure", null);
        final RpcException copy = roundTrip(new RpcException(error, new IllegalStateException("cause")));

        assertAll(
                () -> assertThat(copy.error()).isEqualTo(error),
                () -> assertThat(copy.getMessage()).isEqualTo("JSON-RPC error 7: \"failure\""),
                () -> assertThat(copy.getCause()).isInstanceOf(IllegalStateException.class).hasMessage("cause"));
    }

    @Test
    @DisplayName("serialization preserves structured error data")
    void preservesStructuredDataThroughSerialization() throws IOException, ClassNotFoundException {
        final RpcError error = new RpcError(7, "failure", Json.parse("{\"detail\":[null,1]}"));
        final RpcException copy = roundTrip(new RpcException(error));

        assertThat(copy.error()).isEqualTo(error);
    }

    @Test
    @DisplayName("constructors reject null required values")
    void rejectsNulls() {
        assertAll(
                () -> assertThatThrownBy(() -> new RpcException(1, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> new RpcException((RpcError) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("error"),
                () -> assertThatThrownBy(() -> new RpcException(null, new RuntimeException()))
                        .isInstanceOf(NullPointerException.class).hasMessage("error"));
    }

    /**
     * Serializes and restores an exception through standard Java object streams.
     *
     * @param original the exception to serialize
     * @return the equivalent restored exception
     * @throws IOException if writing or reading the serialized form fails
     * @throws ClassNotFoundException if the serialized exception class is unavailable
     */
    @NotNull
    private static RpcException roundTrip(@NotNull final RpcException original)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (final ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(Objects.requireNonNull(original, "original"));
        }
        try (final ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (RpcException) input.readObject();
        }
    }
}

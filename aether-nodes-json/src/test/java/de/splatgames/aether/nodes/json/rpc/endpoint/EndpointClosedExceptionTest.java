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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the endpoint-closure exception's stackless and serializable reason contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EndpointClosedExceptionTest {

    @Test
    @DisplayName("the exception is stackless and exposes its exact termination reason")
    void isStackless() {
        final EndpointClosedException exception = new EndpointClosedException(TerminationReason.PEER_CLOSED);

        assertAll(
                () -> assertThat(exception.reason()).isSameAs(TerminationReason.PEER_CLOSED),
                () -> assertThat(exception.getMessage()).isEqualTo("endpoint closed: PEER_CLOSED"),
                () -> assertThat(exception.getStackTrace()).isEmpty(),
                () -> assertThat(exception.getCause()).isNull());
    }

    @Test
    @DisplayName("Java serialization preserves the enum reason")
    void serializesReason() throws Exception {
        final EndpointClosedException original = new EndpointClosedException(TerminationReason.TRANSPORT_FAILED);
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(original);
        }

        final EndpointClosedException restored;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            restored = (EndpointClosedException) input.readObject();
        }

        assertAll(
                () -> assertThat(restored.reason()).isSameAs(TerminationReason.TRANSPORT_FAILED),
                () -> assertThat(restored.getMessage()).isEqualTo("endpoint closed: TRANSPORT_FAILED"));
    }

    @Test
    @DisplayName("a closure exception requires a reason")
    void rejectsNullReason() {
        assertThatThrownBy(() -> new EndpointClosedException(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("reason");
    }
}

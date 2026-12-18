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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies valid and invalid JSON-RPC decoding outcomes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodedMessageTest {

    @Test
    @DisplayName("valid results expose no reply")
    void validResultsExposeNoReply() {
        final RpcNotification notification = new RpcNotification("exit", null);
        final DecodedMessage decoded = DecodedMessage.valid(notification);

        assertAll(
                () -> assertThat(decoded.isValid()).isTrue(),
                () -> assertThat(decoded.message()).isSameAs(notification),
                () -> assertThat(decoded.error()).isNull(),
                () -> assertThat(decoded.reply()).isNull());
    }

    @Test
    @DisplayName("invalid request-shaped results build the specified error reply")
    void invalidRequestBuildsReply() {
        final RequestId id = RequestId.of(7);
        final RpcError error = RpcError.of(RpcErrorCodes.INVALID_REQUEST, "bad request");
        final DecodedMessage decoded = DecodedMessage.invalid(id, error, true);
        final DecodedMessage unknownId = DecodedMessage.invalid(null, error, true);

        assertAll(
                () -> assertThat(decoded.isValid()).isFalse(),
                () -> assertThat(decoded.reply()).isEqualTo(RpcResponse.ofError(id, error)),
                () -> assertThat(unknownId.reply()).isEqualTo(RpcResponse.ofError(null, error)),
                () -> assertThat(DecodedMessage.invalid(id, error, false).reply()).isNull());
    }

    @Test
    @DisplayName("outcomes reject mixed or incomplete states")
    void rejectsInvalidStates() {
        final RpcNotification message = new RpcNotification("m", null);
        final RpcError error = RpcError.of(1, "x");
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DecodedMessage(null, null, null, false))
                        .withMessageContaining("exactly one"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DecodedMessage(message, null, error, false))
                        .withMessageContaining("exactly one"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DecodedMessage(message, RequestId.of(1), null, false))
                        .withMessageContaining("valid message"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DecodedMessage(message, null, null, true))
                        .withMessageContaining("valid message"),
                () -> assertThatThrownBy(() -> DecodedMessage.valid(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> DecodedMessage.invalid(null, null, true))
                        .isInstanceOf(NullPointerException.class).hasMessage("error"));
    }
}

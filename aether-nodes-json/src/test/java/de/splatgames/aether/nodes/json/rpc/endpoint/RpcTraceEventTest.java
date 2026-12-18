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

import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies trace-event alternatives, deterministic hashing, and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcTraceEventTest {

    @Test
    @DisplayName("ordinary and problem events retain every component")
    void retainsComponents() {
        final RpcNotification message = new RpcNotification("ready", null);
        final RpcTraceEvent ordinary = new RpcTraceEvent(
                RpcTraceEvent.Direction.IN, message, 57, 10L, null, null);
        final RpcTraceEvent problem = new RpcTraceEvent(
                RpcTraceEvent.Direction.OUT,
                message,
                57,
                11L,
                RpcCodes.UNKNOWN_RESPONSE_ID,
                "response for unknown request id 9");

        assertAll(
                () -> assertThat(ordinary.toString())
                        .isEqualTo("RpcTraceEvent[IN, 57 bytes, RpcNotification[method=\"ready\", params=absent]]"),
                () -> assertThat(problem.toString()).contains(
                        "problem=AN0945 response for unknown request id 9"),
                () -> assertThat(problem.direction()).isSameAs(RpcTraceEvent.Direction.OUT),
                () -> assertThat(problem.message()).isSameAs(message),
                () -> assertThat(problem.bytes()).isEqualTo(57),
                () -> assertThat(problem.nanoTime()).isEqualTo(11L));
    }

    @Test
    @DisplayName("hashing uses direction ordinals and diagnostic ids")
    void hashesDeterministically() {
        final RpcTraceEvent event = new RpcTraceEvent(
                RpcTraceEvent.Direction.IN,
                null,
                7,
                11L,
                RpcCodes.UNKNOWN_RESPONSE_ID,
                "x");
        final RpcTraceEvent equal = new RpcTraceEvent(
                RpcTraceEvent.Direction.IN,
                null,
                7,
                11L,
                RpcCodes.UNKNOWN_RESPONSE_ID,
                "x");

        assertAll(
                () -> assertThat(event).isEqualTo(equal),
                () -> assertThat(event.hashCode()).isEqualTo(-794_681_205));
    }

    @Test
    @DisplayName("invalid event alternatives and negative byte counts are rejected")
    void rejectsInvalidState() {
        final RpcNotification message = new RpcNotification("m", null);
        assertAll(
                () -> assertThatThrownBy(() -> new RpcTraceEvent(null, message, 0, 0, null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("direction"),
                () -> assertThatThrownBy(() -> new RpcTraceEvent(
                        RpcTraceEvent.Direction.IN, message, -1, 0, null, null))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("bytes"),
                () -> assertThatThrownBy(() -> new RpcTraceEvent(
                        RpcTraceEvent.Direction.IN, null, 0, 0, null, null))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("message or problem"),
                () -> assertThatThrownBy(() -> new RpcTraceEvent(
                        RpcTraceEvent.Direction.IN,
                        message,
                        0,
                        0,
                        RpcCodes.UNKNOWN_RESPONSE_ID,
                        null))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("present together"));
    }
}

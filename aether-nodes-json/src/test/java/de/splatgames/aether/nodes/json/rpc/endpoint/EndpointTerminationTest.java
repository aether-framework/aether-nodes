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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies termination validation, identity equality, deterministic hashing, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EndpointTerminationTest {

    @Test
    @DisplayName("cause equality is identity based while null-cause hashes use reason ordinals")
    void usesIdentityEqualityAndDeterministicHashing() {
        final IllegalStateException cause = new IllegalStateException("x");
        final EndpointTermination first = new EndpointTermination(TerminationReason.TRANSPORT_FAILED, cause);
        final EndpointTermination same = new EndpointTermination(TerminationReason.TRANSPORT_FAILED, cause);
        final EndpointTermination different = new EndpointTermination(
                TerminationReason.TRANSPORT_FAILED, new IllegalStateException("x"));
        final EndpointTermination peerClosed = new EndpointTermination(TerminationReason.PEER_CLOSED, null);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(peerClosed.hashCode()).isEqualTo(31),
                () -> assertThat(new EndpointTermination(TerminationReason.CLOSED_LOCALLY, null).hashCode())
                        .isNotEqualTo(peerClosed.hashCode()));
    }

    @Test
    @DisplayName("rendering names no cause and bounds long cause messages without splitting a surrogate")
    void rendersBoundedCause() {
        final EndpointTermination none = new EndpointTermination(TerminationReason.PEER_CLOSED, null);
        final String longMessage = "x".repeat(199) + "😀" + "tail";
        final EndpointTermination failed = new EndpointTermination(
                TerminationReason.FATAL_ERROR, new IllegalStateException(longMessage));

        assertAll(
                () -> assertThat(none.toString())
                        .isEqualTo("EndpointTermination[reason=PEER_CLOSED, cause=none]"),
                () -> assertThat(failed.toString()).startsWith(
                        "EndpointTermination[reason=FATAL_ERROR, cause=IllegalStateException: "),
                () -> assertThat(failed.toString()).endsWith("...]"));
    }

    @Test
    @DisplayName("a termination requires a reason")
    void rejectsNullReason() {
        assertThatThrownBy(() -> new EndpointTermination(null, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("reason");
    }
}

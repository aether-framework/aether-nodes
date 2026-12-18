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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable transport limits and every inclusive range boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TransportLimitsTest {

    @Test
    @DisplayName("defaults expose the documented literal bounds")
    void defaultsExposeLiteralBounds() {
        final TransportLimits limits = TransportLimits.defaults();
        assertAll(
                () -> assertThat(limits.maxMessageBytes()).isEqualTo(67_108_864),
                () -> assertThat(limits.maxHeaderLineBytes()).isEqualTo(8_192),
                () -> assertThat(limits.maxHeaders()).isEqualTo(32),
                () -> assertThat(limits.toString()).isEqualTo(
                        "TransportLimits[maxMessageBytes=67108864, maxHeaderLineBytes=8192, maxHeaders=32]"));
    }

    @Test
    @DisplayName("with methods accept both ends and leave the source unchanged")
    void copiesAtRangeEnds() {
        final TransportLimits defaults = TransportLimits.defaults();
        final TransportLimits minimums = defaults
                .withMaxMessageBytes(1)
                .withMaxHeaderLineBytes(32)
                .withMaxHeaders(1);
        final TransportLimits maximums = defaults
                .withMaxMessageBytes(Integer.MAX_VALUE)
                .withMaxHeaderLineBytes(1_048_576)
                .withMaxHeaders(1_024);

        assertAll(
                () -> assertThat(minimums.maxMessageBytes()).isEqualTo(1),
                () -> assertThat(minimums.maxHeaderLineBytes()).isEqualTo(32),
                () -> assertThat(minimums.maxHeaders()).isEqualTo(1),
                () -> assertThat(maximums.maxMessageBytes()).isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(maximums.maxHeaderLineBytes()).isEqualTo(1_048_576),
                () -> assertThat(maximums.maxHeaders()).isEqualTo(1_024),
                () -> assertThat(defaults.maxHeaders()).isEqualTo(32));
    }

    @Test
    @DisplayName("with methods reject values immediately outside every range")
    void rejectsOutsideRanges() {
        final TransportLimits limits = TransportLimits.defaults();
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxMessageBytes(0))
                        .withMessageContaining("maxMessageBytes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxHeaderLineBytes(31))
                        .withMessageContaining("[32, 1048576]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxHeaderLineBytes(1_048_577))
                        .withMessageContaining("maxHeaderLineBytes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxHeaders(0))
                        .withMessageContaining("maxHeaders"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> limits.withMaxHeaders(1_025))
                        .withMessageContaining("[1, 1024]"));
    }

    @Test
    @DisplayName("equality and hashes include all three bounds")
    void equalityAndHashIncludeBounds() {
        final TransportLimits first = TransportLimits.defaults().withMaxMessageBytes(10);
        final TransportLimits equal = TransportLimits.defaults().withMaxMessageBytes(10);
        final TransportLimits different = TransportLimits.defaults().withMaxHeaders(10);
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 1; value <= 100; value++) {
            hashes.add(TransportLimits.defaults().withMaxMessageBytes(value).hashCode());
        }
        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(different).isNotEqualTo(null).isNotEqualTo("limits"),
                () -> assertThat(hashes).hasSize(100));
    }
}

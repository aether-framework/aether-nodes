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

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed JSON-RPC request ids.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RequestIdTest {

    @Test
    @DisplayName("factories preserve numeric and text identity")
    void factoriesPreserveKindAndValue() {
        final RequestId.Numeric numeric = RequestId.of(7L);
        final RequestId.Text text = RequestId.of("7");

        assertAll(
                () -> assertThat(numeric.value()).isEqualTo(7L),
                () -> assertThat(text.value()).isEqualTo("7"),
                () -> assertThat(numeric).isNotEqualTo(text),
                () -> assertThat(numeric.toString()).isEqualTo("7"),
                () -> assertThat(text.toString()).isEqualTo("\"7\""),
                () -> assertThat(RequestId.of("").toString()).isEqualTo("\"\""));
    }

    @Test
    @DisplayName("text ids reject null")
    void textIdsRejectNull() {
        assertThatThrownBy(() -> RequestId.of((String) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
        assertThatThrownBy(() -> new RequestId.Text(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
    }

    @Test
    @DisplayName("common numeric and text ids retain distributed hashes")
    void hashesRemainDistributedAcrossKinds() {
        final Set<Integer> numericHashes = new HashSet<>();
        final Set<Integer> textHashes = new HashSet<>();
        for (int value = 0; value < 1_000; value++) {
            final RequestId.Numeric numeric = RequestId.of(value);
            final RequestId.Text text = RequestId.of(Integer.toString(value));
            numericHashes.add(numeric.hashCode());
            textHashes.add(text.hashCode());
            assertThat(numeric.hashCode()).isNotEqualTo(text.hashCode());
        }
        assertAll(
                () -> assertThat(numericHashes).hasSize(1_000),
                () -> assertThat(textHashes).hasSize(1_000));
    }
}

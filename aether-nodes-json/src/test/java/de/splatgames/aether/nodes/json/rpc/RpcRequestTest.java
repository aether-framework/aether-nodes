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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON-RPC request values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcRequestTest {

    @Test
    @DisplayName("requests retain valid parameters and render bounded text")
    void retainsValidParametersAndRenders() {
        final RpcRequest absent = new RpcRequest(RequestId.of(7), "initialize", null);
        final RpcRequest object = new RpcRequest(RequestId.of("x"), "m", JsonObject.empty());
        final RpcRequest array = new RpcRequest(RequestId.of(1), "m", JsonArray.empty());

        assertAll(
                () -> assertThat(absent.toString())
                        .isEqualTo("RpcRequest[id=7, method=\"initialize\", params=absent]"),
                () -> assertThat(object.params()).isSameAs(JsonObject.empty()),
                () -> assertThat(array.params()).isEqualTo(JsonArray.empty()),
                () -> assertThat(absent).isEqualTo(new RpcRequest(RequestId.of(7), "initialize", null)),
                () -> assertThat(new RpcRequest(RequestId.of(1), "x".repeat(100_000), null).toString())
                        .hasSizeLessThan(300));
    }

    @Test
    @DisplayName("requests reject missing required values and scalar parameters")
    void rejectsInvalidConstruction() {
        assertAll(
                () -> assertThatThrownBy(() -> new RpcRequest(null, "m", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("id"),
                () -> assertThatThrownBy(() -> new RpcRequest(RequestId.of(1), null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("method"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcRequest(RequestId.of(1), "m", JsonNull.INSTANCE))
                        .withMessageContaining("params"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcRequest(RequestId.of(1), "m", JsonNumber.of(1)))
                        .withMessageContaining("params"));
    }

    @Test
    @DisplayName("request hashes distinguish common ids when method and parameters coincide")
    void hashesDistinguishCommonIds() {
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 1_000; value++) {
            hashes.add(new RpcRequest(RequestId.of(value), "same", JsonObject.empty()).hashCode());
        }
        assertThat(hashes).hasSize(1_000);
    }
}

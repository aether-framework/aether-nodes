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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exclusive JSON-RPC response alternatives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcResponseTest {

    @Test
    @DisplayName("result and error factories produce the matching alternatives")
    void factoriesProduceMatchingAlternatives() {
        final RpcResponse nullResult = RpcResponse.ofResult(RequestId.of(7), null);
        final RpcResponse result = RpcResponse.ofResult(RequestId.of(8), JsonNumber.of(2));
        final RpcError error = RpcError.of(RpcErrorCodes.INVALID_REQUEST, "invalid");
        final RpcResponse failure = RpcResponse.ofError(null, error);

        assertAll(
                () -> assertThat(nullResult.result()).isSameAs(JsonNull.INSTANCE),
                () -> assertThat(nullResult.toString()).isEqualTo("RpcResponse[id=7, result=null]"),
                () -> assertThat(result.result()).isEqualTo(JsonNumber.of(2)),
                () -> assertThat(failure.error()).isSameAs(error),
                () -> assertThat(failure.toString())
                        .isEqualTo("RpcResponse[id=null, error=RpcError[code=-32600, message=\"invalid\"]]"),
                () -> assertThat(nullResult)
                        .isEqualTo(new RpcResponse(RequestId.of(7), JsonNull.INSTANCE, null)));
    }

    @Test
    @DisplayName("responses reject impossible alternative combinations")
    void rejectsImpossibleCombinations() {
        final RequestId id = RequestId.of(1);
        final RpcError error = RpcError.of(1, "x");
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcResponse(null, JsonNull.INSTANCE, null))
                        .withMessage("a successful response needs an id"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcResponse(id, null, null))
                        .withMessageContaining("exactly one"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcResponse(id, JsonNull.INSTANCE, error))
                        .withMessageContaining("exactly one"),
                () -> assertThatThrownBy(() -> RpcResponse.ofResult(null, JsonNull.INSTANCE))
                        .isInstanceOf(NullPointerException.class).hasMessage("id"),
                () -> assertThatThrownBy(() -> RpcResponse.ofError(id, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("error"));
    }
}

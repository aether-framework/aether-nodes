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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structured JSON-RPC errors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcErrorTest {

    @Test
    @DisplayName("errors preserve absent and present null data distinctly")
    void preservesOptionalData() {
        final RpcError absent = RpcError.of(-32600, "Invalid Request");
        final RpcError presentNull = new RpcError(-32600, "Invalid Request", JsonNull.INSTANCE);

        assertAll(
                () -> assertThat(absent.data()).isNull(),
                () -> assertThat(absent.toString())
                        .isEqualTo("RpcError[code=-32600, message=\"Invalid Request\"]"),
                () -> assertThat(presentNull.toString())
                        .isEqualTo("RpcError[code=-32600, message=\"Invalid Request\", data=null]"),
                () -> assertThat(absent).isEqualTo(new RpcError(-32600, "Invalid Request", null)),
                () -> assertThat(new RpcError(1, "x".repeat(100_000), null).toString()).hasSizeLessThan(300));
    }

    @Test
    @DisplayName("errors reject null messages")
    void rejectsNullMessages() {
        assertAll(
                () -> assertThatThrownBy(() -> RpcError.of(1, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"),
                () -> assertThatThrownBy(() -> new RpcError(1, null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("message"));
    }
}

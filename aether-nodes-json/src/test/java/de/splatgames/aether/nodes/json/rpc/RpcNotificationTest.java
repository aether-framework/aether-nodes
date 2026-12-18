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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON-RPC notification values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcNotificationTest {

    @Test
    @DisplayName("notifications retain object and array parameters and render absent parameters")
    void retainsValidParametersAndRenders() {
        final RpcNotification absent = new RpcNotification("exit", null);
        final RpcNotification object = new RpcNotification("m", JsonObject.empty());
        final RpcNotification array = new RpcNotification("m", JsonArray.empty());

        assertAll(
                () -> assertThat(absent.toString())
                        .isEqualTo("RpcNotification[method=\"exit\", params=absent]"),
                () -> assertThat(object.params()).isSameAs(JsonObject.empty()),
                () -> assertThat(array.params()).isEqualTo(JsonArray.empty()),
                () -> assertThat(absent).isEqualTo(new RpcNotification("exit", null)),
                () -> assertThat(new RpcNotification("x".repeat(100_000), null).toString())
                        .hasSizeLessThan(300));
    }

    @Test
    @DisplayName("notifications reject missing methods and scalar parameters")
    void rejectsInvalidConstruction() {
        assertAll(
                () -> assertThatThrownBy(() -> new RpcNotification(null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("method"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcNotification("m", JsonNull.INSTANCE))
                        .withMessageContaining("params"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RpcNotification("m", JsonNumber.of(1)))
                        .withMessageContaining("params"));
    }
}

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

package de.splatgames.aether.nodes.examples.snippets.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled JSON-RPC message and transport snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcSnippetsTest {

    @Test
    @DisplayName("JSON-RPC snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals(
                        "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"shutdown\"} -> true",
                        RpcSnippets.rpcMessageRoundTrip()),
                () -> assertEquals(
                        "{\"jsonrpc\":\"2.0\",\"id\":7,\"error\":{\"code\":-32600,"
                                + "\"message\":\"invalid JSON-RPC message: the method member must be a string\"}}",
                        RpcSnippets.invalidMessageReply()),
                () -> assertEquals(
                        "{\"jsonrpc\":\"2.0\",\"method\":\"exit\"} then end of stream",
                        RpcSnippets.inMemoryPair()),
                () -> assertEquals(
                        "Content-Length: 10\\r\\n\\r\\n{\"x\":\"ä\"}",
                        RpcSnippets.contentLengthFrame()));
    }
}

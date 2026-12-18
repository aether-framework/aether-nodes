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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies standard JSON-RPC and LSP error numbers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcErrorCodesTest {

    @Test
    @DisplayName("every standard error constant has its protocol value")
    void constantsHaveProtocolValues() {
        assertAll(
                () -> assertEquals(-32700, RpcErrorCodes.PARSE_ERROR),
                () -> assertEquals(-32600, RpcErrorCodes.INVALID_REQUEST),
                () -> assertEquals(-32601, RpcErrorCodes.METHOD_NOT_FOUND),
                () -> assertEquals(-32602, RpcErrorCodes.INVALID_PARAMS),
                () -> assertEquals(-32603, RpcErrorCodes.INTERNAL_ERROR),
                () -> assertEquals(-32099, RpcErrorCodes.JSONRPC_RESERVED_ERROR_RANGE_START),
                () -> assertEquals(-32002, RpcErrorCodes.SERVER_NOT_INITIALIZED),
                () -> assertEquals(-32001, RpcErrorCodes.UNKNOWN_ERROR_CODE),
                () -> assertEquals(-32000, RpcErrorCodes.JSONRPC_RESERVED_ERROR_RANGE_END),
                () -> assertEquals(-32899, RpcErrorCodes.LSP_RESERVED_ERROR_RANGE_START),
                () -> assertEquals(-32803, RpcErrorCodes.REQUEST_FAILED),
                () -> assertEquals(-32802, RpcErrorCodes.SERVER_CANCELLED),
                () -> assertEquals(-32801, RpcErrorCodes.CONTENT_MODIFIED),
                () -> assertEquals(-32800, RpcErrorCodes.REQUEST_CANCELLED),
                () -> assertEquals(-32800, RpcErrorCodes.LSP_RESERVED_ERROR_RANGE_END));
    }
}

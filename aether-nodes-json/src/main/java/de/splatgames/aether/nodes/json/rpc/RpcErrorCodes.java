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

/**
 * Defines standard JSON-RPC 2.0 and Language Server Protocol error numbers.
 *
 * <p>The range boundary constants mark reserved intervals and are not themselves errors unless another named constant
 * has the same value. Constants are immutable and safe to read from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcError
 */
public final class RpcErrorCodes {

    /**
     * Reports invalid JSON received by the server.
     */
    public static final int PARSE_ERROR = -32700;

    /**
     * Reports a JSON value that is not a valid request object.
     */
    public static final int INVALID_REQUEST = -32600;

    /**
     * Reports that the requested method does not exist or is unavailable.
     */
    public static final int METHOD_NOT_FOUND = -32601;

    /**
     * Reports invalid parameters supplied to a method.
     */
    public static final int INVALID_PARAMS = -32602;

    /**
     * Reports an internal JSON-RPC server error.
     */
    public static final int INTERNAL_ERROR = -32603;

    /**
     * Marks the inclusive start of the JSON-RPC reserved server-error range and is not a standalone error.
     */
    public static final int JSONRPC_RESERVED_ERROR_RANGE_START = -32099;

    /**
     * Reports an LSP request received before server initialization completed.
     */
    public static final int SERVER_NOT_INITIALIZED = -32002;

    /**
     * Reports an otherwise unclassified LSP server error.
     */
    public static final int UNKNOWN_ERROR_CODE = -32001;

    /**
     * Marks the inclusive end of the JSON-RPC reserved server-error range and is not a standalone error.
     */
    public static final int JSONRPC_RESERVED_ERROR_RANGE_END = -32000;

    /**
     * Marks the inclusive start of the LSP reserved error range and is not a standalone error.
     */
    public static final int LSP_RESERVED_ERROR_RANGE_START = -32899;

    /**
     * Reports a failed LSP request for which no more specific code applies.
     */
    public static final int REQUEST_FAILED = -32803;

    /**
     * Reports that the server cancelled an LSP request.
     */
    public static final int SERVER_CANCELLED = -32802;

    /**
     * Reports that requested content changed before an LSP operation completed.
     */
    public static final int CONTENT_MODIFIED = -32801;

    /**
     * Reports that the client cancelled an LSP request.
     */
    public static final int REQUEST_CANCELLED = -32800;

    /**
     * Marks the inclusive end of the LSP reserved error range and is not a standalone error.
     */
    public static final int LSP_RESERVED_ERROR_RANGE_END = -32800;

    /**
     * Prevents construction of the constants container.
     */
    private RpcErrorCodes() {
    }
}

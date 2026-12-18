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

/**
 * Identifies the first condition that caused an endpoint to terminate.
 *
 * <p>Later releases may add constants. Source-compatible switches therefore require a {@code default} branch. Values
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EndpointTermination
 */
public enum TerminationReason {

    /**
     * {@link JsonRpcEndpoint#close()} initiated termination; no cause is attached.
     */
    CLOSED_LOCALLY,

    /**
     * The transport reached a clean end of stream; no cause is attached.
     */
    PEER_CLOSED,

    /**
     * Receiving or sending failed; the transport exception is attached as the cause.
     */
    TRANSPORT_FAILED,

    /**
     * The peer did not answer a heartbeat before its timeout; no cause is attached.
     */
    HEARTBEAT_TIMEOUT,

    /**
     * A fatal user-code or endpoint failure occurred; the observed throwable is attached as the cause.
     */
    FATAL_ERROR
}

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
 * Identifies one lifecycle state of a {@link JsonRpcEndpoint}.
 *
 * <p>The set of constants is frozen for exhaustive switches. An endpoint advances monotonically from {@link #NEW} to
 * {@link #RUNNING}, then through {@link #CLOSING} to {@link #CLOSED}; closing before start moves directly from
 * {@code NEW} to {@code CLOSED}. Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint#state()
 */
public enum EndpointState {

    /**
     * The endpoint owns its transport but has not started any thread.
     */
    NEW,

    /**
     * The endpoint is reading, dispatching, and writing messages.
     */
    RUNNING,

    /**
     * Termination has begun and queued work is being drained within the close bound.
     */
    CLOSING,

    /**
     * Termination is complete and the transport has been closed.
     */
    CLOSED
}

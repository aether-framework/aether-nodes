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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Observes endpoint messages and protocol problems without changing their handling.
 *
 * <p>The endpoint calls listeners synchronously on the thread that observes an event. This is normally a reader,
 * writer, dispatcher, work, or heartbeat thread; abandonment during termination may be reported on the application
 * thread that initiated it. An implementation must be thread-safe, non-blocking, and independent of callback-thread
 * identity. A {@link RuntimeException} thrown by the listener is swallowed and never traced recursively. Without a
 * listener the endpoint does not allocate trace-event objects.
 *
 * <p>An inbound event for a valid message is delivered after the effect the reader applies to it and before the message
 * is dispatched. When the event for a consumed cancellation notification arrives, the request it names is already
 * cancelled, so a request the dispatcher has not yet reached is answered with a cancellation error without running its
 * handler. When the event for a request arrives, the request is registered as in flight and its response has not yet
 * been written. A matched response has left the table of pending outgoing requests when its event arrives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcTraceEvent
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface RpcTraceListener {

    /**
     * Observes one immutable trace event.
     *
     * @param event the message or problem event
     */
    void event(@NotNull final RpcTraceEvent event);
}

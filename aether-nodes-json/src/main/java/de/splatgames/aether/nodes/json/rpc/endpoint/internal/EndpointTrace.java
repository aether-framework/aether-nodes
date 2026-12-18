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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceListener;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Delivers endpoint trace events only when a listener is configured.
 *
 * <p>Event allocation and timestamp reads are skipped entirely when tracing is disabled. Listener runtime failures are
 * swallowed so observation cannot alter protocol behavior; fatal errors still reach the endpoint thread boundary. The
 * wrapper is immutable and thread-safe when used with the listener contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EndpointTrace {

    /**
     * Configured listener, or {@code null} for the zero-cost disabled path.
     */
    @Nullable
    private final RpcTraceListener listener;

    /**
     * Creates a trace wrapper around an optional listener.
     *
     * @param listener the listener, or {@code null} to disable event creation
     */
    public EndpointTrace(@Nullable final RpcTraceListener listener) {
        this.listener = listener;
    }

    /**
     * Reports whether event creation is enabled.
     *
     * @return {@code true} exactly when a listener was configured
     */
    public boolean enabled() {
        return this.listener != null;
    }

    /**
     * Delivers one ordinary valid-message event.
     *
     * @param direction the event direction
     * @param message the valid message
     * @param bytes the non-negative payload size
     */
    public void message(@NotNull final RpcTraceEvent.Direction direction,
            @NotNull final JsonRpcMessage message,
            final int bytes) {
        if (this.listener == null) {
            return;
        }
        this.deliver(new RpcTraceEvent(direction, message, bytes, System.nanoTime(), null, null));
    }

    /**
     * Delivers one diagnostic problem event, optionally associated with a valid message.
     *
     * @param direction the event direction
     * @param message the related message, or {@code null}
     * @param bytes the non-negative payload size
     * @param code the diagnostic code
     * @param detail the bound plain-text diagnostic message
     */
    public void problem(@NotNull final RpcTraceEvent.Direction direction,
            @Nullable final JsonRpcMessage message,
            final int bytes,
            @NotNull final DiagnosticCode code,
            @NotNull final String detail) {
        if (this.listener == null) {
            return;
        }
        this.deliver(new RpcTraceEvent(direction, message, bytes, System.nanoTime(), code, detail));
    }

    /**
     * Invokes the listener while isolating its ordinary runtime failures.
     *
     * @param event the newly created event
     */
    private void deliver(@NotNull final RpcTraceEvent event) {
        try {
            this.listener.event(event);
        } catch (final RuntimeException ignored) {
            // Tracing is observational and must not alter endpoint behavior.
        }
    }
}

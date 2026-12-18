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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/**
 * Sends notifications and requests to the language client connected to a running server session.
 *
 * <p>Every operation is non-blocking and thread-safe. Notifications are silently dropped after endpoint termination.
 * Requests fail their returned future before initialization or after termination. A running endpoint alone validates
 * parameter shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface LspClient {

    /**
     * Sends a {@code window/logMessage} notification.
     *
     * @param type message importance
     * @param message exact message text
     * @throws NullPointerException if an argument is {@code null}
     */
    void logMessage(@NotNull final MessageType type, @NotNull final String message);

    /**
     * Sends a {@code window/showMessage} notification.
     *
     * @param type message importance
     * @param message exact message text
     * @throws NullPointerException if an argument is {@code null}
     */
    void showMessage(@NotNull final MessageType type, @NotNull final String message);

    /**
     * Sends a trace-gated {@code $/logTrace} notification.
     *
     * @param message trace message
     * @param verbose optional verbose detail used only in verbose mode
     * @throws NullPointerException if {@code message} is {@code null}
     */
    void logTrace(@NotNull final String message, @Nullable final String verbose);

    /**
     * Sends a client request.
     *
     * @param method non-null request method
     * @param params optional object or array parameters
     * @return future completed with the response result
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if a running endpoint receives non-null parameters that are not an object or
     *                                  array
     */
    @NotNull
    CompletableFuture<JsonValue> request(@NotNull final String method, @Nullable final JsonValue params);

    /**
     * Sends an arbitrary client notification when the endpoint is running.
     *
     * @param method non-null notification method
     * @param params optional object or array parameters
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if a running endpoint receives non-null parameters that are not an object or
     *                                  array
     */
    void notify(@NotNull final String method, @Nullable final JsonValue params);
}

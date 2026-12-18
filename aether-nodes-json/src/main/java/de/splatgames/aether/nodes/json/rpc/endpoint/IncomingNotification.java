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

import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Exposes one incoming notification to its handler.
 *
 * <p>Absent parameters are represented as {@code null}; typed decoding supplies
 * {@link de.splatgames.aether.nodes.json.JsonNull#INSTANCE} to the codec for that case. Unlike request decoding, a
 * {@link JsonDecodeException} is propagated unchanged and is traced as a notification-handler failure because a
 * notification cannot receive an error response.
 *
 * <p>Views are immutable and thread-safe. Application code must not provide implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NotificationHandler
 */
@ApiStatus.NonExtendable
public interface IncomingNotification {

    /**
     * Returns the exact method name supplied by the peer.
     *
     * @return the notification method
     */
    @NotNull
    String method();

    /**
     * Returns the untyped object or array parameters.
     *
     * @return the parameters, or {@code null} when the member was absent or JSON null
     */
    @Nullable
    JsonValue params();

    /**
     * Decodes parameters with an application codec.
     *
     * @param <P> the decoded parameter type
     * @param codec the codec used for decoding
     * @return the non-null value produced by the codec
     * @throws NullPointerException if {@code codec} is {@code null} or returns {@code null}
     * @throws JsonDecodeException if the parameters do not satisfy the codec
     */
    @NotNull
    <P> P params(@NotNull final JsonCodec<P> codec);

    /**
     * Returns the endpoint processing the notification.
     *
     * @return the owning endpoint
     */
    @NotNull
    JsonRpcEndpoint endpoint();
}

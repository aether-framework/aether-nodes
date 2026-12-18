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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Presents one immutable notification through the non-extendable handler API.
 *
 * <p>Typed decoding preserves the codec's original failure because notifications cannot receive protocol errors. The
 * view is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncomingNotificationView implements IncomingNotification {

    /**
     * Immutable received notification.
     */
    @NotNull
    private final RpcNotification notification;

    /**
     * Endpoint processing the notification.
     */
    @NotNull
    private final JsonRpcEndpoint endpoint;

    /**
     * Creates a public notification view.
     *
     * @param notification the received notification
     * @param endpoint the processing endpoint
     * @throws NullPointerException if an argument is {@code null}
     */
    IncomingNotificationView(@NotNull final RpcNotification notification,
            @NotNull final JsonRpcEndpoint endpoint) {
        this.notification = Objects.requireNonNull(notification, "notification");
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
    }

    /**
     * Returns the exact method name.
     *
     * @return the notification method
     */
    @NotNull
    @Override
    public String method() {
        return this.notification.method();
    }

    /**
     * Returns the untyped parameters.
     *
     * @return object or array parameters, or {@code null}
     */
    @Nullable
    @Override
    public JsonValue params() {
        return this.notification.params();
    }

    /**
     * Decodes parameters with the supplied codec.
     *
     * @param <P> the decoded type
     * @param codec the parameter codec
     * @return the non-null decoded value
     * @throws NullPointerException if {@code codec} is {@code null} or returns {@code null}
     * @throws JsonDecodeException if decoding fails
     */
    @NotNull
    @Override
    public <P> P params(@NotNull final JsonCodec<P> codec) {
        Objects.requireNonNull(codec, "codec");
        final JsonValue value = this.notification.params() == null ? JsonNull.INSTANCE : this.notification.params();
        return Objects.requireNonNull(codec.decode(value), "codec returned null");
    }

    /**
     * Returns the processing endpoint.
     *
     * @return the owning endpoint
     */
    @NotNull
    @Override
    public JsonRpcEndpoint endpoint() {
        return this.endpoint;
    }
}

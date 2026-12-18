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

import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;

/**
 * Abstracts launcher transport creation so tests never claim process standard streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
interface LaunchIo {

    /**
     * Claims a content-length standard-stream transport.
     *
     * @param limits receive limits
     * @return owned transport
     */
    @NotNull
    MessageTransport stdio(@NotNull final TransportLimits limits);

    /**
     * Connects a content-length socket transport.
     *
     * @param address peer address
     * @param limits receive limits
     * @param timeout positive connect timeout
     * @return connected owned transport
     * @throws IOException if connection fails
     */
    @NotNull
    MessageTransport socket(@NotNull final InetSocketAddress address,
                            @NotNull final TransportLimits limits,
                            @NotNull final Duration timeout) throws IOException;
}

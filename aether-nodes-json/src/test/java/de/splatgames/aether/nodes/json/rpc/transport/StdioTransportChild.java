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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/**
 * Exercises the irreversible standard-I/O claim in an isolated test JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StdioTransportChild {

    /**
     * Prevents construction of the child entry-point container.
     */
    private StdioTransportChild() {
    }

    /**
     * Claims standard I/O, verifies redirection and second-claim rejection, and echoes every frame.
     *
     * @param arguments unused command-line arguments
     * @throws IOException if protocol input or output fails
     */
    public static void main(@NotNull final String @NotNull [] arguments) throws IOException {
        try (MessageTransport transport = StdioTransport.claim()) {
            System.out.println("x");
            try {
                StdioTransport.claim();
                throw new AssertionError("second standard-I/O claim was accepted");
            } catch (final IllegalStateException expected) {
                System.out.println("second claim rejected");
            }
            byte[] payload;
            while ((payload = transport.receive()) != null) {
                transport.send(payload);
            }
            System.out.println("eof");
        }
    }
}

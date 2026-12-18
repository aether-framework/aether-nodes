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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointTermination;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.process.isolation.internal.worker.TaskLoader;
import de.splatgames.aether.nodes.process.isolation.internal.worker.WorkerArguments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Opens the package-private worker server to the test fixtures of the neighbouring packages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerServing {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private WorkerServing() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs one worker endpoint until it terminates.
     *
     * @param transport owned message transport
     * @param loader standard task loader
     * @param arguments parsed worker arguments
     * @param custom custom protocol main, or {@code null}
     * @return endpoint termination value
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static EndpointTermination serve(@NotNull final MessageTransport transport,
                                            @NotNull final TaskLoader loader,
                                            @NotNull final WorkerArguments arguments,
                                            @Nullable final WorkerMain custom) {
        return WorkerServer.serve(transport, loader, arguments, custom);
    }
}

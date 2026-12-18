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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import org.jetbrains.annotations.NotNull;

/**
 * Serves one raw echo request method over child-process standard streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EchoWorkerMain extends WorkerMain {

    /**
     * Public constructor used by the child fixture.
     */
    public EchoWorkerMain() {
    }

    /**
     * Launches the custom worker protocol.
     *
     * @param arguments worker resource arguments
     */
    public static void main(@NotNull final String @NotNull [] arguments) {
        WorkerMain.serve(new EchoWorkerMain(), arguments);
    }

    /**
     * Registers one immediate echo method.
     *
     * @param endpoint mutable worker endpoint builder
     */
    @Override
    protected void register(@NotNull final JsonRpcEndpoint.Builder endpoint) {
        endpoint.onRequest("demo/echo", request -> RpcWork.result(request.params()));
    }
}

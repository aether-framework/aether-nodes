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

package de.splatgames.aether.nodes.process.isolation.pool;

import java.io.Serial;

/**
 * Reports asynchronous submission rejection because worker-pool shutdown has begun.
 *
 * <p>The exception completes the future of a task submitted after {@link WorkerPool#close()} began or still queued when
 * it began. Running tasks instead observe pool cancellation through their normal isolation result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerPool#submit(Class, Object)
 */
public final class PoolClosedException extends IllegalStateException {

    /**
     * Stable serialization identifier.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the stable pool-closed rejection.
     */
    public PoolClosedException() {
        super("the worker pool is closed");
    }
}

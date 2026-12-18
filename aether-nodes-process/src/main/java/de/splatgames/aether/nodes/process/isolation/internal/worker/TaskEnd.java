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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import org.jetbrains.annotations.NotNull;

/**
 * Transfers control from a task context outcome method to the worker boundary without allocating a stack trace.
 *
 * <p>The outcome itself is stored in the context, so one immutable shared instance is sufficient. It never crosses the
 * protocol boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TaskEnd extends RuntimeException {

    /**
     * Stable serialization id for the stackless exception shape.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Shared stateless control-transfer instance.
     */
    // Suppression and causes are disabled, so sharing cannot expose mutable throwable state.
    @SuppressWarnings("StaticAssignmentOfThrowable")
    @NotNull
    private static final TaskEnd INSTANCE = new TaskEnd();

    /**
     * Creates the shared stackless exception.
     */
    private TaskEnd() {
        super(null, null, false, false);
    }

    /**
     * Returns the shared control-transfer instance.
     *
     * @return shared stackless exception
     */
    @NotNull
    static TaskEnd instance() {
        return INSTANCE;
    }
}

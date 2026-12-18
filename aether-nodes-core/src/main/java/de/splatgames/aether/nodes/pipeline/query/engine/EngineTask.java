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

package de.splatgames.aether.nodes.pipeline.query.engine;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Carries the wait-graph state and active entry access of one engine task.
 *
 * <p>The wait graph owns the six package-private edge and search fields and accesses them only while holding its lock.
 * Implementations confine their active entry stack to the task's execution thread. {@link #size()} and
 * {@link #entry(int)} are called under the wait-graph lock only while the task has an outgoing wait or join edge and is
 * therefore blocked, so its stack is stable. {@link #entries()} is called on the task's own thread when it yields.
 * {@link #cancellation()} may be called from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WaitGraph
 */
@ApiStatus.Internal
public abstract class EngineTask {

    /**
     * Slot on the task's registered wait edge, guarded by the wait-graph lock.
     */
    @Nullable
    ClaimSlot waitingSlot;

    /**
     * Exact claim on the task's registered wait edge, guarded by the wait-graph lock.
     */
    @Nullable
    Claim<?> waitingClaim;

    /**
     * Fresh children reached by the task's active join edge, guarded by the wait-graph lock.
     */
    @Nullable
    EngineTask[] joining;

    /**
     * Last wait-graph search epoch that visited the task, guarded by the wait-graph lock.
     */
    long visitEpoch;

    /**
     * Predecessor in the current wait-graph search, guarded by the wait-graph lock.
     */
    @Nullable
    EngineTask pathParent;

    /**
     * First task-local entry entered by the search edge, guarded by the wait-graph lock.
     */
    int pathEntry;

    /**
     * Creates a task with no registered wait-graph state.
     */
    protected EngineTask() {
    }

    /**
     * Returns the cancellation token polled by waits and cycle searches.
     *
     * @return the stable task token
     */
    @NotNull
    protected abstract Cancellation cancellation();

    /**
     * Returns the number of active task-local entries.
     *
     * @return the non-negative active entry count
     */
    protected abstract @Range(from = 0, to = Integer.MAX_VALUE) int size();

    /**
     * Returns one active task-local entry.
     *
     * @param index the zero-based task-local entry index
     * @return the active entry
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    protected abstract CycleFrame entry(@Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Captures every active entry in the root-to-current task chain.
     *
     * @return a new outermost-first array owned by the caller
     */
    @NotNull
    protected abstract CycleFrame[] entries();
}

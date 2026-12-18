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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Exposes deterministic scheduling points to query engine tests.
 *
 * <p>The production default is {@code null}, so reaching a point costs only one final-field null check. Calls at
 * {@link Point#WAIT_PARKING} and {@link Point#WAIT_WOKEN} hold the wait-graph lock; an implementation must not block on
 * work that needs that lock. The seam is deliberately absent from query engines' public builder surfaces.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
@ApiStatus.Internal
public interface ScheduleHook {

    /**
     * Observes one scheduling point and its slot key.
     *
     * @param point the reached scheduling point
     * @param key the non-null structural slot key
     */
    void reached(@NotNull final Point point, @NotNull final Object key);

    /**
     * Names the interleavings that query concurrency tests can force.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Point {

        /**
         * A task observed another task's claim before taking the wait lock.
         */
        WAIT_OBSERVED,

        /**
         * A task is about to release the wait lock and park on a claim.
         */
        WAIT_PARKING,

        /**
         * A parked task reacquired the wait lock after a signal or poll interval.
         */
        WAIT_WOKEN,

        /**
         * An owner replaced its claim before inspecting the waiter flag.
         */
        RELEASED,

        /**
         * Wait registration discovered a cross-task cycle and will yield.
         */
        YIELDING,

        /**
         * A root accepted a yield and is about to wait before retrying.
         */
        ROOT_RETRY
    }
}

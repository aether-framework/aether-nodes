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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.engine.Claim;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Marks one input slot whose loader is running under a query task.
 *
 * <p>A loader claim has no task-stack entry and therefore cannot head a waits-for cycle. The immutable previous state
 * is restored after failure, so failures never become input values and a later reader can retry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadClaim extends Claim<QueryTask> {

    /**
     * Unloaded state restored when the loader fails.
     */
    @NotNull
    final InputState previous;

    /**
     * Creates an input-loader claim with safely published immutable state.
     *
     * @param owner the task invoking the loader
     * @param previous the unloaded state replaced by the claim
     * @throws NullPointerException if an argument is {@code null}
     */
    LoadClaim(@NotNull final QueryTask owner, @NotNull final InputState previous) {
        super(owner, null);
        this.previous = Objects.requireNonNull(previous, "previous");
    }

    /**
     * Reports that loader claims have no task-stack entry and cannot head a cycle.
     *
     * @return {@code -1}
     */
    @Override
    protected int entryIndex() {
        return -1;
    }

    /**
     * Returns a bounded summary without retaining or rendering the input key.
     *
     * @return the prior changed revision
     */
    @NotNull
    @Override
    public String toString() {
        return "LoadClaim[changedAt=" + this.previous.changedAt() + "]";
    }
}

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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.pipeline.query.engine.Claim;
import de.splatgames.aether.nodes.pipeline.query.engine.FallbackHold;
import de.splatgames.aether.nodes.pipeline.query.engine.Hold;
import de.splatgames.aether.nodes.pipeline.query.engine.ProvisionalHold;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names one task's identity-addressed claim on a query or input slot.
 *
 * <p>The shared {@link Claim} base owns the task, optional hold, waiter handshake and terminal outcome. A query claim
 * names its execution frame; an input-loader claim has no frame and cannot head a query cycle. A hold claim names the
 * cycle head on whose behalf a completed participant slot remains claimed, and the owner is that head's task rather
 * than the participant task.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Running extends Claim<QueryTask> {

    /**
     * Query frame owning the claim, or {@code null} for an input loader.
     */
    @Nullable
    private final ExecutionFrame frame;

    /**
     * Creates one identity-addressed slot claim.
     *
     * @param owner the task that alone may release the claim
     * @param frame the owning query frame, or {@code null} for an input-loader claim
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    Running(@NotNull final QueryTask owner, @Nullable final ExecutionFrame frame) {
        this(owner, frame, null);
    }

    /**
     * Creates one identity-addressed claim with an optional completed recovery payload.
     *
     * @param owner the task that alone may release the claim
     * @param frame the owning query or cycle-head frame, or {@code null} for an input-loader claim
     * @param hold the completed recovery payload, or {@code null} for active execution
     * @throws NullPointerException if {@code owner} is {@code null}
     * @throws IllegalArgumentException if {@code hold} is present without a query frame
     */
    Running(@NotNull final QueryTask owner, @Nullable final ExecutionFrame frame, @Nullable final Hold hold) {
        super(owner, hold);
        if (hold != null && frame == null) {
            throw new IllegalArgumentException("a hold claim requires a query frame");
        }
        this.frame = frame;
    }

    /**
     * Returns the query frame that owns the slot.
     *
     * @return the owning frame, or {@code null} for an input-loader claim
     */
    @Nullable
    ExecutionFrame frame() {
        return this.frame;
    }

    /**
     * Returns the task-local index of the frame represented by the claim.
     *
     * @return the frame index, or {@code -1} for an input-loader claim
     */
    @Override
    protected int entryIndex() {
        return this.frame == null ? -1 : this.frame.index;
    }

    /**
     * Returns a bounded claim description without invoking user description code.
     *
     * @return the query definition name or the input marker
     */
    @NotNull
    @Override
    public String toString() {
        if (this.frame == null) {
            return "Running[input]";
        }
        if (this.hold() instanceof ProvisionalHold) {
            return "Running[query=" + this.frame.definition.name() + ", hold=provisional]";
        }
        if (this.hold() instanceof FallbackHold) {
            return "Running[query=" + this.frame.definition.name() + ", hold=fallback]";
        }
        return "Running[query=" + this.frame.definition.name() + "]";
    }
}

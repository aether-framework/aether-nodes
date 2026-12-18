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

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.engine.ClaimSlot;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * Publishes the state machine of one query-definition and structural-key pair.
 *
 * <p>The state is {@code null} for empty, a {@link Memo} for a published result or a {@link Running} claim while one
 * task owns the slot. Claims are installed by compare-and-set. Active claims are terminally replaced by their owner;
 * recovery holds may instead be transferred or taken over through compare-and-set. State transitions use the same
 * volatile/CAS shape as {@code de.splatgames.aether.nodes.pipeline.query.QueryEvaluator}'s package-private slots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuerySlot extends EngineSlot implements ClaimSlot {

    /**
     * VarHandle used for identity compare-and-set publication.
     */
    @NotNull
    private static final VarHandle STATE;

    static {
        try {
            STATE = MethodHandles.lookup().findVarHandle(QuerySlot.class, "state", Object.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Monotonic engine-local creation order used to break maintenance ties.
     */
    final long sequence;

    /**
     * Empty, published memo or running claim.
     */
    @Nullable
    private volatile Object state;

    /**
     * Creates an empty query slot.
     *
     * @param query the identity-addressed query definition
     * @param key the validated structural key
     * @param sequence the engine-local creation sequence
     */
    QuerySlot(@NotNull final QueryDef<?, ?> query, @NotNull final Object key, final long sequence) {
        super(query, key);
        this.sequence = sequence;
    }

    /**
     * Returns the current volatile state.
     *
     * @return {@code null}, a memo or a running claim
     */
    @Nullable
    @Contract(pure = true)
    @Override
    public Object state() {
        return this.state;
    }

    /**
     * Returns the stable structural key exposed to the shared wait graph.
     *
     * @return the non-array key retained by the slot
     */
    @NotNull
    @Override
    public Object key() {
        return this.key;
    }

    /**
     * Performs one identity compare-and-set transition.
     *
     * @param expected the exact expected state, possibly {@code null}
     * @param update the replacement state, possibly {@code null}
     * @return {@code true} when the transition won
     */
    boolean compareAndSet(@Nullable final Object expected, @Nullable final Object update) {
        return STATE.compareAndSet(this, expected, update);
    }

    /**
     * Publishes a terminal state with volatile semantics.
     *
     * @param update a memo, recovery hold claim or {@code null} when reverting to empty
     */
    void setVolatile(@Nullable final Object update) {
        STATE.setVolatile(this, update);
    }

    /**
     * Returns the erased definition that owns the slot table.
     *
     * @return the identity-addressed query definition
     */
    @NotNull
    QueryDef<?, ?> query() {
        return (QueryDef<?, ?>) this.definition;
    }
}

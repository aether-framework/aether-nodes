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
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleFrame;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;

/**
 * Represents one active query-slot claim during verification or provider execution.
 *
 * <p>Both entry kinds appear in cycle and failure frame lists. Identity, definition, key and chain position are stable
 * while the entry is active. The public description is allocated lazily and published by compare-and-exchange so
 * concurrent sibling tasks describing an ancestor observe one instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
abstract sealed class ActiveEntry implements CycleFrame permits VerifyEntry, ExecutionFrame {

    /**
     * VarHandle publishing one lazily created frame description.
     */
    @NotNull
    private static final VarHandle DESCRIPTION;

    static {
        try {
            DESCRIPTION = MethodHandles.lookup().findVarHandle(ActiveEntry.class, "description", QueryFrame.class);
        } catch (final ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    /**
     * Claimed query slot.
     */
    @NotNull
    final QuerySlot slot;

    /**
     * Task whose local stack contains the entry.
     */
    @NotNull
    final QueryTask task;

    /**
     * Task-local stack position.
     */
    final int index;

    /**
     * Exact running claim installed in the slot.
     */
    @NotNull
    final Running claim;

    /**
     * Lazily created bounded public description.
     */
    @Nullable
    private volatile QueryFrame description;

    /**
     * Creates one task-local active entry.
     *
     * @param slot the claimed query slot
     * @param task the owning task
     * @param index the task-local stack position
     * @param claim the exact installed running claim
     * @throws NullPointerException if a reference argument is {@code null}
     */
    ActiveEntry(@NotNull final QuerySlot slot, @NotNull final QueryTask task, final int index,
                @NotNull final Running claim) {
        this.slot = Objects.requireNonNull(slot, "slot");
        this.task = Objects.requireNonNull(task, "task");
        this.index = index;
        this.claim = Objects.requireNonNull(claim, "claim");
    }

    /**
     * Returns the exact query slot claimed by the entry.
     *
     * @return the engine-owned slot
     */
    @NotNull
    @Override
    public QuerySlot slot() {
        return this.slot;
    }

    /**
     * Returns the erased definition retained by the slot.
     *
     * @return the identity-addressed query definition
     */
    @NotNull
    @Override
    public QueryDef<?, ?> definition() {
        return this.slot.query();
    }

    /**
     * Returns the stable structural key retained by the slot.
     *
     * @return the non-array query key
     */
    @NotNull
    @Override
    public Object key() {
        return this.slot.key;
    }

    /**
     * Returns the entry's strictly increasing chain position.
     *
     * @return the ancestor entry count plus the task-local index
     */
    @Override
    public int position() {
        return this.task.basePosition + this.index;
    }

    /**
     * Returns or atomically publishes the bounded public frame for reports and listeners.
     *
     * @return the immutable query frame shared by concurrent describers
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked") // The slot table keeps each definition paired with keys of its declared type.
    public QueryFrame description() {
        final QueryFrame current = this.description;
        if (current != null) {
            return current;
        }
        final QueryDef<Object, ?> query = (QueryDef<Object, ?>) this.slot.query();
        final QueryFrame created = new QueryFrame(query, this.slot.key, query.describe(this.slot.key));
        final QueryFrame witness = (QueryFrame) DESCRIPTION.compareAndExchange(this, null, created);
        return witness == null ? created : witness;
    }
}

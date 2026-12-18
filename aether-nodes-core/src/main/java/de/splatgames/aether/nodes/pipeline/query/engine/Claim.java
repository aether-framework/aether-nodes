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
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Names one task's identity-addressed claim on an engine slot.
 *
 * <p>The owner and optional hold are safely published by the slot's claiming compare-and-set. The volatile waiter flag
 * participates in the waiter/owner handshake: a waiter sets it before re-reading the slot, and the owner reads it only
 * after replacing the claim. The terminal outcome is written before that replacement and read only after a waiter
 * observes the volatile slot transition. The condition is created and read only while the wait-graph lock is held.
 *
 * <p>A claim deliberately retains identity equality. Its entry index is fixed at construction and is {@code -1} exactly
 * when the claim has no stack entry and therefore cannot head a cycle. Implementations are thread-safe under the
 * publication and locking protocol above.
 *
 * @param <T> task type that owns the claim
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WaitGraph
 */
@ApiStatus.Internal
public abstract class Claim<T extends EngineTask> {

    /**
     * Task that alone may replace the claim.
     */
    @NotNull
    private final T owner;

    /**
     * Completed cycle-recovery payload retained by the claim, or {@code null} while executing.
     */
    @Nullable
    private final Hold hold;

    /**
     * Volatile half of the waiter/owner lost-wakeup handshake, set once and never cleared.
     */
    private volatile boolean waiters;

    /**
     * Per-claim condition guarded by the wait graph's lock.
     */
    @Nullable
    private Condition condition;

    /**
     * Owner outcome published before the slot's volatile releasing write.
     */
    @Nullable
    private Throwable terminal;

    /**
     * Creates one identity-addressed slot claim.
     *
     * @param owner the task that alone may release the claim
     * @param hold the completed recovery payload, or {@code null} for active execution
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    protected Claim(@NotNull final T owner, @Nullable final Hold hold) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.hold = hold;
    }

    /**
     * Returns the task that alone may replace the claim.
     *
     * @return the non-null owner task
     */
    @NotNull
    public final T owner() {
        return this.owner;
    }

    /**
     * Returns the completed cycle-recovery payload retained by the claim.
     *
     * @return the provisional or fallback hold, or {@code null} while a callback executes
     */
    @Nullable
    public final Hold hold() {
        return this.hold;
    }

    /**
     * Returns the owner-local index of the entry represented by the claim.
     *
     * <p>The wait graph calls the method under its lock. The result is fixed at construction.
     *
     * @return the non-negative task-local entry index, or {@code -1} when the claim has no stack entry
     */
    protected abstract int entryIndex();

    /**
     * Publishes that at least one waiter may park on the claim.
     *
     * <p>The volatile write must precede the waiter's volatile re-read of the slot.
     */
    public final void markWaiters() {
        this.waiters = true;
    }

    /**
     * Reports whether a waiter may need signalling.
     *
     * <p>The volatile read must follow the owner's volatile replacement of the slot.
     *
     * @return {@code true} after any waiter registered interest
     */
    public final boolean hasWaiters() {
        return this.waiters;
    }

    /**
     * Returns or creates the condition dedicated to the claim.
     *
     * <p>The caller holds {@code lock}; the condition is never accessed outside that lock.
     *
     * @param lock the wait graph's currently held lock
     * @return the claim's stable condition
     * @throws NullPointerException if {@code lock} is {@code null}
     */
    @NotNull
    public final Condition condition(@NotNull final ReentrantLock lock) {
        Objects.requireNonNull(lock, "lock");
        if (this.condition == null) {
            this.condition = lock.newCondition();
        }
        return this.condition;
    }

    /**
     * Returns the condition without allocating one.
     *
     * <p>The caller holds the wait graph's lock.
     *
     * @return the existing condition, or {@code null} when no waiter created one
     */
    @Nullable
    public final Condition existingCondition() {
        return this.condition;
    }

    /**
     * Stores the terminal owner outcome before the releasing slot write.
     *
     * @param failure the owner failure, or {@code null} after successful value publication
     */
    public final void terminal(@Nullable final Throwable failure) {
        this.terminal = failure;
    }

    /**
     * Returns the owner outcome after the caller observed the releasing slot write.
     *
     * @return the failure, or {@code null} after successful publication
     */
    @Nullable
    public final Throwable terminal() {
        return this.terminal;
    }
}

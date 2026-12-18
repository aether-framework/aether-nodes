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

import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Dispatches registration-ordered listener events and permanently disables ordinary callback failures.
 *
 * <p>The shape mirrors the listener dispatch in
 * {@code de.splatgames.aether.nodes.pipeline.query.QueryEvaluator}. Enabled flags are independent even when the same
 * listener instance was registered more than once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ListenerSet {

    /**
     * Listener registrations in stable builder order.
     */
    @NotNull
    private final IncrementalQueryListener[] listeners;

    /**
     * One enabled flag per registration.
     */
    @NotNull
    private final AtomicIntegerArray enabled;

    /**
     * Copies one builder snapshot.
     *
     * @param listeners the registration-ordered listeners
     * @throws NullPointerException if the list or an element is {@code null}
     */
    ListenerSet(@NotNull final List<IncrementalQueryListener> listeners) {
        Objects.requireNonNull(listeners, "listeners");
        this.listeners = listeners.toArray(IncrementalQueryListener[]::new);
        this.enabled = new AtomicIntegerArray(this.listeners.length);
        for (int index = 0; index < this.listeners.length; index++) {
            Objects.requireNonNull(this.listeners[index], "listener");
            this.enabled.set(index, 1);
        }
    }

    /**
     * Reports whether an enabled callback remains.
     *
     * @return {@code true} when tracing can perform observable work
     */
    boolean active() {
        for (int index = 0; index < this.listeners.length; index++) {
            if (this.enabled.get(index) == 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Dispatches a successful provider publication.
     *
     * @param frame the completed invocation
     * @param nanos the non-negative provider duration
     */
    void executed(@NotNull final QueryFrame frame, final long nanos) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].executed(frame, nanos);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches one memo reuse proof.
     *
     * @param frame the reused slot
     * @param deepVerified whether dependency traversal proved reuse
     */
    void reused(@NotNull final QueryFrame frame, final boolean deepVerified) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].reused(frame, deepVerified);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches one successful backdate after execution publication.
     *
     * @param frame the backdated invocation
     */
    void backdated(@NotNull final QueryFrame frame) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].backdated(frame);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches one detected cycle.
     *
     * @param cycle the immutable cycle
     * @param strategy the head strategy
     */
    void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> strategy) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].cycle(cycle, strategy);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches one failed or discarded provider execution.
     *
     * @param frame the failed invocation
     * @param failure the terminal throwable
     */
    void failed(@NotNull final QueryFrame frame, @NotNull final Throwable failure) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].failed(frame, failure);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches creation of a changed revision.
     *
     * @param revision the new revision
     * @param changedInputs the positive changed-pair count
     */
    void revisionStarted(final long revision, final int changedInputs) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].revisionStarted(revision, changedInputs);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches one definition's positive maintenance value-drop count.
     *
     * @param query the affected definition
     * @param count the positive number of dropped values
     */
    void evicted(@NotNull final QueryDef<?, ?> query, final int count) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].evicted(query, count);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches an engine-originated cancellation.
     *
     * @param revision the cancelled revision
     * @param reason the engine reason
     */
    void cancelled(final long revision, @NotNull final CancelReason reason) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].cancelled(revision, reason);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Dispatches one complete writer-wait interval.
     *
     * @param revision the revision being left
     * @param openSnapshots the point-in-time open count
     * @param waitedNanos the elapsed wait
     */
    void writerWaiting(final long revision, final int openSnapshots, final long waitedNanos) {
        for (int index = 0; index < this.listeners.length; index++) {
            if (!this.isEnabled(index)) {
                continue;
            }
            try {
                this.listeners[index].writerWaiting(revision, openSnapshots, waitedNanos);
            } catch (final VirtualMachineError error) {
                throw error;
            } catch (final Throwable ignored) {
                this.disable(index);
            }
        }
    }

    /**
     * Reports one registration's atomic enabled state.
     *
     * @param index the registration index
     * @return {@code true} while callbacks remain enabled
     */
    private boolean isEnabled(final int index) {
        return this.enabled.get(index) == 1;
    }

    /**
     * Disables one registration without affecting another callback already in progress.
     *
     * @param index the registration index
     */
    private void disable(final int index) {
        this.enabled.compareAndSet(index, 1, 0);
    }
}

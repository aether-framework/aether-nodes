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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.host.PreparedTask;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns one accepted pool submission from preflight through exactly one asynchronous terminal publication.
 *
 * <p>The caller token, task-local source and pool-close token are combined in deterministic order. Completion uses a
 * fresh virtual thread so dependent actions cannot block a worker or housekeeper thread.
 *
 * @param <O> task output type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PendingTask<O> {

    /**
     * Monotonic submission sequence.
     */
    final long sequence;

    /**
     * Caller-thread task preparation.
     */
    @NotNull
    final PreparedTask<O> prepared;

    /**
     * Exact worker binding required by this task.
     */
    @NotNull
    public final Binding binding;

    /**
     * Caller-visible completion.
     */
    @NotNull
    public final CompletableFuture<IsolationResult<O>> future = new CompletableFuture<>();

    /**
     * Caller cancellation checked during queue sweeps and execution.
     */
    @NotNull
    public final Cancellation caller;

    /**
     * Task-local cancellation used by caller future cancellation.
     */
    @NotNull
    final CancellationSource source = CancellationSource.create();

    /**
     * Caller, task-local and pool-close cancellation in polling order.
     */
    @NotNull
    final Cancellation combined;

    /**
     * Name assigned to the fresh virtual completion thread.
     */
    @NotNull
    private final String completionThreadName;

    /**
     * Ensures one framework terminal publication despite cancellation races.
     */
    @NotNull
    private final AtomicBoolean terminal = new AtomicBoolean();

    /**
     * Creates one accepted task and its combined cancellation.
     *
     * @param sequence monotonic submission sequence
     * @param prepared caller-thread task preparation
     * @param caller caller cancellation token
     * @param poolClose pool-close token
     * @param completionThreadName virtual completion thread name
     * @throws NullPointerException if {@code prepared}, {@code caller}, {@code poolClose}, or
     *         {@code completionThreadName} is {@code null}
     */
    public PendingTask(final long sequence,
            @NotNull final PreparedTask<O> prepared,
            @NotNull final Cancellation caller,
            @NotNull final Cancellation poolClose,
            @NotNull final String completionThreadName) {
        this.sequence = sequence;
        this.prepared = Objects.requireNonNull(prepared, "prepared");
        this.binding = new Binding(prepared.taskKey(), prepared.configText());
        this.caller = Objects.requireNonNull(caller, "caller");
        this.combined = Cancellation.anyOf(List.of(caller, this.source.token(),
                Objects.requireNonNull(poolClose, "poolClose")));
        this.completionThreadName = Objects.requireNonNull(completionThreadName, "completionThreadName");
    }

    /**
     * Publishes one result on a fresh virtual thread.
     *
     * @param result settled result
     * @throws NullPointerException if {@code result} is {@code null}
     */
    public void complete(@NotNull final IsolationResult<?> result) {
        Objects.requireNonNull(result, "result");
        if (!this.terminal.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name(this.completionThreadName).start(() -> {
            try {
                @SuppressWarnings("unchecked")
                final IsolationResult<O> typed = (IsolationResult<O>) result;
                this.future.complete(typed);
            } finally {
                this.source.close();
            }
        });
    }

    /**
     * Publishes one caller-code failure on a fresh virtual thread.
     *
     * @param failure caller-code failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    public void fail(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        if (!this.terminal.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name(this.completionThreadName).start(() -> {
            try {
                this.future.completeExceptionally(failure);
            } finally {
                this.source.close();
            }
        });
    }

    /**
     * Claims terminal ownership for cancellation performed directly on the exposed future.
     *
     * @return {@code true} only for the first terminal event
     */
    public boolean markFutureCancelled() {
        if (!this.terminal.compareAndSet(false, true)) {
            return false;
        }
        try {
            this.source.cancel();
        } finally {
            this.source.close();
        }
        return true;
    }

    /**
     * Identifies the exact task key and serialized initialization configuration of a worker.
     *
     * @param taskKey non-empty registry key or task binary name
     * @param configText exact deterministic JSON configuration text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Binding(@NotNull String taskKey, @NotNull String configText) {

        /**
         * Rejects missing binding components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Binding {
            Objects.requireNonNull(taskKey, "taskKey");
            Objects.requireNonNull(configText, "configText");
        }
    }
}

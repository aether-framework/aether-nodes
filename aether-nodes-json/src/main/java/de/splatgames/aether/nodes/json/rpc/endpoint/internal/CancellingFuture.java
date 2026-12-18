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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Routes public future cancellation through an owning endpoint operation while retaining ordinary dependent
 * futures.
 *
 * <p>{@link #cancel(boolean)} invokes the supplied hook and then reports the resulting cancellation state. The hook
 * owns
 * idempotence and may synchronously call {@link #cancelLocally()}; that local path invokes the superclass directly and
 * never recurses into the hook. The inherited {@code newIncompleteFuture} behavior deliberately leaves dependents as
 * plain {@link CompletableFuture} instances. Completion operations are thread-safe through the superclass.
 *
 * @param <T> the future result type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CancellingFuture<T> extends CompletableFuture<T> {

    /**
     * Operation run whenever a caller requests cancellation.
     */
    @NotNull
    private final Runnable cancellation;

    /**
     * Creates an incomplete future routed through one cancellation operation.
     *
     * @param cancellation the endpoint-owned cancellation operation
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    public CancellingFuture(@NotNull final Runnable cancellation) {
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Delegates cancellation to the owning operation and reports the resulting state.
     *
     * @param mayInterruptIfRunning ignored because endpoint cancellation is cooperative
     * @return {@code true} when the future is cancelled after the hook returns
     */
    @Override
    public boolean cancel(final boolean mayInterruptIfRunning) {
        this.cancellation.run();
        return this.isCancelled();
    }

    /**
     * Marks the future cancelled without invoking the endpoint cancellation hook.
     *
     * @return {@code true} when this call changed the future to cancelled
     */
    public boolean cancelLocally() {
        return super.cancel(false);
    }
}

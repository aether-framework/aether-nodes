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

package de.splatgames.aether.nodes.pipeline.fork;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Adds a local cancellation flag to a parent token without registering a listener.
 *
 * <p>A fan-out creates a short-lived linked token for sibling cancellation. Polling observes the local atomic flag and
 * the parent directly, so construction does not grow a listener list in a long-lived parent. Parent checks run
 * first and therefore preserve a reason-carrying {@link CancelledException} subclass.
 *
 * <h2>Thread safety</h2>
 * Instances are safe for concurrent cancellation and polling. Cancellation is idempotent and lock-free; polling uses
 * one atomic read plus the cost of the parent token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cancellation
 */
@ApiStatus.Internal
public final class LinkedCancellation implements Cancellation {

    /**
     * Parent token checked without registration.
     */
    @NotNull
    private final Cancellation parent;

    /**
     * Local sibling-cancellation request shared by worker threads.
     */
    @NotNull
    private final AtomicBoolean cancelled = new AtomicBoolean();

    /**
     * Creates a linked token that initially reflects only its parent.
     *
     * @param parent the token checked after the local fast path and before a throwing local check
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    public LinkedCancellation(@NotNull final Cancellation parent) {
        this.parent = Objects.requireNonNull(parent, "parent");
    }

    /**
     * Returns the token whose cancellation is observed without registration.
     *
     * @return the parent token supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation parent() {
        return this.parent;
    }

    /**
     * Requests local cancellation.
     *
     * @return {@code true} only when this invocation changed the local flag
     */
    public boolean cancel() {
        return this.cancelled.compareAndSet(false, true);
    }

    /**
     * Reports the local flag without consulting the parent.
     *
     * @return {@code true} after the first successful {@link #cancel()} call
     */
    @Contract(pure = true)
    public boolean isCancelledLocally() {
        return this.cancelled.get();
    }

    /**
     * Reports whether the local flag or parent currently requests cancellation.
     *
     * @return {@code true} when either cancellation source is active
     */
    @Override
    @Contract(pure = true)
    public boolean isCancelled() {
        return this.cancelled.get() || this.parent.isCancelled();
    }

    /**
     * Preserves a parent-specific cancellation reason before checking the local flag.
     *
     * @throws CancelledException if the parent or local flag requests cancellation
     */
    @Override
    public void checkCancelled() {
        this.parent.checkCancelled();
        if (this.cancelled.get()) {
            throw CancelledException.shared();
        }
    }

    /**
     * Returns a bounded summary containing both observable cancellation sources.
     *
     * @return local state and the parent's bounded display form
     */
    @NotNull
    @Override
    public String toString() {
        return "LinkedCancellation[local=" + this.cancelled.get() + ", parent=" + this.parent + "]";
    }
}

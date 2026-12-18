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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Shares one bounded cancellation polling cadence across all walks in a print call.
 *
 * <p>The caller checks once before work starts and then records each proportional traversal step. Sharing the counter
 * prevents a sequence of short fitting walks from postponing cancellation indefinitely.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CancellationCadence {

    /**
     * Number of proportional traversal steps between cancellation polls.
     */
    public static final int INTERVAL = 1_024;

    /**
     * Cancellation token polled by this call.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Number of steps recorded since construction.
     */
    private long steps;

    /**
     * Creates a zero-step cadence for one print call.
     *
     * @param cancellation the token to poll
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    public CancellationCadence(@NotNull final Cancellation cancellation) {
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Checks cancellation before any proportional work begins.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation was already requested
     */
    public void start() {
        this.cancellation.checkCancelled();
    }

    /**
     * Records one traversal step and checks each multiple of {@value #INTERVAL}.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at a polling boundary
     */
    public void step() {
        this.steps++;
        if ((this.steps & (INTERVAL - 1L)) == 0L) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Returns the traversal steps recorded by this cadence.
     *
     * <p>The package-visible observation supports verification that identity-memoized walks do not revisit a completed
     * group subtree.
     *
     * @return the number of recorded steps
     */
    long steps() {
        return this.steps;
    }
}

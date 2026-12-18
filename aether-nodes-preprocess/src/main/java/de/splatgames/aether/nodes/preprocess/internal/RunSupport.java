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

package de.splatgames.aether.nodes.preprocess.internal;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Centralizes resolver snapshot and effective-cancellation setup shared by preprocessing operations.
 *
 * <p>The helpers are stateless. Thread-safety follows the supplied resolver, cancellation signal, and budget.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RunSupport {

    /**
     * Prevents construction of the stateless run helpers.
     */
    private RunSupport() {
    }

    /**
     * Returns a run snapshot without wrapping an existing snapshot again.
     *
     * @param resolver the configured resolver
     * @return {@code resolver} itself when it is a snapshot, otherwise a new snapshot wrapper
     * @throws NullPointerException if {@code resolver} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static ResourceSnapshot snapshotFor(@NotNull final ResourceResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return resolver instanceof ResourceSnapshot snapshot ? snapshot : ResourceResolvers.snapshot(resolver);
    }

    /**
     * Combines caller cancellation with budget cancellation when a budget is configured.
     *
     * @param cancellation the caller cancellation signal
     * @param budget the optional external budget
     * @return {@code cancellation} itself without a budget, otherwise a normalized combination
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Cancellation cancellationFor(@NotNull final Cancellation cancellation,
            @Nullable final Budget budget) {
        Objects.requireNonNull(cancellation, "cancellation");
        return budget == null ? cancellation : Cancellation.anyOf(cancellation, budget.cancellation());
    }
}

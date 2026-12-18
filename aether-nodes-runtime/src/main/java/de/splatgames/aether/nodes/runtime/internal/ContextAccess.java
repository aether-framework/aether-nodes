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

package de.splatgames.aether.nodes.runtime.internal;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Bridges lazy evaluation to package-private execution-context state without adding public context operations.
 *
 * <p>{@link ExecutionContext} installs the first accessor during class initialization. Installation is synchronized and
 * first-wins; reads use one volatile snapshot. A context instance necessarily causes that initialization before any
 * forcing-state access.
 *
 * <h2>Thread safety</h2>
 * Accessor publication is thread-safe. The forcing state reached through the accessor remains confined to the execution
 * context's evaluating thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.lazy.Thunk
 */
@ApiStatus.Internal
public final class ContextAccess {

    /**
     * Accessor installed by the execution-context class initializer.
     */
    @Nullable
    private static volatile Accessor accessor;

    /**
     * Prevents construction of the internal bridge.
     */
    private ContextAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Installs the first execution-context accessor and ignores later installations.
     *
     * @param candidate the accessor candidate
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    public static synchronized void install(@NotNull final Accessor candidate) {
        Objects.requireNonNull(candidate, "accessor");
        if (ContextAccess.accessor == null) {
            ContextAccess.accessor = candidate;
        }
    }

    /**
     * Returns the innermost thunk currently being forced in a context.
     *
     * @param context the initialized execution context
     * @return the internal thunk object, or {@code null} when no thunk is active
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the execution context did not install its accessor
     */
    @Nullable
    public static Object forcing(@NotNull final ExecutionContext context) {
        Objects.requireNonNull(context, "context");
        return installed().forcing(context);
    }

    /**
     * Replaces the innermost forcing-thunk link in a context.
     *
     * @param context the initialized execution context
     * @param thunk the internal thunk object, or {@code null} to clear the link
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the execution context did not install its accessor
     */
    public static void setForcing(@NotNull final ExecutionContext context, @Nullable final Object thunk) {
        Objects.requireNonNull(context, "context");
        installed().setForcing(context, thunk);
    }

    /**
     * Creates and records a sticky lazy-evaluation cycle abort in a context.
     *
     * <p>An already poisoned context rethrows its original abort instead of replacing it.
     *
     * @param context the execution context to poison
     * @param chain the non-empty outermost-first cycle chain
     * @return the newly recorded cycle abort
     * @throws NullPointerException if {@code context}, {@code chain} or a chain element is {@code null}
     * @throws IllegalArgumentException if {@code chain} is empty
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if the context is already poisoned
     * @throws IllegalStateException if the execution context did not install its accessor
     */
    @NotNull
    public static ThunkCycleDetected cycle(@NotNull final ExecutionContext context,
                                           @NotNull final List<GuestFrame> chain) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(chain, "chain");
        return installed().cycle(context, chain);
    }

    /**
     * Returns the published accessor or reports broken class initialization.
     *
     * @return the installed accessor
     * @throws IllegalStateException if no accessor has been installed
     */
    @NotNull
    private static Accessor installed() {
        final Accessor installed = ContextAccess.accessor;
        if (installed == null) {
            throw new IllegalStateException("execution context did not install its internal accessor");
        }
        return installed;
    }

    /**
     * Defines the package-private execution-context operations required by lazy evaluation.
     *
     * <p>The interface is implemented only by the execution-context package and invoked only by runtime internals.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public interface Accessor {

        /**
         * Reads the innermost forcing object.
         *
         * @param context the execution context
         * @return the forcing object, or {@code null}
         */
        @Nullable
        Object forcing(@NotNull final ExecutionContext context);

        /**
         * Replaces the innermost forcing object.
         *
         * @param context the execution context
         * @param thunk the forcing object, or {@code null}
         */
        void setForcing(@NotNull final ExecutionContext context, @Nullable final Object thunk);

        /**
         * Creates and records a cycle abort.
         *
         * @param context the execution context to poison
         * @param chain the non-empty cycle chain
         * @return the new cycle abort
         */
        @NotNull
        ThunkCycleDetected cycle(@NotNull final ExecutionContext context,
                                 @NotNull final List<GuestFrame> chain);
    }
}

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

package de.splatgames.aether.nodes.kit.config.merge;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigLimits;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Exposes one leaf and its surviving definitions to a merge strategy.
 *
 * <p>The candidate list is non-empty, ordered from the lowest to the greatest definition order key, and contains only
 * set and append operations. {@link #valueOf(Definition)} is the authority for an effective candidate value. It forces
 * a deferred candidate at most once per definition in a resolution, with cycle and depth checks, and may return a
 * poisoned unknown after a limit or evaluation error. Inspecting a candidate without forcing first tests
 * {@code candidate.value() instanceof DeferredValue}; value-nesting substitution never replaces a deferred value.
 *
 * <p>A context is confined to its {@link MergeStrategy#merge(MergeContext)} call. Every method throws
 * {@link IllegalStateException} after that call returns. Implementations are supplied by the framework and may not be
 * provided by callers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MergeStrategy
 */
@ApiStatus.NonExtendable
public interface MergeContext {

    /**
     * Returns the normalized leaf path being merged.
     *
     * @return the normalized non-empty path
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    ConfigPath path();

    /**
     * Returns the surviving definitions in ascending order.
     *
     * @return the non-empty unmodifiable candidate list
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    @Unmodifiable
    List<Definition> candidates();

    /**
     * Returns the resolution's diagnostic collector.
     *
     * @return the open call-scoped collector
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns the effective value of one candidate, running its deferred computation when necessary.
     *
     * <p>A forced result is memoized by definition identity for the resolution. Cycles, excessive force depth, and an
     * over-nested computed result report {@code AN1023}, {@code AN1024}, or {@code AN1026}, respectively, and return a
     * poisoned unknown. User computation therefore runs inside this call.
     *
     * @param candidate a definition from {@link #candidates()}, compared by identity
     * @return the effective value; for a deferred candidate the forced value, or a poisoned unknown after
     * {@code AN1023}, {@code AN1024}, or {@code AN1026}
     * @throws NullPointerException if {@code candidate} is {@code null} or its computation returns {@code null}
     * @throws IllegalArgumentException if {@code candidate} is not one of this context's candidates
     * @throws IllegalStateException if the merge call has returned or user computation aborts with that exception
     */
    @NotNull
    ConfigValue valueOf(@NotNull final Definition candidate);

    /**
     * Returns the active resolution limits.
     *
     * @return the immutable limits
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    ConfigLimits limits();

    /**
     * Reports that the listed candidate values conflict.
     *
     * <p>Duplicates are ignored and the remaining definitions are sorted into ascending order. The latest definition is
     * the primary occurrence. A locationless diagnostic is emitted when no definition has a source site.
     *
     * @param conflicting a non-empty list containing only candidates
     * @return proof of the emitted {@code AN1020} error
     * @throws NullPointerException if {@code conflicting} or one of its elements is {@code null}
     * @throws IllegalArgumentException if the list is empty or contains a non-candidate
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    ErrorReported reportConflict(@NotNull final List<Definition> conflicting);

    /**
     * Reports a conflict and records whether distinct values were omitted from its bounded listing.
     *
     * <p>The default delegates to {@link #reportConflict(List)} so a framework context may support bounded reporting
     * without making a user strategy depend on a context implementation detail.
     *
     * @param conflicting a non-empty list containing only candidates
     * @param hasUnlistedDistinctValues whether the strategy found a distinct value beyond its displayed representatives
     * @return proof of the emitted {@code AN1020} error
     * @throws NullPointerException if {@code conflicting} or one of its elements is {@code null}
     * @throws IllegalArgumentException if the list is empty or contains a non-candidate
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    default ErrorReported reportConflict(@NotNull final List<Definition> conflicting,
            final boolean hasUnlistedDistinctValues
    ) {
        return this.reportConflict(conflicting);
    }

    /**
     * Reports an operation that the selected strategy does not support.
     *
     * @param candidate the unsupported candidate from {@link #candidates()}
     * @param strategyName the non-blank stable strategy name used in the message
     * @return proof of the emitted {@code AN1028} error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code candidate} is not a candidate or {@code strategyName} is blank
     * @throws IllegalStateException if the merge call has returned
     */
    @NotNull
    ErrorReported reportUnsupported(@NotNull final Definition candidate,
            @NotNull final String strategyName
    );
}

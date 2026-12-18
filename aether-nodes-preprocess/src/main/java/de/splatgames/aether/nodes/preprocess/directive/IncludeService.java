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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Gives a directive callback controlled access to the current textual include session.
 *
 * <p>The service forwards a request verbatim to the run's resource snapshot. Include guards, one-time processing,
 * caching, active-stack cycles, and depth follow {@link #options()}. Resolution and loading failures are reported with
 * {@code AN0400}-{@code AN0404} as applicable and returned as {@link TextualInclude.Failed}; malformed input therefore
 * remains a diagnostic value rather than an exception. Each call to {@link #include} counts as one preprocessing step.
 *
 * <h2>Lifecycle and thread safety</h2>
 * The service is valid only during the handler call whose context supplied it. It is confined to that run's session
 * thread and must not be retained or accessed concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DirectiveContext#includes()
 */
@ApiStatus.NonExtendable
public interface IncludeService {

    /**
     * Resolves one textual include request through the run's snapshot and policy.
     *
     * <p>A {@code null} search base uses the current unit's resource as the relative-resolution base. A non-null base
     * overrides it. The returned value records entry, policy or cache suppression, or an already-reported failure.
     *
     * @param line the directive requesting the include
     * @param request the exact request spelling passed to the resource snapshot
     * @param searchBase an explicit relative-resolution base, or {@code null} for the current unit's resource
     * @return a non-null entry, skip, or failure result
     * @throws NullPointerException if {@code line} or {@code request} is {@code null}
     */
    @NotNull
    TextualInclude include(@NotNull final DirectiveLine line,
            @NotNull final String request,
            @Nullable final ResourceId searchBase);

    /**
     * Resolves one include request without an including-resource base.
     *
     * <p>The resource resolver receives a {@code null} base and therefore interprets the request as an absolute or
     * search-path form. All policy checks, graph recording, step accounting, and failure reporting are identical to
     * {@link #include(DirectiveLine, String, ResourceId)}.
     *
     * @param line the directive requesting the include
     * @param request the exact request spelling passed to the resource snapshot
     * @return a non-null entry, skip, or failure result
     * @throws NullPointerException if {@code line} or {@code request} is {@code null}
     */
    @NotNull
    TextualInclude includeWithoutBase(@NotNull final DirectiveLine line,
            @NotNull final String request);

    /**
     * Marks the current unit's resource for one-time inclusion.
     *
     * <p>The operation has no effect when the current unit has no resource identity. A later request observes the mark
     * according to {@link #options()}.
     */
    void markOnce();

    /**
     * Returns the immutable include policy of the current run.
     *
     * @return the options governing guards, once handling, cycles, caching, and depth
     */
    @NotNull
    IncludeOptions options();
}

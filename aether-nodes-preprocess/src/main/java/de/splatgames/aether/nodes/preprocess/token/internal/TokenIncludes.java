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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.internal.RunSupport;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Owns resolver-snapshot and reuse state for one token-preprocessing run.
 *
 * <p>Resolution and loading policy remains in {@link TokenSession}, where active input frames, macro visibility,
 * diagnostics, and output ownership are available together. This state holder keeps once marks, completed guard names,
 * and structural output cache entries session-confined and independent between concurrent runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenSession
 */
@ApiStatus.Internal
public final class TokenIncludes {

    /**
     * Resolver snapshot fixed for the complete run.
     */
    @NotNull private final ResourceSnapshot snapshot;
    /**
     * Immutable configured include policy.
     */
    @NotNull private final IncludeOptions options;
    /**
     * Canonical resources already marked for one-time processing.
     */
    @NotNull private final Set<ResourceId> once = new HashSet<>();
    /**
     * Completed textual guard names by canonical resource.
     */
    @NotNull private final Map<ResourceId, String> guards = new HashMap<>();
    /**
     * Completed structural output by canonical resource.
     */
    @NotNull private final Map<ResourceId, Cached> structural = new HashMap<>();

    /**
     * Creates state for one run and snapshots its resolver.
     *
     * @param request run request supplying the resolver
     * @param options immutable include policy
     * @throws NullPointerException if an argument is {@code null}
     */
    TokenIncludes(@NotNull final PreprocessRequest request,
            @NotNull final IncludeOptions options) {
        this.snapshot = RunSupport.snapshotFor(Objects.requireNonNull(request, "request").resolver());
        this.options = Objects.requireNonNull(options, "options");
    }

    /**
     * Resolves one request through the fixed run snapshot.
     *
     * @param request exact request spelling
     * @param base relative base, or {@code null} for absolute/search-path resolution
     * @return found or failed resolver result
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    ResourceLookup resolve(@NotNull final String request,
            @Nullable final ResourceId base) {
        return this.snapshot.resolve(Objects.requireNonNull(request, "request"), base);
    }

    /**
     * Returns the fixed resolver snapshot for loading a resolved resource.
     *
     * @return run resolver snapshot
     */
    @NotNull
    ResourceSnapshot snapshot() {
        return this.snapshot;
    }

    /**
     * Returns immutable include options.
     *
     * @return configured policy
     */
    @NotNull
    IncludeOptions options() {
        return this.options;
    }

    /**
     * Tests whether a canonical resource is marked once.
     *
     * @param resource canonical resource identity
     * @return whether future textual entries are suppressed
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    boolean isOnce(@NotNull final ResourceId resource) {
        return this.once.contains(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Marks a canonical resource for one-time textual processing.
     *
     * @param resource canonical resource identity, or {@code null} for a source without one
     */
    void markOnce(@Nullable final ResourceId resource) {
        if (resource != null) {
            this.once.add(resource);
        }
    }

    /**
     * Returns a completed textual guard name.
     *
     * @param resource canonical resource identity
     * @return guard macro name, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    String guard(@NotNull final ResourceId resource) {
        return this.guards.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Stores one completed textual guard.
     *
     * @param resource canonical resource identity
     * @param name exact guard macro name
     * @throws NullPointerException if an argument is {@code null}
     */
    void guard(@NotNull final ResourceId resource,
            @NotNull final String name) {
        this.guards.put(
                Objects.requireNonNull(resource, "resource"),
                Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns one completed structural cache entry.
     *
     * @param resource canonical resource identity
     * @return cached unit and rows, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    Cached cached(@NotNull final ResourceId resource) {
        return this.structural.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Stores a defensive row copy for one completed structural entry.
     *
     * @param resource canonical resource identity
     * @param unit first entered source unit
     * @param output complete final rows produced by that unit
     * @param from inclusive first produced row
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code from} is outside {@code output}
     */
    void cache(@NotNull final ResourceId resource,
            @NotNull final SourceUnit unit,
            @NotNull final Rows output,
            final int from) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(output, "output");
        if (from < 0 || from > output.size()) {
            throw new IndexOutOfBoundsException("cache row start " + from + " outside 0.." + output.size());
        }
        final Rows copied = new Rows(output.size() - from);
        for (int index = from; index < output.size(); index++) {
            copied.appendFrom(output, index);
        }
        this.structural.put(resource, new Cached(unit, copied));
    }

    /**
     * Stores one immutable structural cache association.
     *
     * <p>The row store is session-private and never exposed outside the token engine. Callers copy it before
     * rescanning.
     *
     * @param unit first entered source unit
     * @param rows completed output rows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Cached(@NotNull SourceUnit unit, @NotNull Rows rows) {

        /**
         * Rejects null cache components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Cached {
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(rows, "rows");
        }
    }
}

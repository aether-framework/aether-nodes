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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Resolves and loads resources through overlay and disk inputs of one active feature call.
 *
 * <p>Reads are tracked in a diagnostics query or untracked through a request snapshot. Canonical paths are registered
 * lazily when resolution first sees them. Directory listing and environment access
 * use the resolver SPI's denied defaults. Every operation becomes invalid as soon as the owning feature context
 * closes.
 *
 * <h2>Thread safety</h2>
 * The active flag is safely published. Query reads remain confined to the provider thread as required by the owning
 * context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class VfsResourceResolver implements ResourceResolver {

    /**
     * Tracked query or untracked snapshot read mode.
     */
    @NotNull
    private final FeatureReads reads;

    /**
     * Owning host generation.
     */
    @NotNull
    private final HostEnvironment environment;

    /**
     * Whether the owning provider call is still running.
     */
    private volatile boolean active = true;

    /**
     * Creates a resolver for one running feature call.
     *
     * @param reads the tracked-query or untracked-snapshot read mode
     * @param environment the owning host generation
     * @throws NullPointerException if an argument is {@code null}
     */
    VfsResourceResolver(@NotNull final FeatureReads reads, @NotNull final HostEnvironment environment) {
        this.reads = Objects.requireNonNull(reads, "reads");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    /**
     * Resolves a canonical or relative request and checks its tracked existence.
     *
     * @param request the requested resource spelling
     * @param base the including resource for a relative request, or {@code null}
     * @return a found, missing or invalid lookup result
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        this.ensureActive();
        Objects.requireNonNull(request, "request");
        if (request.isEmpty()) {
            return new ResourceLookup.Invalid("empty request");
        }
        if (request.indexOf('\0') >= 0) {
            return new ResourceLookup.Invalid("request contains a NUL character");
        }

        final ResourceId candidate;
        if (hasScheme(request)) {
            try {
                candidate = ResourceId.parse(request);
            } catch (final IllegalArgumentException exception) {
                return new ResourceLookup.Invalid("invalid path: " + request);
            }
        } else {
            if (base == null) {
                return new ResourceLookup.Invalid("relative request without an including resource");
            }
            final ResourceId resolved;
            try {
                resolved = base.resolve(request);
            } catch (final IllegalArgumentException exception) {
                return new ResourceLookup.Invalid("invalid path: " + request);
            }
            if (resolved == null) {
                return new ResourceLookup.Invalid(
                        "including resource is not hierarchical: " + base.canonical());
            }
            candidate = resolved;
        }

        final VfsPath path;
        try {
            path = VfsPath.of(candidate.canonical());
        } catch (final IllegalArgumentException exception) {
            return new ResourceLookup.Invalid("invalid path: " + request);
        }
        final FileId file = this.environment.registry().assign(path);
        final FileTexts.CurrentText current = this.reads.text(this.environment, file);
        return current == null
                ? new ResourceLookup.NotFound(List.of(candidate.canonical()))
                : new ResourceLookup.Found(candidate);
    }

    /**
     * Loads one canonical workspace resource through tracked inputs.
     *
     * @param resource the canonical resource to load
     * @param cancellation additional resolver-call cancellation
     * @return UTF-8 text, or an I/O-shaped failure when no workspace file exists
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        this.ensureActive();
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final String canonical = resource.canonical();
        final VfsPath path;
        try {
            path = VfsPath.of(canonical);
        } catch (final IllegalArgumentException exception) {
            return failed(canonical, "not a workspace path");
        }
        final FileId file = this.environment.registry().assign(path);
        final FileTexts.CurrentText current = this.reads.text(this.environment, file);
        return current == null
                ? failed(canonical, "no such file")
                : new LoadResult.Loaded(current.text(), StandardCharsets.UTF_8, false);
    }

    /**
     * Uses the SPI's denied directory-listing result while enforcing context lifetime.
     *
     * @param directory the directory to list
     * @param cancellation cancellation for the listing attempt
     * @return the default denied listing result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        this.ensureActive();
        return ResourceResolver.super.list(
                Objects.requireNonNull(directory, "directory"),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Uses the SPI's denied environment lookup while enforcing context lifetime.
     *
     * @param name the environment variable name
     * @return the default denied environment result
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public EnvironmentValue environment(@NotNull final String name) {
        this.ensureActive();
        return ResourceResolver.super.environment(Objects.requireNonNull(name, "name"));
    }

    /**
     * Marks the resolver inactive after its provider call.
     */
    void close() {
        this.active = false;
    }

    /**
     * Rejects resolver use outside its owning provider call.
     *
     * @throws IllegalStateException if the provider call has ended
     */
    private void ensureActive() {
        if (!this.active) {
            throw new IllegalStateException("the feature context is no longer active");
        }
    }

    /**
     * Detects a lower-case resource scheme prefix without regular-expression allocation.
     *
     * @param request the non-empty resource request
     * @return {@code true} when the request begins with {@code [a-z][a-z0-9+.-]*:}
     */
    private static boolean hasScheme(@NotNull final String request) {
        final char first = request.charAt(0);
        if (first < 'a' || first > 'z') {
            return false;
        }
        for (int index = 1; index < request.length(); index++) {
            final char character = request.charAt(index);
            if (character == ':') {
                return true;
            }
            if (!((character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9')
                    || character == '+' || character == '.' || character == '-')) {
                return false;
            }
        }
        return false;
    }

    /**
     * Creates the standard missing-resource failure.
     *
     * @param canonical the canonical requested resource
     * @param detail the stable failure detail
     * @return a failed load without replacement text
     */
    @NotNull
    private static LoadResult failed(@NotNull final String canonical, @NotNull final String detail) {
        return new LoadResult.Failed(
                new LoadProblem(canonical, LoadProblem.Kind.IO, -1, detail), null);
    }
}

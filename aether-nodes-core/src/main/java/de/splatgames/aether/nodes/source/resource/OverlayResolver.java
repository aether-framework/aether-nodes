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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Overrides selected canonical resources with caller-supplied immutable text before consulting a fallback.
 *
 * <p>Overlay text is trusted caller input and bypasses fallback sandbox checks. Resolution consults the fallback first
 * and only searches overlay identities after a not-found answer. Directory listings and environment values come only
 * from the fallback, so listings do not include overlay-only resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers#overlay(Map, ResourceResolver)
 */
final class OverlayResolver implements ResourceResolver {

    /**
     * Immutable overlay contents indexed by canonical identity.
     */
    @NotNull
    private final Map<ResourceId, SourceText> texts;

    /**
     * Resolver used for non-overlaid resources and all host capabilities.
     */
    @NotNull
    private final ResourceResolver fallback;

    /**
     * Copies overlay entries and stores the fallback resolver.
     *
     * @param texts canonical identities mapped to trusted immutable text
     * @param fallback the resolver used after overlay lookup
     * @throws NullPointerException if either argument, a key or a value is {@code null}
     */
    OverlayResolver(@NotNull final Map<ResourceId, SourceText> texts,
                    @NotNull final ResourceResolver fallback) {
        Objects.requireNonNull(texts, "texts");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        final Map<ResourceId, SourceText> copied = new HashMap<>();
        for (final Map.Entry<ResourceId, SourceText> entry : texts.entrySet()) {
            final ResourceId id = Objects.requireNonNull(entry.getKey(), "texts contains a null key");
            final SourceText text = Objects.requireNonNull(entry.getValue(), "texts[" + id.canonical() + "]");
            copied.put(id, text);
        }
        this.texts = Map.copyOf(copied);
    }

    /**
     * Preserves every fallback answer except not-found, then checks derivable overlay identities.
     *
     * @param request the request passed to the fallback and used to derive candidates
     * @param base the optional containing resource
     * @return the fallback answer or the first matching overlay identity
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        final ResourceLookup resolved = Objects.requireNonNull(
                this.fallback.resolve(request, base), "resolver returned null from resolve(...)");
        if (!(resolved instanceof ResourceLookup.NotFound)) {
            return resolved;
        }

        if (base != null) {
            final ResourceId parent = base.parent();
            if (parent != null) {
                final ResourceId relative = parent.resolve(request);
                if (relative != null && this.texts.containsKey(relative)) {
                    return new ResourceLookup.Found(relative);
                }
            }
        }
        try {
            final ResourceId direct = ResourceId.parse(request);
            if (this.texts.containsKey(direct)) {
                return new ResourceLookup.Found(direct);
            }
        } catch (final IllegalArgumentException ignored) {
            // The fallback already classified the request; this probe only recognizes canonical overlay ids.
        }
        return resolved;
    }

    /**
     * Returns overlay text without sandbox validation or delegates to the fallback.
     *
     * <p>Overlay text did not originate as bytes, so a successful result records UTF-8 as its write-back encoding and
     * reports no malformed-input replacement.
     *
     * @param resource the canonical identity to load
     * @param cancellation the token checked before overlay lookup
     * @return overlaid text or the fallback's result
     * @throws NullPointerException if {@code resource} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final SourceText text = this.texts.get(resource);
        if (text != null) {
            return new LoadResult.Loaded(text, StandardCharsets.UTF_8, false);
        }
        return Objects.requireNonNull(
                this.fallback.load(resource, cancellation), "resolver returned null from load(...)");
    }

    /**
     * Delegates listing unchanged; overlay-only resources are intentionally absent.
     *
     * @param directory the canonical directory identity
     * @param cancellation the cooperative cancellation token
     * @return the fallback listing result
     * @throws NullPointerException if {@code directory} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        return Objects.requireNonNull(
                this.fallback.list(directory, cancellation), "resolver returned null from list(...)");
    }

    /**
     * Delegates environment access unchanged.
     *
     * @param name the exact case-sensitive environment name
     * @return the fallback environment result
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Override
    public EnvironmentValue environment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return Objects.requireNonNull(
                this.fallback.environment(name), "resolver returned null from environment(...)");
    }
}

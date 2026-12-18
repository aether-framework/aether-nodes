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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete resource resolution and snapshot examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ResourceSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ResourceSnippets() {
    }

    /**
     * Resolves and reads {@code config/app.cfg} below an allowed directory.
     *
     * @param root the absolute allowed directory containing {@code config/app.cfg}
     * @return the file text or loading failure detail
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if resolution does not find an allowed resource
     * @throws IllegalArgumentException if the absolute request is invalid
     */
    @NotNull
    public static String readFromDirectory(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        // @formatter:off
        // @start region="readFromDirectory"
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final ResourceLookup lookup = resolver.resolve(root.resolve("config/app.cfg").toString(), null);
        final ResourceId id = switch (lookup) {
            case ResourceLookup.Found found -> found.resource();
            case ResourceLookup.NotFound missing -> throw new IllegalStateException(missing.tried().toString());
            case ResourceLookup.Denied denied -> throw new IllegalStateException(denied.reason());
            case ResourceLookup.Invalid invalid -> throw new IllegalArgumentException(invalid.reason());
        };
        final LoadResult result = resolver.load(id, Cancellation.NONE);
        return switch (result) {
            case LoadResult.Loaded loaded -> loaded.text().asString();
            case LoadResult.Failed failed -> failed.problem().detail();
        };
        // @end
        // @formatter:on
    }

    /**
     * Creates the documented strict sandbox policy and file-system resolver.
     *
     * @param root the absolute allowed root
     * @return a resolver allowing listing and {@code HOME} under the strict link policy
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalArgumentException if {@code root} is relative or not on the default file provider
     */
    @NotNull
    public static ResourceResolver sandboxPolicy(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        // @formatter:off
        // @start region="sandboxPolicy"
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(root)
                .symlinks(SymlinkPolicy.NEVER_FOLLOW)
                .allowListing(true)
                .maxListingEntries(64)
                .allowEnvironment(Set.of("HOME"))
                .build();
        return ResourceResolvers.fileSystem(policy);
        // @end
        // @formatter:on
    }

    /**
     * Loads one identity twice and reports memoized result identity, text and sorted loaded identities.
     *
     * @param delegate the resolver to snapshot
     * @param resource the resource expected to load successfully
     * @return the memoization summary
     * @throws NullPointerException if an argument is {@code null} or loading does not memoize source text
     */
    @NotNull
    // The example demonstrates the snapshot's documented result-identity guarantee.
    @SuppressWarnings("ReferenceEquality")
    public static String snapshotOneContent(@NotNull final ResourceResolver delegate,
                                            @NotNull final ResourceId resource) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(resource, "resource");
        // @formatter:off
        // @start region="snapshotOneContent"
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
        final LoadResult first = snapshot.load(resource, Cancellation.NONE);
        final LoadResult second = snapshot.load(resource, Cancellation.NONE);
        final SourceText content = Objects.requireNonNull(snapshot.contentOf(resource));
        return (first == second) + ":" + content.asString() + ":" + snapshot.loadedResources();
        // @end
        // @formatter:on
    }

    /**
     * Loads an unsaved editor buffer ahead of a fallback resolver.
     *
     * @param fallback the resolver used for resources outside the overlay
     * @return the exact unsaved text
     * @throws NullPointerException if {@code fallback} is {@code null}
     * @throws ClassCastException if the documented overlay load unexpectedly fails
     */
    @NotNull
    public static String overlayUnsavedBuffer(@NotNull final ResourceResolver fallback) {
        Objects.requireNonNull(fallback, "fallback");
        // @formatter:off
        // @start region="overlayUnsavedBuffer"
        final ResourceId id = ResourceId.parse("mem:/editor.cfg");
        final SourceText unsaved = SourceText.of("editor.cfg", "port = 8080");
        final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(id, unsaved), fallback);
        final LoadResult.Loaded loaded = (LoadResult.Loaded) resolver.load(id, Cancellation.NONE);
        return loaded.text().asString();
        // @end
        // @formatter:on
    }
}
